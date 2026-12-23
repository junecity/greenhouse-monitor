package studio.junecity.greenhouse

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import studio.junecity.greenhouse.data.*
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*
import studio.junecity.greenhouse.widget.ClimateCardRepository
import studio.junecity.greenhouse.sensors.*
import studio.junecity.greenhouse.cloud.*

class GreenhouseViewModel internal constructor(
    app: Application,
    private val govee: SensorProvider,
    private val fetchWeather: suspend (String) -> WeatherReading = LiveWeatherProvider()::current
) : AndroidViewModel(app) {
    constructor(app:Application):this(app,GoveeSensorProvider())
    private class SensorStores(app: Application, suffix: String) {
        val preferences = AppPreferencesStore(app, suffix)
        val zones = ZoneAssignmentStore(app, suffix)
        val sensors = CurrentSensorStore(app, suffix)
        val history = HistoryStore(app, suffix)
        val notifier = AlertNotifier(app, suffix)
    }
    private val secure = SecureSettingsStore(app)
    private val paired = SensorStores(app, "")
    private val single = SensorStores(app, "_standalone")
    private var stores = if (secure.cloudEnrollment().isStandaloneClient()) single else paired
    private val preferences get() = stores.preferences
    private fun viewerArchive(enrollment: CloudEnrollment?) =
        enrollment?.takeIf { it.role == CloudDeviceRole.ViewerClient && !it.isStandaloneClient() }?.let(::viewerHistorySuffix)
    private var currentViewerArchive = viewerArchive(secure.cloudEnrollment())

    private val legacyZones get() = stores.zones
    private val currentSensors get() = stores.sensors
    private var weatherJob: kotlinx.coroutines.Job? = null
    private var requestedZip: String? = null
    init {
        studio.junecity.greenhouse.backup.CustomerBackup(app, secure.cloudEnrollment()).resumePendingRestore()
    }
    private val volumeOpen = MutableStateFlow(false)
    val volumeVisible = volumeOpen.asStateFlow()
    private val _state = MutableStateFlow(restoredState())
    val state = _state.asStateFlow()
    private var cloudSyncing = false
    private var sensorJob: kotlinx.coroutines.Job? = null
    private var wifiOwner: CloudEnrollment? = null
    private var wifiHouseId: String? = null
    private var wifiReadings = WifiSensorReadings(emptyList(), emptyList())
    private val wifiRefresh = MutableStateFlow(0)

    private fun currentWifiReadings(prefs: AppPreferences = _state.value.preferences): WifiSensorReadings? =
        wifiReadings.takeIf {
            wifiOwner == secure.cloudEnrollment() && wifiHouseId == prefs.activeGreenhouse.id &&
                prefs.activeGreenhouse.isMonitoring()
        }

    private fun mergeWifiSensors(sensors: List<GoveeSensor>, prefs: AppPreferences = _state.value.preferences) =
        sensors.filterNot { it.isWifiSensor } + currentWifiReadings(prefs)?.sensors.orEmpty()

    fun sensorsChanged() {
        reloadLocalSensors()
        wifiRefresh.value++
    }

    private suspend fun pollWifiSensors(owner: CloudEnrollment) {
        val config = CloudRuntime.configurationOrNull() ?: return
        val api = gatewayForEnrollment(getApplication(), config, owner)
        val plan = GreenhousePlanCache(getApplication(), owner)
        _state.map { it.preferences.activeGreenhouse }.distinctUntilChanged { old, new ->
            old.id == new.id && old.billingHouseId == new.billingHouseId && old.isMonitoring() == new.isMonitoring()
        }.combine(wifiRefresh) { house, _ -> house }.collectLatest { house ->
            if (secure.cloudEnrollment() != owner) return@collectLatest
            if (wifiOwner != owner || wifiHouseId != house.id || !house.isMonitoring()) {
                wifiOwner = owner
                wifiHouseId = house.id
                wifiReadings = WifiSensorReadings(emptyList(), emptyList())
                _state.value = _state.value.copy(sensors = mergeWifiSensors(_state.value.sensors))
                loadHistory()
            }
            if (!house.isMonitoring()) return@collectLatest
            val canonical = plan.canonicalId(house, null)
            var lastHistorySync = 0L
            while (secure.cloudEnrollment() == owner && _state.value.preferences.activeGreenhouse.id == house.id) {
                try {
                    val sensors = api.listWifiSensors(canonical, house.id)
                    if (secure.cloudEnrollment() != owner || _state.value.preferences.activeGreenhouse.id != house.id) {
                        return@collectLatest
                    }
                    if (wifiReadings.sensors != sensors) {
                        wifiReadings = WifiSensorReadings(sensors, wifiReadings.history)
                        val merged = mergeWifiSensors(_state.value.sensors)
                        if (owner.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) {
                            _state.value = _state.value.copy(sensors = merged,
                                preferences = withWifiPositions(_state.value.preferences, sensors))
                        } else {
                            _state.value = _state.value.copy(sensors = merged)
                            ensurePositions(merged)
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (sensors.isNotEmpty() || wifiReadings.history.isNotEmpty() || lastHistorySync == 0L) {
                        // Overlap the last fetch so reports written while a page was loading are still included.
                        val first = maxOf(now - WIFI_SENSOR_HISTORY_MS, lastHistorySync - 120_000L)
                        var cursor: String? = "READING#${first.toString().padStart(13, '0')}#00000000000000000000000000000000"
                        val rows = mutableListOf<HistoryReading>()
                        while (cursor != null) {
                            val (page, next) = api.wifiSensorHistory(canonical, cursor, house.id)
                            rows += page
                            cursor = next
                        }
                        if (secure.cloudEnrollment() != owner || _state.value.preferences.activeGreenhouse.id != house.id) {
                            return@collectLatest
                        }
                        lastHistorySync = now
                        val history = (wifiReadings.history + rows).filter { it.timestampEpochMs >= now - WIFI_SENSOR_HISTORY_MS }
                            .distinctBy { it.sensorId to it.timestampEpochMs }.sortedByDescending { it.timestampEpochMs }
                        if (history != wifiReadings.history) {
                            wifiReadings = WifiSensorReadings(sensors, history)
                            loadHistory()
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: CloudApiException) {
                    if (error.statusCode in setOf(403, 404) && currentWifiReadings()?.let {
                        it.sensors.isNotEmpty() || it.history.isNotEmpty()
                    } == true) {
                        wifiReadings = WifiSensorReadings(emptyList(), emptyList())
                        _state.value = _state.value.copy(sensors = mergeWifiSensors(_state.value.sensors))
                        loadHistory()
                    }
                } catch (_: Exception) {
                    // A later refresh can reconnect while the latest known measurements age as usual.
                }
                delay(60_000L)
            }
        }
    }


    private fun restoredState(): GreenhouseUiState {
        val enrollment = secure.cloudEnrollment()
        val viewer = enrollment?.role == CloudDeviceRole.ViewerClient
        if (enrollment != null && (enrollment.isStandaloneClient() &&
                studio.junecity.greenhouse.settings.GreenhousePlanCache.localCollector(getApplication(),enrollment) == null ||
                !studio.junecity.greenhouse.widget.ClimateWidget.viewerReady(getApplication(), enrollment))) {
            val pending = if (enrollment.isStandaloneClient()) AppPreferences(cameraMode = CameraMode.ViewerClient)
                else GreenhousePlanCache(getApplication(), enrollment).waitingViewerPreferences()
            return GreenhouseUiState(preferences = pending,
                message = "Waiting for readings from this greenhouse")
        }
        val prefs = preferences.loadForMonitoring(enrollment)
        return GreenhouseUiState(sensorColorSlots = currentSensors.colorSlots(), standalone = enrollment.isStandaloneClient(), sensors = currentSensors.load().inSavedHouses(prefs),
            preferences = if (viewer) prefs.copy(cameraMode = CameraMode.ViewerClient) else prefs,
            goveeConnected = if (viewer && !enrollment.isStandaloneClient()) currentSensors.load().any { it.isFresh() }
                else secure.sensorKey(enrollment) != null)
    }

    internal fun updateMonitoringAccess(owner: CloudEnrollment) {
        if (secure.cloudEnrollment() != owner) return
        val current = _state.value
        val updated = GreenhousePlanCache(getApplication(), owner).applyTo(current.preferences)
        if (updated != current.preferences) _state.value = current.copy(preferences = updated)
    }

    private fun restoreDashboard(screen: AppScreen) {
        val restored = restoredState()
        val zip = restored.preferences.zipCode
        val weather = _state.value.weather.takeIf { it.zipCode == zip }
            ?: WeatherReading(zip, "Outside ($zip)", null, "Unavailable")
        _state.value = restored.copy(screen = screen, weather = weather)
        refreshWeather(true)
    }

    fun reloadAfterRestore() {
        sensorJob?.cancel()
        restoreDashboard(_state.value.screen)
        loadHistory()
    }

    fun selectStores() {
        val enrollment = secure.cloudEnrollment()
        val selected = if (enrollment.isStandaloneClient()) single else paired
        val archive = viewerArchive(enrollment)
        if (stores != selected || archive != currentViewerArchive) {
            currentViewerArchive = archive
            sensorJob?.cancel()
            stores = selected
            restoreDashboard(_state.value.screen)
            loadHistory()
        }
    }

    init {
        loadHistory()
        SensorSyncWorker.schedule(app)
        NightHeatingWorker.schedule(app)
        ForecastAlerts(app).schedule()
        refreshWeather(true)

        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                if (secure.sensorKey(secure.cloudEnrollment()) != null) refreshSensors(true)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                refreshWeather(true)
            }
        }
    }
    fun navigate(s:AppScreen){_state.value=_state.value.copy(screen=s,message=null);if(s==AppScreen.History || s==AppScreen.Zones || s==AppScreen.Energy)loadHistory();if(s==AppScreen.Energy)refreshWeather(true)}
    fun selectMetric(m:Metric){_state.value=_state.value.copy(metric=m)}
    fun completeCloudEnrollment(role:CloudDeviceRole){
        selectStores()
        if (role == CloudDeviceRole.ViewerClient) {
            secure.clearGoveeApiKey()
            secure.clearStandaloneKey()
            for (storage in listOf(single, paired)) {
                storage.zones.clear()
                storage.sensors.clear()
                storage.history.clear()
                storage.preferences.clear()
            }
            secure.cloudEnrollment()?.let { GreenhousePlanCache.resetLocalCollectorOwner(getApplication(),it) }
            restoreDashboard(AppScreen.Dashboard)
        } else {
            // Enrollment can restore a saved server backup before handing control to the monitor.
            restoreDashboard(AppScreen.Dashboard)
            updatePreferences { it.copy(cameraMode = CameraMode.CameraServer) }
        }
    }

    internal fun applyQuickStart(setup: QuickStartData) {
        val owner = secure.cloudEnrollment() ?: return
        val active = if (owner.role == CloudDeviceRole.ViewerClient) owner.copy(localSensors = true) else owner
        if (active != owner) secure.saveCloudEnrollment(active)
        selectStores()
        val house = _state.value.preferences.activeGreenhouse
        updateGreenhouse(house.name, setup.length, setup.width)
        updatePreferences { prefs ->
            prefs.copy(greenhouses = prefs.greenhouses.map { if (it.id == house.id) it.copy(heightFeet = setup.height) else it })
        }
        saveZip(setup.zip)
        HeatingStore(getApplication(), active, house.id).save(HeatingSettings(setup.unit))
        if (setup.shellySensors.isNotEmpty()) {
            setup.shellySensors.filter { it.id.startsWith("shelly:") }.forEach { sensor ->
                currentSensors.enroll(sensor.copy(greenhouseId = house.id))
            }
            reloadLocalSensors()
        }
        if (setup.key.isNotBlank()) saveApiKey(setup.key)
    }

    fun saveApiKey(key: String) {
        val enrollment = secure.cloudEnrollment()
        if (enrollment?.role == CloudDeviceRole.ViewerClient && !enrollment.isStandaloneClient()) return
        val source = if(enrollment.isStandaloneClient() && key.isNotBlank()) enrollment!!.copy(localSensors=true) else enrollment
        if(source!=enrollment)secure.saveCloudEnrollment(requireNotNull(source))
        sensorJob?.cancel()
        sensorJob = null
        secure.saveSensorKey(source, key)
        _state.value = _state.value.copy(goveeConnected = key.isNotBlank())
        if (key.isNotBlank()) refreshSensors()
    }
    fun testConnection() = refreshSensors()

    private var climateRetry: Pair<Pair<CloudEnrollment, String>, Long>? = null
    fun retryClimateMonitoring() {
        val owner = secure.cloudEnrollment() ?: return
        val scope = owner to _state.value.preferences.activeGreenhouseId
        val now = android.os.SystemClock.elapsedRealtime()
        if (climateRetry?.let { (previous, at) -> previous == scope && now - at < 60_000L } == true) return
        climateRetry = scope to now
        refreshSensors(true)
        refreshWeather(true)
    }

    fun refreshSensors(silent: Boolean = false) {
        selectStores()
        val owner = secure.cloudEnrollment()
        if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) {
            syncFromServer(silent)
            return
        }
        val key = secure.sensorKey(owner) ?: return
        if (sensorJob?.isActive == true) return
        val storage = stores
        sensorJob = viewModelScope.launch {
            if (!silent) _state.value = _state.value.copy(refreshing = true, message = null)
            try {
                val sensors = CurrentGoveeReadings.refresh(getApplication(), owner, govee, force = !silent) ?: return@launch
                if (stores != storage || secure.cloudEnrollment() != owner || secure.sensorKey(owner) != key) return@launch
                ensurePositions(sensors)
                _state.value = _state.value.copy(sensors = mergeWifiSensors(sensors), sensorColorSlots = storage.sensors.colorSlots(), goveeConnected = true, message = "Updated ${sensors.size} sensors")
                loadHistory()
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) {
                ClimateCardRepository.feedResult(getApplication(), owner, failed = true)
                if (stores == storage) _state.value = _state.value.copy(message = error.message ?: "Sensor refresh failed")
            }
            finally { if (stores == storage) _state.value = _state.value.copy(refreshing = false) }
        }
    }
    suspend fun refreshWhileVisible() = kotlinx.coroutines.coroutineScope {
        val owner = secure.cloudEnrollment()
        if (owner != null) launch { pollWifiSensors(owner) }
        refreshCollectedSensorsWhileVisible(owner)
    }

    private suspend fun refreshCollectedSensorsWhileVisible(owner: CloudEnrollment?) {
        if (owner?.role != CloudDeviceRole.ViewerClient || owner.localSensors) {
            refreshSensors(true)
            kotlinx.coroutines.coroutineScope {
                if (owner?.role != CloudDeviceRole.GreenhouseServer) launch {
                    collectShelly(getApplication(), owner, if (owner.isStandaloneClient()) "_standalone" else "")
                }
                while (secure.cloudEnrollment() == owner) {
                    reloadLocalSensors()
                    delay(4_000)
                }
            }
            return
        }
        selectStores()
        pollClientReadings(
            refresh = { fetchServerSnapshot(silent = true) },
            intervalMinutes = { _state.value.preferences.activeRefreshMinutes }
        )
    }

    fun syncFromServer(silent: Boolean = false) {
        viewModelScope.launch { fetchServerSnapshot(silent) }
    }

    private val eveningWatch = studio.junecity.greenhouse.data.EveningColdWatch(getApplication())

    private suspend fun fetchServerSnapshot(silent: Boolean): Boolean {
        selectStores()
        val enrollment = secure.cloudEnrollment() ?: return true
        if (enrollment.role != CloudDeviceRole.ViewerClient) return true
        if (enrollment.localSensors) return true
        if (cloudSyncing) return false
        val configuration = CloudRuntime.configurationOrNull() ?: return true
        cloudSyncing = true
        try {
            if (!silent) _state.value = _state.value.copy(refreshing = true, message = null)
            val gateway = gatewayForEnrollment(getApplication(), configuration, enrollment)
            val greenhouseId = resolveClientGreenhouse(enrollment.greenhouseId, null, gateway::devices)
            if (secure.cloudEnrollment() != enrollment) return false
            if (greenhouseId != enrollment.greenhouseId) {
                secure.saveCloudEnrollment(enrollment.copy(greenhouseId = greenhouseId))
                selectStores()
            }
            val target = enrollment.copy(greenhouseId = greenhouseId)
            val snapshot = studio.junecity.greenhouse.widget.syncViewerReadings(getApplication(), target) {
                gateway.greenhouseBackup(greenhouseId)
            }
            if (secure.cloudEnrollment() != target || stores != paired) return false
            if (snapshot == null) {
                if (!silent) _state.value = _state.value.copy(message = "Waiting for greenhouse server data")
                return greenhouseId.isBlank()
            }
            val suffix = viewerHistorySuffix(target)
            val syncedPreferences = paired.preferences.load().copy(cameraMode = CameraMode.ViewerClient)
            val syncedSensors = mergeWifiSensors(paired.sensors.load(), syncedPreferences)
            _state.value = _state.value.copy(
                preferences = withWifiPositions(syncedPreferences, syncedSensors.filter { it.isWifiSensor }),
                sensors = syncedSensors,
                serverStatus = snapshot.serverHealth(greenhouseId),
                sensorColorSlots = paired.sensors.colorSlots(),
                goveeConnected = syncedSensors.any { it.isFresh() },
                message = if (silent) _state.value.message else "Synchronized from greenhouse server"
            )
            val syncedSettings = _state.value.preferences
            withContext(Dispatchers.IO) {
                runCatching { HistoryStore(getApplication(), suffix).use {
                    eveningWatch.check(it, syncedSensors, syncedSettings, enrollment.deviceId)
                } }
            }
            loadHistory()
            refreshWeather(true)
            return true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!silent) _state.value = _state.value.copy(message = error.message ?: "Server synchronization failed")
            return false
        } finally {
            cloudSyncing = false
            if (!silent) _state.value = _state.value.copy(refreshing = false)
        }
    }
    private fun withWifiPositions(prefs: AppPreferences, sensors: List<GoveeSensor>): AppPreferences {
        if (sensors.isEmpty()) return prefs
        return prefs.copy(greenhouses = prefs.greenhouses.map { house ->
            house.withNewSensorPositions(sensors.filter { it.greenhouseId == house.id }.map { it.id })
        })
    }

    private fun ensurePositions(sensors: List<GoveeSensor>) {
        val prefs = _state.value.preferences
        val houses = prefs.greenhouses.map { house ->
            house.withNewSensorPositions(sensors.filter { it.greenhouseId == house.id }.map { it.id })
        }
        if (houses != prefs.greenhouses) savePreferences(prefs.copy(greenhouses = houses))
    }

    internal fun reloadLocalSensors() {
        selectStores()
        val owner = secure.cloudEnrollment()
        if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) return
        val saved = preferences.loadForMonitoring(owner)
        val prefs = if (owner?.role == CloudDeviceRole.ViewerClient) saved.copy(cameraMode = CameraMode.ViewerClient) else saved
        val sensors = mergeWifiSensors(currentSensors.load().inSavedHouses(prefs), prefs)
        if (_state.value.sensors == sensors && _state.value.preferences == prefs) return
        val previousZip = _state.value.preferences.zipCode
        _state.value = _state.value.copy(sensors = sensors, sensorColorSlots = currentSensors.colorSlots(),
            preferences = prefs)
        if (previousZip != prefs.zipCode) refreshWeather(true)
        ensurePositions(sensors)
        if (_state.value.screen == AppScreen.History) loadHistory()
    }
    fun moveSensor(id:String,nx:Double,ny:Double){
        val owner = secure.cloudEnrollment()
        if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) return
        val p=_state.value.preferences;val g=p.activeGreenhouse;val projected=g.coercePoint(nx.coerceIn(.03,.97)*g.planLengthFeet,ny.coerceIn(.05,.95)*g.planWidthFeet);val pos=projected.copy(heightFeet=g.sensorPositions[id]?.heightFeet, level=g.sensorPositions[id]?.level);savePreferences(p.copy(greenhouses=p.greenhouses.map{if(it.id==g.id)it.copy(sensorPositions=it.sensorPositions+(id to pos)) else it}))}
    fun assignZone(sensorId: String, zone: String) {
        val owner = secure.cloudEnrollment()
        if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) return
        val prefs = _state.value.preferences
        val house = prefs.activeGreenhouse
        legacyZones.assign(sensorId, zone)
        savePreferences(prefs.copy(sensorGreenhouseIds = prefs.sensorGreenhouseIds + (sensorId to house.id)))
        val updated = currentSensors.update { rows -> rows.map { if (it.id == sensorId) it.copy(zone = zone, greenhouseId = house.id) else it } }
        _state.value = _state.value.copy(sensors = mergeWifiSensors(updated))
        ensurePositions(updated)
    }
    fun updateGreenhouse(name:String,length:Double,width:Double){if(length !in 0.1..480.0 || width !in 0.1..480.0)return;val p=_state.value.preferences;val old=p.activeGreenhouse;val geometry=old.copy(name=name.ifBlank{old.name},lengthFeet=length,widthFeet=width);val updated=geometry.copy(sensorPositions=old.sensorPositions.mapValues{(_,v)->geometry.reproject(v,old)});savePreferences(p.copy(greenhouses=p.greenhouses.map{if(it.id==old.id)updated else it}))}
    fun saveCirculationFans(houseId: String, fans: List<CirculationFan>) {
        val owner = secure.cloudEnrollment()
        if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) return
        val prefs = _state.value.preferences
        if (prefs.activeGreenhouseId == houseId) savePreferences(prefs.copy(
            greenhouses = prefs.greenhouses.map { if (it.id == houseId) it.copy(circulationFans = fans) else it }))
    }

    fun updatePreferences(transform:(AppPreferences)->AppPreferences)=savePreferences(transform(_state.value.preferences))
    private fun savePreferences(p: AppPreferences) {
        val previous = _state.value
        preferences.save(p)
        val removed = previous.preferences.greenhouses.any { old -> p.greenhouses.none { it.id == old.id } }
        if (removed) {
            val sensors = currentSensors.update { it.inSavedHouses(p) }
            _state.value = previous.copy(preferences = p, sensors = mergeWifiSensors(sensors, p))
        } else {
            _state.value = previous.copy(preferences = p, sensors = mergeWifiSensors(previous.sensors, p))
        }
    }
    fun saveZip(zip:String){if(!Regex("\\d{5}").matches(zip)){_state.value=_state.value.copy(message="Enter a valid five-digit ZIP code");return};savePreferences(_state.value.preferences.copy(zipCode=zip));refreshWeather()}
    fun refreshWeather(silent: Boolean = false) {
        val zip = _state.value.preferences.zipCode
        val last = _state.value.weather
        if (zip == requestedZip && weatherJob?.isActive == true) return
        if (silent && last.zipCode == zip && !last.stale && last.temperatureF != null && last.days.isNotEmpty() &&
            System.currentTimeMillis() - last.updatedAtEpochMs in 0 until 15 * 60_000L) return
        weatherJob?.cancel()
        requestedZip = zip
        if (last.zipCode != zip) _state.value = _state.value.copy(weather = WeatherReading(zip, "Outside ($zip)", null, "Unavailable"))
        weatherJob = viewModelScope.launch {
            try {
                val reading = fetchWeather(zip)
                if (_state.value.preferences.zipCode != zip) return@launch
                _state.value = _state.value.copy(weather = reading)
                ForecastAlerts(getApplication()).evaluate(reading)
                val revised = StationWeather(getApplication()).update(reading)
                if (_state.value.weather == reading && _state.value.preferences.zipCode == zip)
                    _state.value = _state.value.copy(weather = revised)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_state.value.preferences.zipCode == zip) {
                    ClimateCardRepository.weatherResult(getApplication(), zip, null)
                    _state.value = _state.value.copy(weather = _state.value.weather.copy(stale = true),
                        message = if (silent) _state.value.message else "Outdoor weather is unavailable. Try again.")
                }
            }
        }
    }
    internal suspend fun historyDay(day: Long): List<HistoryReading> {
        val owner = secure.cloudEnrollment()
        val storage = stores
        val rows = withContext(Dispatchers.IO) {
            if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) {
                HistoryStore(getApplication(), viewerHistorySuffix(owner)).use { it.dayReadings(day) }
            } else storage.history.dayReadings(day)
        }
        if (storage != stores || secure.cloudEnrollment() != owner) return emptyList()
        val wifiDay = currentWifiReadings()?.history.orEmpty().filter { it.timestampEpochMs / DAY_MS == day }
        return (rows + wifiDay).sortedByDescending { it.timestampEpochMs }
    }

    private fun needsWeekHistory() = _state.value.screen == AppScreen.Dashboard || _state.value.screen == AppScreen.Energy || _state.value.screen == AppScreen.History || (volumeOpen.value && _state.value.screen == AppScreen.Zones)
    fun setVolumeOpen(open: Boolean) {
        if (volumeOpen.value == open) return
        volumeOpen.value = open
        loadHistory()
    }

    private fun loadHistory() {
        val storage = stores
        val owner = secure.cloudEnrollment()
        val house = _state.value.preferences.activeGreenhouse.id
        viewModelScope.launch {
            val forHistory = needsWeekHistory()
            val showDaily = _state.value.screen == AppScreen.History
            fun read(db: HistoryStore) = Pair(
                if (forHistory) db.weekReadings() else db.dashboardReadings(),
                if (showDaily) db.dailyReadings() else emptyList()
            )
            val (rows, daily) = withContext(Dispatchers.IO) {
                if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) {
                    HistoryStore(getApplication(), viewerHistorySuffix(owner)).use(::read)
                } else read(storage.history)
            }
            if (forHistory != needsWeekHistory() || showDaily != (_state.value.screen == AppScreen.History)) return@launch
            if (storage == stores && owner == secure.cloudEnrollment() && _state.value.preferences.activeGreenhouse.id == house) {
                val wifi = currentWifiReadings()?.history.orEmpty()
                val wifiDaily = if (showDaily) wifi.distinctBy { it.sensorId to it.timestampEpochMs / DAY_MS }
                    else emptyList()
                _state.value = _state.value.copy(
                    history = (rows + wifi).sortedByDescending { it.timestampEpochMs },
                    dailyHistory = (daily + wifiDaily).sortedBy { it.timestampEpochMs },
                )
            }
        }
    }
}


/** Called afresh for every foreground visit after the client device has been authorized. */
internal suspend fun pollClientReadings(
    refresh: suspend () -> Boolean,
    intervalMinutes: () -> Int,
    wait: suspend (Long) -> Unit = { delay(it) }
) {
    var retryDelay = 3_000L
    while (true) {
        if (refresh()) {
            retryDelay = 3_000L
            wait(intervalMinutes() * 60_000L)
        } else {
            wait(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(30_000L)
        }
    }
}
