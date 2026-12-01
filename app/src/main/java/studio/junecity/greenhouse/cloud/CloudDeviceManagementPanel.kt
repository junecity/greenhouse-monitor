package studio.junecity.greenhouse.cloud

import androidx.compose.foundation.clickable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.key
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.junecity.greenhouse.ui.DashboardIcon
import studio.junecity.greenhouse.ui.DashboardIconView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import studio.junecity.greenhouse.model.DeviceStatus
import studio.junecity.greenhouse.settings.SecureSettingsStore
import studio.junecity.greenhouse.settings.CloudEnrollment
import studio.junecity.greenhouse.settings.AppPreferencesStore
import studio.junecity.greenhouse.settings.GreenhousePlanCache
import studio.junecity.greenhouse.settings.isStandaloneClient
import studio.junecity.greenhouse.ui.DashboardTokens
import java.util.UUID

internal fun connectivityServerCandidates(devices: List<AccountDevice>, preferredGreenhouseId: String): List<AccountDevice> {
    val servers = devices.filter { it.device.role == CloudDeviceRole.GreenhouseServer }
    val preferred = preferredGreenhouseId.takeIf(String::isNotBlank)?.let { greenhouseId ->
        servers.filter { it.device.greenhouseId == greenhouseId }
    }.orEmpty()
    return preferred.ifEmpty { servers }
}

internal suspend fun selectedStandalonePlanHouse(
    context: android.content.Context, enrollment: CloudEnrollment?, api: AuthenticatedCloudGateway
): PlanHouse? {
    if (enrollment == null || !enrollment.isStandaloneClient()) return null
    val plan = try { GreenhousePlanCache.refresh(context, enrollment, api) }
        catch (error: CloudApiException) { if (error.statusCode == 404) return null else throw error }
    val selected = AppPreferencesStore(context, "_standalone").load().activeGreenhouse
    val id = GreenhousePlanCache(context, enrollment).canonicalId(selected, plan)
    return plan.houses.firstOrNull { it.id == id && it.active && it.serverGreenhouseId == null && it.hostingGreenhouseId == null }
}

@Composable
internal fun CloudDeviceManagementPanel(d: (Float) -> Dp, t: (Float) -> TextUnit, report: DeviceStatus? = null, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val secure = remember { SecureSettingsStore(context) }
    var currentEnrollment by remember(secure) { mutableStateOf(secure.cloudEnrollment()) }
    androidx.compose.runtime.DisposableEffect(secure) {
        val stop = secure.watchEnrollment { currentEnrollment = secure.cloudEnrollment() }
        currentEnrollment = secure.cloudEnrollment()
        onDispose { stop() }
    }
    val enrollment = currentEnrollment
    val configuration = remember { runCatching { CloudRuntime.configurationOrNull() }.getOrNull() }
    val gateway = studio.junecity.greenhouse.ui.LocalGreenhousePlanGateway.current ?: remember(configuration, enrollment?.deviceId, enrollment?.tenantId, enrollment?.role) {
        if (configuration != null && enrollment?.role == CloudDeviceRole.ViewerClient) runCatching {
            CognitoAuthManager(context, configuration).also(CognitoAuthManager::initialize).gateway(enrollment.deviceId)
        }.getOrNull() else null
    }
    var refreshError by remember(gateway) { mutableStateOf<String?>(null) }
    var refreshNames by remember(gateway) { mutableStateOf(0) }
    var loaded by remember(gateway) { mutableStateOf(false) }
    var names by remember(gateway) { mutableStateOf(emptyMap<String, String>()) }
    var devices by remember(gateway) { mutableStateOf<List<AccountDevice>>(emptyList()) }
    var pairingChoices by remember { mutableStateOf<List<PlanHouse>?>(null) }
    var requests by remember { mutableStateOf<List<ServerPairingRequest>>(emptyList()) }
    var invitation by remember { mutableStateOf<ServerPairingInvitation?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        val api = gateway ?: return
        devices = api.devices()
        loaded = true
        requests = api.pendingServerPairings()
        refreshError = null
    }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            runCatching { action(); refresh() }.onFailure { message = accountErrorMessage(it) }
            busy = false
        }
    }

    LaunchedEffect(gateway) {
        if (gateway == null) return@LaunchedEffect
        while (true) {
            runCatching { refresh() }.onFailure { refreshError = accountErrorMessage(it) }
            delay(5_000)
        }
    }

    LaunchedEffect(gateway, refreshNames, devices.mapNotNull { it.device.greenhouseId }.toSet()) {
        if (gateway != null && devices.any { it.device.role == CloudDeviceRole.GreenhouseServer }) {
            try {
                names = gateway.getGreenhousePlan().houses.mapNotNull { house ->
                    house.serverGreenhouseId?.let { it to house.name }
                }.toMap()
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (_: Exception) { /* The inventory can still identify each phone by its device ID. */ }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { DashboardIconView(DashboardIcon.Back, Color.White, Modifier.size(22.dp), "Back to devices") }
            Text("Phones", Modifier.weight(1f), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (busy) CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), color = DashboardTokens.Amber, strokeWidth = 2.dp)
            else if (gateway != null) IconButton(onClick = { perform { refreshNames++ } }) {
                DashboardIconView(DashboardIcon.Refresh, DashboardTokens.Muted, Modifier.size(20.dp), "Refresh phones")
            }
        }
        if (enrollment?.role == CloudDeviceRole.ViewerClient && enrollment.greenhouseId.isNotBlank() &&
            !loaded && (gateway == null || refreshError != null)) {
            TextButton(onClick = { secure.saveCloudEnrollment(enrollment.copy(localSensors = !enrollment.isStandaloneClient())) }) {
                Text(if (enrollment.isStandaloneClient()) "Use paired server" else "Use sensors on this phone", color = DashboardTokens.Amber)
            }
        }
        when {
            configuration == null && gateway == null -> Text("Cloud device management is unavailable in this local build.", color = DashboardTokens.Muted, fontSize = t(14f))
            enrollment?.role != CloudDeviceRole.ViewerClient -> Text("Server phones are managed from an authorized client phone.", color = DashboardTokens.Muted, fontSize = t(14f))
            gateway == null -> Text("Sign in again to manage this account's devices.", color = DashboardTokens.Danger, fontSize = t(14f))
            else -> {
                (message ?: refreshError)?.let { Text(it, color = DashboardTokens.Danger, fontSize = t(13f)) }
                requests.forEach { request ->
                    DeviceRow("Approval required", "${request.greenhouseName} · ${request.serverDeviceId.takeLast(8)}", DashboardTokens.Amber, d, t) {
                        DeviceAction("Approve", true, d, t) { perform { gateway.approveServerPairing(request.requestId); invitation = null } }
                    }
                }
                val clients = devices.filter { it.device.role == CloudDeviceRole.ViewerClient }
                val servers = devices.filter { it.device.role == CloudDeviceRole.GreenhouseServer }
                if (!loaded && message == null && refreshError == null) Text("Loading phones…", color = DashboardTokens.Muted)
                clients.sortedByDescending { it.device.id == enrollment.deviceId }.forEach { item -> key(item.device.id) {
                    val device = item.device
                    val current = device.id == enrollment.deviceId
                    val role = if (device.clientRole == "PRIMARY_CLIENT") "Primary viewer" else "Viewer"
                    val title = if (current) "This phone" else "$role · ${device.id.takeLast(8)}"
                    val status = when {
                        !device.enabled -> "Access removed"
                        current || device.online -> "Online"
                        else -> "Status unknown"
                    }
                    val version = if (current) studio.junecity.greenhouse.BuildConfig.VERSION_NAME else device.appVersion
                    PhoneCard(title, listOfNotNull(if (current) role else null, version?.let { "v$it" }).joinToString(" · "),
                        DashboardIcon.Phone, status, if (!device.enabled) DashboardTokens.Danger else if (current || device.online) DashboardTokens.Green else DashboardTokens.Muted,
                        menu = when {
                            current && !enrollment.isStandaloneClient() -> listOf("Use sensors on this phone" to {
                                secure.saveCloudEnrollment(enrollment.copy(localSensors = true))
                            })
                            !current && device.enabled -> listOf("Remove phone" to { perform { gateway.setDeviceEnabled(device.id, false) } })
                            else -> emptyList()
                        })
                } }
                servers.forEach { item -> key(item.device.id) {
                    val device = item.device
                    val house = device.greenhouseId
                    val selected = !enrollment.isStandaloneClient() && house == enrollment.greenhouseId && device.enabled && !device.communicationSuspended
                    val title = names[house] ?: "Server · ${device.id.takeLast(8)}"
                    val status = when {
                        !device.enabled -> "Revoked"
                        device.communicationSuspended -> "Disconnected"
                        device.online -> "Online"
                        else -> "Offline"
                    }
                    val tint = when (status) {
                        "Online" -> DashboardTokens.Green
                        "Revoked" -> DashboardTokens.Danger
                        else -> DashboardTokens.Amber
                    }
                    val menu = buildList<Pair<String, () -> Unit>> {
                        if (device.enabled) {
                            if (house != null) add("Replace server" to { perform {
                                invitation = gateway.createServerInvitation(house, names[house] ?: "Greenhouse", device.id)
                            } })
                            add((if (device.communicationSuspended) "Reconnect" else "Disconnect") to { perform {
                                gateway.setDeviceConnected(device.id, device.communicationSuspended)
                            } })
                            add("Revoke server" to { perform { gateway.setDeviceEnabled(device.id, false) } })
                        }
                    }
                    val version = resolveServerVersion(item, report)
                    val subtitle = listOfNotNull("Server phone", version.label.takeUnless { it == "—" },
                        "Viewing".takeIf { selected }).joinToString(" · ")
                    PhoneCard(title, subtitle, DashboardIcon.House, status, tint, menu) {
                        if (device.enabled) {
                            if (!selected && house != null && !device.communicationSuspended) TextButton(onClick = {
                                secure.saveCloudEnrollment(enrollment.copy(greenhouseId = house, localSensors = false))
                            }) { Text("Use this server", color = DashboardTokens.Amber) }
                            var softwareOpen by remember { mutableStateOf(false) }
                            val control = serverUpdateControl(device)
                            val software = when {
                                device.requestedUpdateCode != null && device.requestedUpdateCode > (device.appVersionCode ?: 0) -> "Update status"
                                control?.target != null -> "Update available"
                                version.comparison == ServerVersion.Older || version.comparison == ServerVersion.Newer -> "Versions differ"
                                else -> "Software"
                            }
                            HorizontalDivider(color = DashboardTokens.PanelEdge)
                            Row(Modifier.fillMaxWidth().clickable { softwareOpen = !softwareOpen }.heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(software, Modifier.weight(1f), color = if (software == "Software") DashboardTokens.Muted else DashboardTokens.Amber,
                                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                if (control?.target != null) Text(device.latestReleaseName ?: "Build ${control.target}",
                                    color = DashboardTokens.Muted, fontSize = 14.sp)
                                Text(if (softwareOpen) "  ⌃" else "  ›", color = DashboardTokens.Muted)
                            }
                            if (softwareOpen) ServerVersionRow(item, report, d, t) { target ->
                                gateway.requestServerUpdate(device, target)
                                devices = gateway.devices()
                            }
                        } else if (house != null) TextButton(onClick = { perform {
                            invitation = gateway.createServerInvitation(house, names[house] ?: "Greenhouse", device.id)
                        } }) { Text("Pair again", color = DashboardTokens.Amber) }
                    }
                } }
                if (servers.isEmpty() && loaded) Text("No server phones paired.", color = DashboardTokens.Muted)
                if (pairingChoices == null && invitation == null) DeviceAction("Pair server phone", true, d, t, Modifier.fillMaxWidth()) {
                    perform {
                        val plan = try { GreenhousePlanCache.refresh(context, enrollment, gateway) }
                            catch (error: CloudApiException) { if (error.statusCode == 404) null else throw error }
                        val available = plan?.houses.orEmpty().filter { it.active && it.serverGreenhouseId == null && it.hostingGreenhouseId == null }
                        if (available.isNotEmpty()) pairingChoices = available
                        else invitation = gateway.createServerInvitation("greenhouse-${UUID.randomUUID()}", "Greenhouse ${servers.count { it.device.enabled } + 1}")
                    }
                }
                pairingChoices?.let { choices ->
                    Text("Where will this server collect readings?", color = Color.White, fontSize = t(16f))
                    choices.forEach { house ->
                        DeviceAction(house.name, false, d, t) { perform {
                            invitation = gateway.createServerInvitation("greenhouse-${UUID.randomUUID()}", house.name, planHouseId = house.id)
                            pairingChoices = null
                        } }
                    }
                    DeviceAction("New greenhouse", false, d, t) { perform {
                        invitation = gateway.createServerInvitation("greenhouse-${UUID.randomUUID()}", "Greenhouse ${servers.count { it.device.enabled } + 1}")
                        pairingChoices = null
                    } }
                    DeviceAction("Cancel", false, d, t) { pairingChoices = null }
                }
                invitation?.let { invite ->
                    Row(
                        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(d(14f))).padding(d(10f)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(serverPairingQrBitmap(serverPairingPayload(invite.displayCode)).asImageBitmap(), "Temporary server pairing QR code", Modifier.size(d(150f)))
                        Spacer(Modifier.width(d(16f)))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(d(6f))) {
                            Text("Scan on the greenhouse phone", color = DashboardTokens.Background, fontSize = t(17f), fontWeight = FontWeight.ExtraBold)
                            Text("Expires in 2 minutes. You must approve the server after it scans.", color = Color.DarkGray, fontSize = t(13f))
                            DeviceAction("Close QR", false, d, t) { invitation = null }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The primary client-side entry point for adding a greenhouse server.
 *
 * Opening Connectivity creates the short-lived invitation immediately so the
 * customer never has to discover a separate Add Server action before scanning.
 * The invitation still remains one-use and the server is not enrolled until the
 * signed-in client explicitly approves the pending request.
 */
@Composable
fun CloudServerPairingPanel(
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
    modifier: Modifier = Modifier,
    report: DeviceStatus? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val secure = remember { SecureSettingsStore(context) }
    val enrollment = remember { secure.cloudEnrollment() }
    val configuration = remember { runCatching { CloudRuntime.configurationOrNull() }.getOrNull() }
    val gateway = remember(configuration, enrollment) {
        if (configuration != null && enrollment?.role == CloudDeviceRole.ViewerClient) runCatching {
            CognitoAuthManager(context, configuration).also(CognitoAuthManager::initialize).gateway(enrollment.deviceId)
        }.getOrNull() else null
    }
    var invitation by remember { mutableStateOf<ServerPairingInvitation?>(null) }
    var pendingRequest by remember { mutableStateOf<ServerPairingRequest?>(null) }
    var devices by remember { mutableStateOf<List<AccountDevice>>(emptyList()) }
    var expiresInSeconds by remember { mutableStateOf(0L) }
    var approved by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var confirmRevoke by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    var inventoryVerified by remember(gateway) { mutableStateOf(false) }
    var refreshError by remember(gateway) { mutableStateOf<String?>(null) }

    suspend fun refreshDevices(api: AuthenticatedCloudGateway) {
        try {
            devices = api.devices()
            inventoryVerified = true
        } catch (failure: Exception) {
            inventoryVerified = false
            throw failure
        }
    }

    suspend fun createInvitation(
        greenhouseId: String? = null,
        greenhouseName: String? = null,
        replaceServerDeviceId: String? = null
    ) {
        val api = requireNotNull(gateway)
        refreshDevices(api)
        val serverNumber = devices.count { it.device.role == CloudDeviceRole.GreenhouseServer && it.device.enabled } + 1
        val attached = if (greenhouseId == null && replaceServerDeviceId == null) selectedStandalonePlanHouse(context, enrollment, api) else null
        invitation = api.createServerInvitation(
            greenhouseId = greenhouseId ?: "greenhouse-${UUID.randomUUID()}",
            greenhouseName = greenhouseName ?: attached?.name ?: "Greenhouse $serverNumber",
            replaceServerDeviceId = replaceServerDeviceId, planHouseId = attached?.id
        )
        pendingRequest = null
        approved = false
        message = null
    }

    fun generateNewCode() {
        scope.launch {
            busy = true
            runCatching { createInvitation() }.onFailure { message = accountErrorMessage(it) }
            busy = false
        }
    }

    LaunchedEffect(gateway) {
        if (gateway == null) return@LaunchedEffect
        busy = true
        runCatching {
            refreshDevices(gateway)
            pendingRequest = gateway.pendingServerPairings().firstOrNull()
            val selectedGreenhouse = enrollment?.greenhouseId.orEmpty()
            val knownServer = connectivityServerCandidates(devices, selectedGreenhouse).isNotEmpty()
            if (pendingRequest == null && !knownServer) createInvitation()
        }.onFailure { refreshError = accountErrorMessage(it) }
        busy = false
        while (true) {
            val invite = invitation
            expiresInSeconds = invite?.let { ((it.expiresAtEpochMs - System.currentTimeMillis()) / 1_000L).coerceAtLeast(0L) } ?: 0L
            runCatching {
                refreshDevices(gateway)
                pendingRequest = gateway.pendingServerPairings().firstOrNull()
            }.onSuccess { refreshError = null }.onFailure { refreshError = accountErrorMessage(it) }
            if (invite != null && expiresInSeconds == 0L && pendingRequest == null && !approved) {
                runCatching { createInvitation() }.onFailure { message = accountErrorMessage(it) }
            }
            delay(1_000)
        }
    }

    Column(
        modifier.background(DashboardTokens.PanelRaised, RoundedCornerShape(d(18f)))
            .border(d(1f), DashboardTokens.PanelEdge, RoundedCornerShape(d(18f)))
            .padding(d(18f)),
        verticalArrangement = Arrangement.spacedBy(d(12f))
    ) {
        val selectedGreenhouse = enrollment?.greenhouseId.orEmpty()
        val selectedServers = connectivityServerCandidates(devices, selectedGreenhouse)
        val activeServer = selectedServers.firstOrNull { it.device.enabled && !it.device.communicationSuspended }
        val disconnectedServer = selectedServers.firstOrNull { it.device.enabled && it.device.communicationSuspended }
        val revokedServer = selectedServers.firstOrNull { !it.device.enabled }
        val revocableServer = activeServer ?: disconnectedServer
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if(revocableServer==null)"Pair greenhouse server" else "Greenhouse connection", color = Color.White, fontSize = t(24f), fontWeight = FontWeight.ExtraBold)
                if(invitation!=null)Text(
                    "Scan on the greenhouse phone.",
                    color = DashboardTokens.Muted,
                    fontSize = t(15f),
                    lineHeight = t(19f)
                )
            }
            if (busy) CircularProgressIndicator(Modifier.size(d(24f)), color = DashboardTokens.Amber, strokeWidth = d(3f))
        }

        when {
            configuration == null -> Text("Server pairing is unavailable in this local build.", color = DashboardTokens.Muted, fontSize = t(13f))
            enrollment?.role != CloudDeviceRole.ViewerClient -> Text("Pairing codes are displayed on an authorized client phone.", color = DashboardTokens.Muted, fontSize = t(13f))
            gateway == null -> Text("Sign in again to create a server pairing code.", color = DashboardTokens.Danger, fontSize = t(13f))
            confirmDisconnect && activeServer != null -> {
                Text("Disconnect this greenhouse server?", color = DashboardTokens.Amber, fontSize = t(22f), fontWeight = FontWeight.ExtraBold)
                Text("Communication pauses, but the device credentials and greenhouse data remain registered. You can reconnect it without scanning again.", color = DashboardTokens.Muted, fontSize = t(15f), lineHeight = t(20f))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(d(10f))) {
                    DeviceAction("Cancel", false, d, t, Modifier.fillMaxWidth()) { confirmDisconnect = false }
                    DeviceAction("Confirm Disconnect", true, d, t, Modifier.fillMaxWidth()) {
                        val server = activeServer
                        scope.launch {
                            busy = true
                            runCatching {
                                gateway.setDeviceConnected(server.device.id, false)
                                refreshDevices(gateway); invitation = null; pendingRequest = null; approved = false; confirmDisconnect = false
                                message = null
                            }.onFailure { message = accountErrorMessage(it) }
                            busy = false
                        }
                    }
                }
            }
            confirmRevoke && revocableServer != null -> {
                Text("Revoke this greenhouse server?", color = DashboardTokens.Danger, fontSize = t(22f), fontWeight = FontWeight.ExtraBold)
                Text("Monitoring data stays saved. The server loses access immediately and can be paired again with a new QR code.", color = DashboardTokens.Muted, fontSize = t(15f), lineHeight = t(20f))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(d(10f))) {
                    DeviceAction("Cancel", false, d, t, Modifier.fillMaxWidth()) { confirmRevoke = false }
                    DeviceAction("Confirm Revoke Server", false, d, t, Modifier.fillMaxWidth(), danger = true) {
                        val server = revocableServer
                        scope.launch {
                            busy = true
                            runCatching {
                                gateway.setDeviceEnabled(server.device.id, false)
                                refreshDevices(gateway)
                                invitation = null; pendingRequest = null; approved = false; confirmRevoke = false
                                message = null
                            }.onFailure { message = accountErrorMessage(it) }
                            busy = false
                        }
                    }
                }
            }
            approved -> {
                Text("Greenhouse server approved", color = DashboardTokens.Green, fontSize = t(18f), fontWeight = FontWeight.ExtraBold)
                Text("Your client can now monitor this greenhouse.", color = DashboardTokens.Muted, fontSize = t(15f))
                DeviceAction("Pair another server", true, d, t, Modifier.fillMaxWidth()) { generateNewCode() }
            }
            pendingRequest != null -> {
                Text("Approval required", color = DashboardTokens.Amber, fontSize = t(18f), fontWeight = FontWeight.ExtraBold)
                Text("The greenhouse phone scanned the code. Approve it to finish pairing.", color = DashboardTokens.Muted, fontSize = t(13f))
                DeviceAction("Approve greenhouse server", true, d, t, Modifier.fillMaxWidth()) {
                    val request = pendingRequest ?: return@DeviceAction
                    scope.launch {
                        busy = true
                        runCatching { gateway.approveServerPairing(request.requestId) }
                            .onSuccess {
                                secure.saveCloudEnrollment(requireNotNull(enrollment).copy(greenhouseId = request.greenhouseId, localSensors=false))
                                approved = true; invitation = null; pendingRequest = null; message = null
                            }
                            .onFailure { message = accountErrorMessage(it) }
                        busy = false
                    }
                }
            }
            invitation == null && activeServer != null -> {
                ServerConnectionStatus(activeServer.device, inventoryVerified, t)
                ServerVersionRow(activeServer, report, d, t) { target ->
                    gateway.requestServerUpdate(activeServer.device, target)
                    refreshDevices(gateway)
                }
                Text("Disconnect temporarily, revoke its credentials, or replace it without losing greenhouse settings.", color = DashboardTokens.Muted, fontSize = t(15f), lineHeight = t(20f))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(d(10f))) {
                    DeviceAction("Replace Server", false, d, t, Modifier.fillMaxWidth()) {
                        val server = activeServer
                        scope.launch {
                            busy = true
                            runCatching {
                                createInvitation(selectedGreenhouse, "Greenhouse", server.device.id)
                            }.onFailure { message = accountErrorMessage(it) }
                            busy = false
                        }
                    }
                    DeviceAction("Disconnect Server", false, d, t, Modifier.fillMaxWidth()) { confirmDisconnect = true }
                    DeviceAction("Revoke Server", false, d, t, Modifier.fillMaxWidth(), danger = true) { confirmRevoke = true }
                }
            }
            invitation == null && disconnectedServer != null -> {
                Text("Greenhouse server disconnected", color = DashboardTokens.Amber, fontSize = t(22f), fontWeight = FontWeight.ExtraBold)
                Text("Credentials and greenhouse data are preserved. Reconnecting does not require a new QR code.", color = DashboardTokens.Muted, fontSize = t(15f), lineHeight = t(20f))
                DeviceAction("Reconnect Server", true, d, t, Modifier.fillMaxWidth()) {
                    val server = disconnectedServer
                    scope.launch {
                        busy = true
                        runCatching {
                            gateway.setDeviceConnected(server.device.id, true)
                            refreshDevices(gateway)
                            message = null
                        }.onFailure { message = accountErrorMessage(it) }
                        busy = false
                    }
                }
                DeviceAction("Revoke Server", false, d, t, Modifier.fillMaxWidth(), danger = true) {
                    confirmRevoke = true
                }
            }
            invitation == null && revokedServer != null -> {
                Text("Greenhouse server revoked", color = DashboardTokens.Danger, fontSize = t(18f), fontWeight = FontWeight.ExtraBold)
                Text("Its old credential cannot reconnect. Pair again to issue a fresh device credential while preserving greenhouse data.", color = DashboardTokens.Muted, fontSize = t(13f))
                DeviceAction("Pair Again", true, d, t, Modifier.fillMaxWidth()) {
                    val server = revokedServer
                    scope.launch {
                        busy = true
                        runCatching { createInvitation(server.device.greenhouseId ?: selectedGreenhouse, "Greenhouse", server.device.id) }.onFailure { message = accountErrorMessage(it) }
                        busy = false
                    }
                }
            }
            invitation != null -> {
                val invite = requireNotNull(invitation)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(d(154f)).background(Color.White, RoundedCornerShape(d(12f))).padding(d(5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            serverPairingQrBitmap(serverPairingPayload(invite.displayCode)).asImageBitmap(),
                            "Temporary server pairing QR code",
                            Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.width(d(14f)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(d(7f))) {
                        Text("Ready to scan", color = DashboardTokens.Green, fontSize = t(17f), fontWeight = FontWeight.ExtraBold)
                        Text("Expires in ${expiresInSeconds / 60}:${(expiresInSeconds % 60).toString().padStart(2, '0')}", color = Color.White, fontSize = t(14f), fontWeight = FontWeight.Bold)
                        Text("On the greenhouse phone, choose Scan QR Code to Pair as Server.", color = DashboardTokens.Muted, fontSize = t(12f))
                        DeviceAction("Refresh code", false, d, t, Modifier.fillMaxWidth()) { generateNewCode() }
                    }
                }
            }
        }
        (message ?: refreshError)?.let { Text(it, color = DashboardTokens.Danger, fontSize = t(15f), lineHeight = t(20f)) }
    }
}

@Composable
internal fun ServerConnectionStatus(server: RegisteredDevice, verified: Boolean, t: (Float) -> TextUnit) {
    val title = when {
        !verified -> "Server status unavailable"
        server.online -> "Greenhouse server online"
        server.lastSeenAtEpochMs == null -> "Waiting for first heartbeat"
        else -> "Greenhouse server offline"
    }
    Text(title, color = if (verified && server.online) DashboardTokens.Green else DashboardTokens.Amber,
        fontSize = t(22f), fontWeight = FontWeight.ExtraBold)
    val lastSeen = server.lastSeenAtEpochMs?.let {
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
            .format(java.util.Date(it))
    }
    Text(listOfNotNull("Paired · ${server.id.takeLast(8)}", lastSeen?.let { "Last heartbeat $it" }).joinToString(" · "),
        color = Color.White, fontSize = t(17f), fontWeight = FontWeight.Bold)
}

@Composable
private fun PhoneCard(
    title: String, subtitle: String, icon: DashboardIcon, status: String, statusColor: Color,
    menu: List<Pair<String, () -> Unit>>, content: @Composable () -> Unit = {}
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(DashboardTokens.PanelRaised, RoundedCornerShape(16.dp))
        .padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(DashboardTokens.Amber.copy(alpha = .10f), RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center) { DashboardIconView(icon, DashboardTokens.Amber, Modifier.size(21.dp), null) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, color = DashboardTokens.Muted, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(6.dp).background(statusColor, RoundedCornerShape(3.dp)))
                    Spacer(Modifier.width(5.dp))
                    Text(status, color = statusColor, fontSize = 12.sp)
                }
            }
            if (menu.isNotEmpty()) Box {
                IconButton(onClick = { menuOpen = true }) {
                    DashboardIconView(DashboardIcon.More, DashboardTokens.Muted, Modifier.size(20.dp), "Options for $title")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = DashboardTokens.PanelRaised) {
                    menu.forEach { (label, action) -> DropdownMenuItem(text = {
                        Text(label, color = if (label == "Revoke server" || label == "Remove phone") DashboardTokens.Danger else Color.White)
                    }, onClick = { menuOpen = false; action() }) }
                }
            }
        }
        content()
    }
}

@Composable
private fun DeviceRow(title: String, subtitle: String, status: Color, d: (Float) -> Dp, t: (Float) -> TextUnit, actions: @Composable () -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Color(0x55101416), RoundedCornerShape(d(14f)))
            .padding(horizontal = d(14f), vertical = d(10f))
    ) {
        if (maxWidth < d(700f)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(d(10f))) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(d(10f)).background(status, RoundedCornerShape(d(8f))))
                    Spacer(Modifier.width(d(10f)))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = t(17f), fontWeight = FontWeight.Bold)
                        Text(subtitle, color = DashboardTokens.Muted, fontSize = t(13f))
                    }
                }
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(d(8f)),
                    horizontalAlignment = Alignment.Start
                ) { actions() }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(d(10f)).background(status, RoundedCornerShape(d(8f))))
                Spacer(Modifier.width(d(10f)))
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = t(16f), fontWeight = FontWeight.Bold)
                    Text(subtitle, color = DashboardTokens.Muted, fontSize = t(12f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(d(7f)), verticalAlignment = Alignment.CenterVertically) { actions() }
            }
        }
    }
}

@Composable
internal fun DeviceAction(
    label: String,
    primary: Boolean,
    d: (Float) -> Dp,
    t: (Float) -> TextUnit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val buttonModifier = modifier.heightIn(min = d(54f))
    val labelText: @Composable (Color) -> Unit = { color ->
        Text(
            text = label,
            color = color,
            fontSize = t(16f),
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1
        )
    }
    when {
        danger -> Button(
            onClick = onClick,
            modifier = buttonModifier,
            shape = RoundedCornerShape(d(14f)),
            colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.Danger, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = d(18f), vertical = d(10f))
        ) { labelText(Color.White) }
        primary -> Button(
            onClick = onClick,
            modifier = buttonModifier,
            shape = RoundedCornerShape(d(14f)),
            colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.Amber, contentColor = DashboardTokens.Background),
            contentPadding = PaddingValues(horizontal = d(18f), vertical = d(10f))
        ) { labelText(DashboardTokens.Background) }
        else -> OutlinedButton(
            onClick = onClick,
            modifier = buttonModifier,
            shape = RoundedCornerShape(d(14f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = d(18f), vertical = d(10f))
        ) { labelText(Color.White) }
    }
}

@Composable
internal fun ServerVersionRow(
    item: AccountDevice, report: DeviceStatus?, d: (Float) -> Dp, t: (Float) -> TextUnit, request: suspend (Int) -> Unit
) {
    val device = item.device
    val version = resolveServerVersion(item, report)
    val comparison = when (version.comparison) {
        ServerVersion.Unknown -> if (device.lastSeenAtEpochMs == null) "Waiting for first heartbeat"
            else "Check the version in Settings → General on the greenhouse phone."
        ServerVersion.Same -> "Versions match"
        ServerVersion.Newer -> "Update this client"
        ServerVersion.Older -> "Client has a newer version"
    }
    val control = serverUpdateControl(device)
    val source = if (version.fromHouseReport) "Last greenhouse report" else "Server"
    val clientVersion = studio.junecity.greenhouse.BuildConfig.VERSION_NAME
    val detail = control?.detail ?: comparison
    Text("Client $clientVersion  ·  $source ${version.label}\n$detail",
        color = if (control?.target != null || version.comparison in listOf(ServerVersion.Older, ServerVersion.Newer))
            DashboardTokens.Amber else DashboardTokens.Muted,
        fontSize = t(15f))
    if (device.installMode() == InstallMode.MANUAL && device.enabled && !device.communicationSuspended &&
        control?.target == null && device.requestedUpdateCode == null) {
        var showSetup by remember(device.id) { mutableStateOf(false) }
        androidx.compose.material3.TextButton(onClick = { showSetup = !showSetup }) {
            Text(if (showSetup) "Hide setup steps" else "Set up remote updates", color = DashboardTokens.Amber)
        }
        if (showSetup) Text(remoteSetupHelp(device.appVersionCode), color = DashboardTokens.Muted, fontSize = t(15f))
    }
    // Keep each request bound to the server that was displayed at the moment of the tap.
    val scope = rememberCoroutineScope()
    var sending by remember(device.id) { mutableStateOf(false) }
    var error by remember(device.id, control?.target) { mutableStateOf<String?>(null) }
    val target = control?.target
    if (sending) {
        Text("Sending update request…", color = DashboardTokens.Muted, fontSize = t(15f))
    } else if (target != null) {
        val canInstall = device.installMode() != InstallMode.MANUAL
        DeviceAction(if (canInstall) "Update server" else "Send install reminder",
            canInstall, d, t, Modifier.fillMaxWidth()) {
            if (!sending) {
                sending = true
                error = null
                scope.launch {
                    try {
                        request(target)
                    } catch (failure: kotlinx.coroutines.CancellationException) {
                        throw failure
                    } catch (failure: Exception) {
                        error = accountErrorMessage(failure)
                    } finally {
                        sending = false
                    }
                }
            }
        }
    }
    error?.let { Text(it, color = DashboardTokens.Danger, fontSize = t(15f)) }
}
