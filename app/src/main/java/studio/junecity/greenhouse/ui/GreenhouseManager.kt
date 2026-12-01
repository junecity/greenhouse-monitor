package studio.junecity.greenhouse.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import studio.junecity.greenhouse.cloud.*
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*

internal val LocalGreenhousePlanGateway = staticCompositionLocalOf<AuthenticatedCloudGateway?> { null }

private data class PlanPurchase(val extras: Int, val activateId: String? = null, val activateName: String? = null, val createLocal: Boolean = false, val manageExisting: Boolean = false)
private data class HouseRow(val id: String, val name: String, val local: GreenhouseConfig?, val remote: PlanHouse?, val onStandalonePhone: Boolean = false, val rememberedServerId: String? = null)

private fun GreenhousePlanState.hasComplimentarySlot() = complimentarySlot && houses.none { it.complimentary }

private fun GreenhousePlanState.hasOpenSlot(): Boolean =
    hasComplimentarySlot() || houses.none { it.free } || houses.count { it.active && !it.free && !it.grandfathered } < extraSlots

@Composable
internal fun GreenhouseManager(prefs: AppPreferences, sensors: List<GoveeSensor>, editable: Boolean,
    onPrefs: ((AppPreferences) -> AppPreferences) -> Unit, onSelect: () -> Unit, onCreated: () -> Unit,
    owner: CloudEnrollment? = SecureSettingsStore(LocalContext.current).cloudEnrollment(),
    suppliedApi: AuthenticatedCloudGateway? = LocalGreenhousePlanGateway.current, picking: Boolean = false) {
    val context = LocalContext.current
    val api = remember(owner, suppliedApi) {
        suppliedApi ?: owner?.let { o -> CloudRuntime.configurationOrNull()?.let { gatewayForEnrollment(context, it, o) } }
    }
    key(owner, api) {
        val secure = remember(context) { SecureSettingsStore(context) }
        val cache = remember(owner) { owner?.let { GreenhousePlanCache(context, it) } }
        var plan by remember { mutableStateOf<GreenhousePlanState?>(null) }
        var message by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        var newName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
        var purchase by remember { mutableStateOf<PlanPurchase?>(null) }
        var renaming by remember { mutableStateOf<HouseRow?>(null) }
        var remove by remember { mutableStateOf<HouseRow?>(null) }
        var pause by remember { mutableStateOf<HouseRow?>(null) }
        var bindHere by remember { mutableStateOf<PlanHouse?>(null) }
        val scope = rememberCoroutineScope()
        val canBuy = owner?.role == CloudDeviceRole.ViewerClient && owner.deviceSecret == null
        val addingFromViewer = canBuy && !owner.isStandaloneClient()
        val latestPreferences by rememberUpdatedState(onPrefs)
        val currentPlan = plan
        val standaloneOwner = remember(owner) { owner?.takeIf { addingFromViewer }?.let { GreenhousePlanCache.localCollector(context, it) } }
        val standaloneCache = remember(standaloneOwner) { standaloneOwner?.let { GreenhousePlanCache(context, it) } }
        val standaloneStore = remember(context) { AppPreferencesStore(context, "_standalone") }
        var localEdit by remember { mutableIntStateOf(0) }
        val phoneHouses = remember(standaloneOwner, currentPlan, localEdit) {
            if (standaloneOwner != null && standaloneStore.hasSavedSettings) standaloneStore.loadForMonitoring(standaloneOwner).greenhouses else emptyList()
        }
        val rows = prefs.greenhouses.map { house ->
            val id = cache?.canonicalId(house, plan) ?: house.id
            HouseRow(id, house.name, house, plan?.houses?.find { it.id == id })
        }.toMutableList()
        val localSensorCounts = prefs.houseSensorCounts(sensors, System.currentTimeMillis())
        val listed = rows.mapTo(mutableSetOf()) { it.id }
        for (house in phoneHouses) {
            val id = checkNotNull(standaloneCache).canonicalId(house, plan)
            if (listed.add(id)) {
                val entry = plan?.houses?.find { it.id == id }
                rows += HouseRow(id, entry?.name ?: house.name, house, entry, onStandalonePhone = true)
            }
        }
        plan?.houses?.filterNot { it.id in listed }?.forEach { house -> rows += HouseRow(house.id, house.name, null, house) }

        if (picking && plan == null) cache?.previousServerHouse()?.let { (id, name) ->
            if (rows.none { it.id == id }) rows += HouseRow(id, name, null, null, rememberedServerId = owner?.greenhouseId)
        }

        val pending = cache?.pendingAddition()
        val alreadyActivated = pending != null && currentPlan?.houses?.any { it.id == pending.first && it.active } == true
        val hasRoom = currentPlan?.hasOpenSlot() == true
        val canExpand = canBuy && currentPlan?.checkoutAvailable == true &&
            currentPlan.extraSlots < currentPlan.maxExtraSlots
        val includedHouse = currentPlan?.houses?.firstOrNull { it.free }
        val fullPlanReason = if (includedHouse != null && currentPlan.extraSlots == 0)
            "${includedHouse.name} uses your one included monitoring slot."
        else "All greenhouse slots on your plan are in use."
        var slotRefused by remember(currentPlan) { mutableStateOf(false) }
        val setupOnly = !alreadyActivated && (!hasRoom || slotRefused) && !canExpand

        fun saveSetup(name: String) {
            val planNow = checkNotNull(plan)
            val id = checkNotNull(cache).pendingAddition(name).first
            if (addingFromViewer) cache.openNewStandaloneHouse(planNow, id, setupName = name)
            else latestPreferences { previous ->
                val layout = GreenhouseConfig(id = id, name = name, billingHouseId = id, setupOnly = true,
                    monitoringUntilEpochMs = 0)
                previous.copy(greenhouses = previous.greenhouses + layout, activeGreenhouseId = id)
            }
            cache.completeAddition(id)
            newName = null
            message = null
            onCreated()
        }

        fun accept(updated: GreenhousePlanState) {
            check(secure.cloudEnrollment() == owner) { "Enrollment changed" }
            if (plan != null && plan!!.revision > updated.revision) return
            plan = updated
            cache?.record(updated)
            if (owner != null) standaloneCache?.record(updated, authenticatedAs = owner)
            if (cache != null && cache.applyTo(prefs) != prefs) latestPreferences { cache.applyTo(it) }
        }

        fun runAction(block: suspend () -> Unit) {
            if (busy) return
            message = null
            busy = true
            scope.launch {
                try { check(secure.cloudEnrollment() == owner) { "Enrollment changed" }; block() }
                catch (cancel: CancellationException) { throw cancel }
                catch (e: Exception) {
                    message = when {
                        e is CloudApiException && e.statusCode == 403 -> "Manage this greenhouse from the phone signed in to its account."
                        e is CloudApiException && e.statusCode == 409 -> "The greenhouse plan changed. Refresh the plan and try again."
                        renaming != null -> "Couldn’t save the name. Check your connection and try again."
                        else -> "Could not update your plan. Check your connection and try again."
                    }
                } finally { busy = false }
            }
        }

        suspend fun refresh() {
            if (api != null && owner != null) accept(GreenhousePlanCache.refresh(context, owner, api))
            else message = "Sign in to manage additional greenhouses."
        }

        fun checkout(wanted: PlanPurchase) {
            when {
                !canBuy -> message = "Open Settings → Greenhouses on the client phone to change the monthly plan."
                plan?.checkoutAvailable != true -> message = "Greenhouse subscriptions are unavailable for this account."
                wanted.extras > (plan?.maxExtraSlots ?: 0) -> message = "You’ve reached the largest available greenhouse plan."
                else -> purchase = wanted
            }
        }

        suspend fun activate(id: String, name: String, createLocal: Boolean) {
            val gateway = api ?: error("Missing greenhouse account")
            val entry = plan?.houses?.find { it.id == id }
            val updated = try {
                when {
                    entry == null -> gateway.activatePlanHouse(id, name)
                    createLocal && entry.active -> gateway.getGreenhousePlan()
                    else -> gateway.resumePlanHouse(id)
                }
            } catch (e: CloudApiException) {
                if (e.statusCode == 409 && e.message == "greenhouse_plan_required") {
                    if (createLocal && !canExpand) {
                        slotRefused = true
                        newName = name
                    } else if (!canExpand) {
                        refresh()
                        message = "Your floor plan is saved. There are no open monitoring slots."
                    } else checkout(PlanPurchase((plan?.extraSlots ?: 0) + 1, id, name, createLocal))
                    return
                }
                throw e
            }
            accept(updated)
            val confirmed = updated.houses.single { it.id == id && it.active }
            if (createLocal && addingFromViewer) {
                checkNotNull(cache).openNewStandaloneHouse(updated, id)
                cache.completeAddition(id)
                onCreated()
            } else if (createLocal) {
                latestPreferences { previous ->
                    val current = previous.greenhouses.firstOrNull { cache?.canonicalId(it, updated) == id || it.id == id }
                    val added = if (current != null) previous.greenhouses.map {
                        if (it.id == current.id) it.copy(name=confirmed.name,billingHouseId=id) else it
                    } else previous.greenhouses + GreenhouseConfig(id=id, name=confirmed.name, billingHouseId=id)
                    val saved = previous.copy(greenhouses=added, activeGreenhouseId=current?.id ?: id)
                    cache?.applyTo(saved) ?: saved
                }
                cache?.completeAddition(id)
                onCreated()
            } else if (updated.houses.first { it.id == id }.pauseAtEpochMs > 0) {
                message = "Google Play still has a lower capacity scheduled. Manage your subscription to keep this greenhouse monitoring."
            } else message = "$name is monitoring."
        }

        LaunchedEffect(api, owner) {
            try { refresh() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { message = if (picking) "Showing saved greenhouses. Connect to refresh the list." else "Plan unavailable. Connect to check your subscription." }
        }

        val offered = purchase
        if (offered != null && api != null) GreenhousePlanCheckoutDialog(api, offered.extras,
            onVerified = { updated ->
                accept(updated)
                purchase = null
                if (offered.activateId != null && offered.activateName != null && updated.extraSlots >= offered.extras) {
                    runAction { activate(offered.activateId, offered.activateName, offered.createLocal) }
                }
            },
            onDismiss = { purchase = null; runAction { refresh() } }, manageExisting = offered.manageExisting)

        val unboundPrimary = rows.firstOrNull { row ->
            owner.isStandaloneClient() && row.local?.id == "main" && row.local.billingHouseId == null &&
                row.remote == null && plan != null && cache?.isLocalLegacy(row.local) == false
        }
        bindHere?.let { house ->
            AlertDialog(onDismissRequest={ bindHere=null }, containerColor=DashboardTokens.PanelRaised,
                title={ Text("Use ${house.name} on this phone?", color=Color.White) },
                text={ Text("Choose this if your phone and sensors are in that greenhouse. Future readings from its local floor plan will use this greenhouse’s monitoring access.", color=DashboardTokens.Muted) },
                confirmButton={ TextButton(onClick={
                    bindHere=null
                    runAction {
                        val updated = checkNotNull(api).getGreenhousePlan()
                        val confirmed = updated.houses.single { it.id == house.id && it.active && it.serverGreenhouseId == null && it.hostingGreenhouseId == null }
                        accept(updated)
                        if (addingFromViewer) checkNotNull(cache).openNewStandaloneHouse(updated, confirmed.id)
                        else latestPreferences { previous ->
                            val existing = previous.greenhouses.firstOrNull { cache?.canonicalId(it,updated) == confirmed.id }
                                ?: unboundPrimary?.local?.let { target -> previous.greenhouses.find { it.id == target.id } }
                            val selected = existing?.copy(name=confirmed.name,billingHouseId=confirmed.id)
                                ?: GreenhouseConfig(id=confirmed.id,name=confirmed.name,billingHouseId=confirmed.id)
                            val layouts = if (existing == null) previous.greenhouses + selected else
                                previous.greenhouses.map { if (it.id == selected.id) selected else it }
                            checkNotNull(cache).applyTo(previous.copy(activeGreenhouseId=selected.id,greenhouses=layouts))
                        }
                        onSelect()
                    }
                }) { Text("Use this greenhouse") } },
                dismissButton={ TextButton(onClick={ bindHere=null }) { Text("Cancel") } })
        }
        renaming?.let { target ->
            var name by androidx.compose.runtime.saveable.rememberSaveable(target.id) { mutableStateOf(target.name) }
            AlertDialog(onDismissRequest = { if (!busy) renaming = null }, containerColor = DashboardTokens.PanelRaised,
                title = { Text("Rename greenhouse", color = Color.White) },
                text = {
                    Column {
                        OutlinedTextField(name, { name = it.take(120) }, label = { Text("Greenhouse name") },
                            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = darkFieldColors())
                        message?.let { Text(it, color = DashboardTokens.Muted) }
                    }
                },
                confirmButton = { TextButton(enabled = !busy && name.isNotBlank(), onClick = {
                    val updatedName = name.trim()
                    runAction {
                        if (target.remote != null) {
                            accept(checkNotNull(api).renamePlanHouse(target.id, updatedName))
                        } else {
                            val local = checkNotNull(target.local)
                            if (target.onStandalonePhone) {
                                checkNotNull(secure.withCurrentEnrollment(checkNotNull(owner)) {
                                    check(GreenhousePlanCache.localCollector(context, owner) == standaloneOwner)
                                    val previous = standaloneStore.loadForMonitoring(standaloneOwner)
                                    standaloneStore.save(previous.copy(greenhouses = previous.greenhouses.map {
                                        if (it.id == local.id) it.copy(name = updatedName) else it
                                    }))
                                })
                                localEdit++
                            } else {
                                check(editable)
                                latestPreferences { previous -> previous.copy(greenhouses = previous.greenhouses.map {
                                    if (it.id == local.id) it.copy(name = updatedName) else it
                                }) }
                            }
                        }
                        renaming = null
                    }
                }) { Text("Save name", color = DashboardTokens.Amber) } },
                dismissButton = { TextButton(enabled = !busy, onClick = { renaming = null }) { Text("Cancel") } })
        }
        pause?.let { row ->
            AlertDialog(onDismissRequest = { pause = null }, containerColor=DashboardTokens.PanelRaised,
                title = { Text("Pause ${row.name}?", color=Color.White) },
                text = { Text("Monitoring and alerts continue through your paid period. Your readings, sensors and layout will be kept. Confirm the lower monthly plan in Google Play.", color=DashboardTokens.Muted) },
                confirmButton = { TextButton(onClick = {
                    pause = null
                    runAction {
                        val updated = checkNotNull(api).pausePlanHouse(row.id)
                        accept(updated)
                        checkout(PlanPurchase(updated.houses.count { it.active && !it.free && !it.grandfathered && !it.pauseRequested }))
                    }
                }) { Text("Review in Google Play") } },
                dismissButton = { TextButton(onClick = { pause = null }) { Text("Keep monitoring") } })
        }
        remove?.let { row ->
            AlertDialog(onDismissRequest = { remove = null }, containerColor=DashboardTokens.PanelRaised,
                title = { Text("Delete ${row.name}?", color=Color.White) },
                text = { Text("This removes its floor plan. Its sensor history is kept. You can manage your monthly plan separately.", color=DashboardTokens.Muted) },
                confirmButton = { TextButton(onClick = {
                    remove = null
                    runAction {
                        if (row.remote != null) accept(checkNotNull(api).removePlanHouse(row.id))
                        else if (row.local?.billingHouseId != null && !row.local.setupOnly) error("Check current plan")
                        row.local?.let { old -> latestPreferences { it.removeFloorPlan(old.id, sensors) } }
                    }
                }) { Text("Delete greenhouse", color=DashboardTokens.Danger) } },
                dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
        }

        val suggestion = pending?.second ?: generateSequence(2) { it + 1 }.map { "Greenhouse $it" }
            .first { name -> rows.none { it.name == name } }
        newName?.let { draft ->
            AlertDialog(onDismissRequest = { newName = null }, containerColor = DashboardTokens.PanelRaised,
                title = { Text("Add greenhouse", color = Color.White) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draft, { newName = it.take(120) }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Greenhouse name") }, colors = darkFieldColors())
                    Text(if (owner?.role == CloudDeviceRole.GreenhouseServer) "Server greenhouse" else "Standalone on this phone", color = Color.White, fontWeight = FontWeight.Bold)
                    val explanation = when {
                        setupOnly -> "$fullPlanReason You can save the floor plan now. Live readings and alerts need another monitoring slot."
                        !hasRoom && !alreadyActivated -> "An additional greenhouse needs a monthly subscription. Review the price in Google Play."
                        currentPlan?.hasComplimentarySlot() == true && includedHouse != null -> "Your complimentary slot covers live readings and alerts for this greenhouse."
                        addingFromViewer -> "Starts monitoring on this phone. You can pair a server later."
                        else -> "Your plan includes monitoring for this greenhouse."
                    }
                    Text(explanation, color = DashboardTokens.Muted)
                } },
                confirmButton = { TextButton(enabled = draft.isNotBlank() && !busy, onClick = {
                    val name = draft.trim()
                    newName = null
                    runAction {
                        if (setupOnly) {
                            saveSetup(name)
                            return@runAction
                        }
                        val id = checkNotNull(cache).pendingAddition(name).first
                        activate(id, name, true)
                    }
                }) { Text(if (setupOnly) "Save floor plan" else if (!hasRoom && !alreadyActivated) "Review subscription" else "Add", color = DashboardTokens.Amber) } },
                dismissButton = { TextButton(onClick = { newName = null }) { Text("Cancel") } })
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!picking && (editable || addingFromViewer)) Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !busy && currentPlan != null, onClick = { newName = suggestion },
                colors = ButtonDefaults.buttonColors(containerColor = DashboardTokens.Amber, contentColor = Color.Black)) {
                Text("Add greenhouse")
            }
            rows.forEach { row -> key(row.id, row.local?.id) {
                val local = row.local
                val entry = row.remote
                val serverId = entry?.serverGreenhouseId ?: entry?.hostingGreenhouseId ?: row.rememberedServerId
                val switchServer = owner?.role == CloudDeviceRole.ViewerClient && serverId != null &&
                    (owner.isStandaloneClient() || owner.greenhouseId != serverId)
                val viewing = !row.onStandalonePhone && local != null && prefs.activeGreenhouseId == local.id
                val canBind = owner?.role == CloudDeviceRole.ViewerClient && local == null && entry?.active == true && serverId == null
                val source = when {
                    viewing && owner.isStandaloneClient() -> "Standalone · This phone"
                    row.onStandalonePhone && serverId == null -> "Standalone · This phone"
                    serverId != null || (local != null && (owner?.role == CloudDeviceRole.GreenhouseServer || !editable)) -> "Server phone"
                    local != null -> "Standalone · This phone"
                    else -> "Standalone"
                }
                val needsAccess = entry == null && local?.isMonitoring() == false
                val status = when {
                    needsAccess && currentPlan == null -> "Access unverified"
                    needsAccess && !hasRoom -> "Additional monitoring slot needed"
                    needsAccess -> "Monitoring available"
                    entry?.active == false || local?.isMonitoring() == false -> "Monitoring paused"
                    entry?.complimentary == true -> "Complimentary · Monitoring on"
                    (entry?.pauseAtEpochMs ?: 0) > 0 -> "Pauses " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date(entry!!.pauseAtEpochMs))
                    entry?.pauseRequested == true -> "Pause requested"
                    entry?.active == true || local?.isMonitoring() == true -> "Monitoring on"
                    else -> null
                }
                val accessDetail = when {
                    entry?.active == false && currentPlan?.hasComplimentarySlot() == true -> "Your account has a complimentary slot. Resume monitoring to use it for this greenhouse at no charge."
                    !needsAccess -> null
                    currentPlan == null -> "Your floor plan is saved. Connect to check whether your plan covers live readings and alerts."
                    currentPlan.hasComplimentarySlot() && includedHouse != null -> "Your account has a complimentary slot. Start monitoring to use it for this greenhouse at no charge."
                    hasRoom -> "Your plan has room for this greenhouse. Start monitoring to receive live readings and alerts."
                    else -> {
                        val next = when {
                            !canBuy -> "Manage the plan on your signed-in client phone."
                            currentPlan.extraSlots >= currentPlan.maxExtraSlots -> "Your plan has reached its greenhouse limit."
                            !currentPlan.checkoutAvailable -> "Purchases are unavailable for this account."
                            else -> "Review the monthly price before subscribing."
                        }
                        "$fullPlanReason Live readings and alerts for ${row.name} need an extra monthly slot. $next"
                    }
                }
                val canChangePlan = entry != null && !entry.free && !entry.grandfathered && (canBuy || !entry.active)
                val canDelete = editable && local != null && prefs.greenhouses.size > 1
                val canRename = if (entry != null) canBuy || (owner?.role == CloudDeviceRole.GreenhouseServer && serverId == owner.greenhouseId)
                    else (editable || row.onStandalonePhone) && local != null && (owner == null || local.setupOnly || (currentPlan != null && local.billingHouseId == null))
                var options by remember { mutableStateOf(false) }
                val canOpen = switchServer || (!viewing && (canBind || local != null))
                val openHouse: () -> Unit = {
                    when {
                        switchServer -> {
                            val destination = owner.copy(greenhouseId = serverId, localSensors = false)
                            secure.withCurrentEnrollment(owner) {
                                val destinationCache = GreenhousePlanCache(context, destination)
                                destinationCache.selectViewerHouse(row.id)
                                secure.saveCloudEnrollment(destination)
                                currentPlan?.let { destinationCache.record(it) }
                            }
                            onSelect()
                        }
                        row.onStandalonePhone && standaloneOwner != null && local != null -> {
                            secure.withCurrentEnrollment(checkNotNull(owner)) {
                                check(GreenhousePlanCache.localCollector(context, owner) == standaloneOwner)
                                val saved = standaloneStore.loadForMonitoring(standaloneOwner)
                                if (saved.greenhouses.any { it.id == local.id }) {
                                    standaloneStore.save(saved.copy(activeGreenhouseId = local.id))
                                    secure.saveCloudEnrollment(standaloneOwner)
                                }
                            }
                            onSelect()
                        }
                        canBind -> bindHere = entry
                        local != null -> {
                            if (owner?.role == CloudDeviceRole.ViewerClient && !owner.isStandaloneClient()) cache?.selectViewerHouse(row.id)
                            latestPreferences { it.copy(activeGreenhouseId = local.id) }
                            onSelect()
                        }
                    }
                }
                if (picking) {
                    Surface(shape = RoundedCornerShape(12.dp), color = DashboardTokens.Panel) {
                        Row(Modifier.fillMaxWidth().clickable(enabled = !busy && (canOpen || viewing),
                            role = androidx.compose.ui.semantics.Role.Button) {
                            if (canOpen) openHouse() else onSelect()
                        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(row.name, color = Color.White, fontWeight = FontWeight.Bold)
                                Text(if (local?.isMonitoring() == false || entry?.active == false) "$source · $status" else source,
                                    color = DashboardTokens.Muted, fontSize = 13.sp)
                            }
                            Text(if (viewing && !switchServer) "Viewing" else if (canOpen) "›" else "Unavailable",
                                color = if (canOpen || viewing) DashboardTokens.Amber else DashboardTokens.Muted)
                        }
                    }
                } else Surface(shape = RoundedCornerShape(12.dp), color = DashboardTokens.Panel,
                    border = BorderStroke(1.dp, if (viewing) DashboardTokens.AmberDark else DashboardTokens.PanelEdge)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(row.name, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (viewing) Text("Viewing", color = DashboardTokens.Amber, fontSize = 13.sp)
                        }
                        Text(listOfNotNull(source, status).joinToString(" · "), color = DashboardTokens.Muted, fontSize = 13.sp)
                        if (local != null && !row.onStandalonePhone && !switchServer) {
                            localSensorCounts[local.id]?.let { count ->
                                Text("${count.connected} of ${count.total} sensors connected", color = DashboardTokens.Muted, fontSize = 13.sp)
                            }
                        }
                        if (accessDetail != null) {
                            Text(accessDetail, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp,
                                modifier = Modifier.padding(top = 6.dp))
                            if (local?.awaitingPlanCheck == true && currentPlan?.houses?.any { it.active && it.serverGreenhouseId == null && it.hostingGreenhouseId == null } == true)
                                Text("If this is an existing greenhouse, select it from this list.", color = DashboardTokens.Muted, fontSize = 13.sp)
                            if (api != null && currentPlan != null && editable && !row.onStandalonePhone) {
                                val action = when {
                                    entry?.active == false -> "Resume monitoring"
                                    hasRoom -> "Start monitoring"
                                    canExpand -> "Review monthly plan"
                                    else -> "Check availability"
                                }
                                TextButton(enabled = !busy, onClick = {
                                    when {
                                        hasRoom -> runAction { activate(row.id, row.name, false) }
                                        canExpand -> checkout(PlanPurchase(currentPlan.extraSlots + 1, row.id, row.name))
                                        else -> runAction { refresh() }
                                    }
                                }) { Text(action, color = DashboardTokens.Amber) }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (canOpen) TextButton(enabled = !busy, onClick = openHouse) { Text(if (viewing && switchServer) "Open server" else if (canBind) "Use on this phone" else "Open", color = DashboardTokens.Amber) }
                            if (canRename) TextButton(enabled = !busy, modifier = Modifier.semantics { contentDescription = "Rename ${row.name}" },
                                onClick = { message = null; renaming = row }) { Text("Rename", color = DashboardTokens.Amber) }
                            Spacer(Modifier.weight(1f))
                            if (canChangePlan || canDelete) Box {
                                IconButton(onClick = { options = true }, enabled = !busy,
                                    modifier = Modifier.semantics { contentDescription = "Options for ${row.name}" }) {
                                    Text("⋮", fontSize = 23.sp, color = DashboardTokens.Muted)
                                }
                                DropdownMenu(expanded = options, onDismissRequest = { options = false },
                                    modifier = Modifier.background(DashboardTokens.PanelRaised)) {
                                    if (canChangePlan) {
                                        val label = when {
                                            !entry.active -> "Resume monitoring"
                                            entry.pauseAtEpochMs > 0 -> "Keep monitoring"
                                            entry.pauseRequested -> "Undo pause"
                                            else -> "Pause monitoring"
                                        }
                                        DropdownMenuItem(text = { Text(label, color = Color.White) }, onClick = {
                                            options = false
                                            when {
                                                entry.pauseAtEpochMs > 0 && entry.active -> checkout(PlanPurchase(checkNotNull(plan).extraSlots, manageExisting = true))
                                                !entry.active || entry.pauseRequested -> runAction { activate(row.id, row.name, false) }
                                                else -> pause = row
                                            }
                                        })
                                    }
                                    if (canDelete) DropdownMenuItem(text = { Text("Delete greenhouse", color = DashboardTokens.Danger) },
                                        onClick = { options = false; remove = row })
                                }
                            }
                        }
                    }
                }
            } }
            message?.let { Text(it, color = DashboardTokens.Muted, fontSize = 14.sp) }
            if (api != null && currentPlan == null && message != null) {
                TextButton(enabled = !busy, onClick = { runAction { refresh() } }) { Text("Retry") }
            }
            if (picking) {
                if ((editable || addingFromViewer) && currentPlan != null) TextButton(enabled = !busy,
                    onClick = { newName = suggestion }) { Text("Add greenhouse") }
                return@Column
            }
            if (addingFromViewer && phoneHouses.isEmpty()) {
                TextButton(enabled = !busy, onClick = {
                    secure.withCurrentEnrollment(checkNotNull(owner)) { secure.saveCloudEnrollment(owner.copy(localSensors = true)) }
                    onSelect()
                }) { Text("Open greenhouses on this phone", color = DashboardTokens.Amber) }
            }
            if (api != null && currentPlan != null && canBuy && currentPlan.checkoutAvailable) {
                var billingOpen by remember { mutableStateOf(false) }
                GeneralSettingRow("Subscription", if (currentPlan.extraSlots == 0) "Free plan" else "${currentPlan.extraSlots} extra",
                    expanded = billingOpen) { billingOpen = !billingOpen }
                if (billingOpen) {
                    val requested = currentPlan.houses.count { it.active && it.pauseRequested }
                    if (requested > 0 && currentPlan.nextExtraSlots == null) TextButton(enabled=!busy, onClick={
                        checkout(PlanPurchase(currentPlan.houses.count { it.active && !it.free && !it.grandfathered && !it.pauseRequested }))
                    }) { Text("Finish plan change in Google Play") }
                    val used = currentPlan.houses.count { it.active && !it.free && !it.grandfathered }
                    if (currentPlan.extraSlots > used) TextButton(enabled=!busy, onClick={ checkout(PlanPurchase(used)) }) {
                        Text("Remove unused monthly capacity")
                    }
                    TextButton(enabled=!busy, onClick={ checkout(PlanPurchase(currentPlan.extraSlots.coerceAtLeast(1), manageExisting=currentPlan.extraSlots > 0)) }) {
                        Text("Manage or restore subscription")
                    }
                }
            }
            if (api != null && currentPlan != null && message != null)
                TextButton(enabled=!busy, onClick={ runAction { refresh() } }) { Text("Refresh plan") }
        }
    }
}
