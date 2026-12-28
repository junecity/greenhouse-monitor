package studio.junecity.greenhouse.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.*
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class GreenhouseManagerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun withOwner(block: (CloudEnrollment) -> Unit) {
        val secure = SecureSettingsStore(compose.activity)
        val previous = secure.cloudEnrollment()
        val owner = CloudEnrollment("device-" + UUID.randomUUID(), "", CloudDeviceRole.ViewerClient,
            localSensors = true, tenantId = "test-" + UUID.randomUUID())
        secure.acceptCloudEnrollment(owner)
        GreenhousePlanCache.resetLocalCollectorOwner(compose.activity,owner)
        try { block(owner) }
        finally {
            if (previous == null) secure.clearCloudEnrollment() else secure.saveCloudEnrollment(previous)
        }
    }

    private fun waitFor(label: String) {
        compose.waitUntil(12_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun connectedSensorsScrollBelowTheSetupActions() = withOwner {
        val observedAt = System.currentTimeMillis() - 22 * 60_000L
        val shelly = GoveeSensor(wifiSensorId("status-fixture"), WIFI_SENSOR_SKU, "Shelly H&T",
            72.0, 32.0, true, observedAt, batteryPercent = 100, batteryObservedAt = observedAt)
        val sensors = listOf(shelly) + (2..24).map { GoveeSensor("sensor-$it", "H5179", "Bench sensor $it") }
        val preferences = AppPreferences(greenhouses = listOf(GreenhouseConfig(name = "A-Frame")))
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.setContent {
                StageScreen(GreenhouseUiState(screen = AppScreen.Settings, standalone = true, sensors = sensors, preferences = preferences),
                    DeviceStatus(90, true, true), java.time.LocalDateTime.now(), {}, {}, {}, {},
                    { _, _, _ -> }, { _, _ -> }, {}, {}, { _, _, _ -> }, {}, Modifier.fillMaxSize(), openSensors = true)
            }
        }
        val setup = compose.onNodeWithText("Add Govee sensors").assertIsDisplayed()
        val heading = compose.onNodeWithText("Connected sensors").assertIsDisplayed()
        val setupBounds = setup.fetchSemanticsNode().boundsInRoot
        val headingBounds = heading.fetchSemanticsNode().boundsInRoot
        assertTrue(setupBounds.bottom <= headingBounds.top)
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("A-Frame · Unassigned · Last read 22m ago", useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        val preview = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            java.io.File(instrumentation.targetContext.cacheDir, "connected-sensors.png").outputStream().use {
                check(preview.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { preview.recycle() }
        val list = compose.onNodeWithTag("connected-sensors")
        list.performScrollToIndex(sensors.lastIndex)
        compose.onNodeWithText(sensors.last().name).assertIsDisplayed()
        assertEquals(setupBounds, setup.fetchSemanticsNode().boundsInRoot)
        assertEquals(headingBounds, heading.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun addingAfterADeclinedRequestReusesItsIdentityAndOpensTheNewLocalPlan() = withOwner { owner ->
        val context = compose.activity
        val cache = GreenhousePlanCache(context, owner)
        val original = AppPreferences()
        cache.rememberPreviousInstallation(original, false)
        val primary = cache.canonicalId(original.activeGreenhouse, null)
        val state = mutableStateOf(original)
        val slots = AtomicInteger(1)
        val requests = CopyOnWriteArrayList<String>()
        val created = AtomicInteger()
        val service = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val houses = JSONArray().put(JSONObject().put("id", primary).put("free", true)
                .put("name","Main Greenhouse").put("active",true))
            var code = 200
            if (req.url.encodedPath.endsWith("/activate")) {
                val house = JSONObject(Buffer().also { req.body!!.writeTo(it) }.readUtf8())
                requests.add(house.getString("houseId"))
                if (requests.size == 1) code = 503
                else houses.put(JSONObject().put("id",house.getString("houseId")).put("name",house.getString("name"))
                    .put("active",true).put("free",false))
            }
            val data = if (code == 503) JSONObject().put("error","unavailable")
            else JSONObject().put("houses",houses).put("extraSlots",slots.get()).put("maxExtraSlots",5)
                .put("revision",requests.size).put("checkoutAvailable",false)
                .put("paidThroughEpochMs",System.currentTimeMillis()+86_400_000)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body(data.toString().toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid",owner.deviceId), {"test"}, client=service)
        compose.activityRule.scenario.onActivity { it.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GreenhouseManager(state.value, emptyList(), true, { update -> state.value=update(state.value) },
                    {}, { created.incrementAndGet() }, owner, api)
            }
        } }
        compose.waitUntil(12000) { compose.onAllNodes(hasText("Add greenhouse") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Add greenhouse").performClick()
        compose.onNodeWithText("Add").performClick()
        waitFor("Could not update your plan. Check your connection and try again.")
        compose.runOnIdle { assertEquals(1, state.value.greenhouses.size) }
        compose.onNodeWithText("Add greenhouse").performClick()
        compose.onNodeWithText("Add").performClick()
        compose.waitUntil(12_000) { created.get() == 1 }
        assertEquals(2, requests.size)
        assertEquals(requests.first(), requests.last())
        compose.runOnIdle {
            assertEquals(requests.first(),state.value.activeGreenhouse.id)
            assertTrue(state.value.activeGreenhouse.isMonitoring())
            assertEquals(2,state.value.greenhouses.size)
        }
        compose.onNodeWithContentDescription("Options for Greenhouse 2").performScrollTo().performClick()
        compose.onNodeWithText("Pause monitoring").performClick()
        waitFor("Pause Greenhouse 2?")
        compose.onNodeWithText("Keep monitoring").performClick()
        compose.runOnIdle { assertTrue(state.value.activeGreenhouse.isMonitoring()) }
    }

    @Test fun fullPlanSavesANamedFloorPlanAndStartsItWhenCapacityReturns() = withOwner { owner ->
        val context = compose.activity
        val cache = GreenhousePlanCache(context, owner)
        val original = AppPreferences()
        val primary = cache.canonicalId(original.activeGreenhouse, null)
        val prefs = mutableStateOf(original)
        val gift = java.util.concurrent.atomic.AtomicBoolean(false)
        val activated = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val houses = JSONArray().put(JSONObject().put("id", primary).put("name", "Main Greenhouse")
                .put("free", true).put("active", true))
            if (req.method == "POST") {
                check(gift.get())
                val body = JSONObject(Buffer().also { req.body!!.writeTo(it) }.readUtf8())
                activated += body.getString("houseId")
                houses.put(JSONObject().put("id", activated.single()).put("name", body.getString("name"))
                    .put("active", true).put("free", false).put("complimentary", true).put("grandfathered", true))
            }
            val data = JSONObject().put("houses", houses).put("extraSlots", 0).put("complimentarySlot", gift.get()).put("maxExtraSlots", 5)
                .put("checkoutAvailable", false).put("revision", 1 + (if (gift.get()) 1 else 0) + activated.size)
                .put("paidThroughEpochMs", System.currentTimeMillis() + 86_400_000)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(data.toString().toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", owner.deviceId), {"test"}, client=client)
        compose.activityRule.scenario.onActivity { it.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GreenhouseManager(prefs.value, emptyList(), true, { f -> prefs.value = f(prefs.value) },
                    {}, {}, owner, api)
            }
        } }
        compose.waitUntil(12000) { compose.onAllNodes(hasText("Add greenhouse") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Add greenhouse").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Seedlings")
        compose.onNodeWithText("Save floor plan").performClick()
        waitFor("Standalone · This phone · Additional monitoring slot needed")
        val saved = prefs.value.activeGreenhouse
        assertEquals("Seedlings", saved.name)
        assertFalse(saved.isMonitoring())
        assertTrue(activated.isEmpty())
        val store = AppPreferencesStore(context, "_setup_test")
        try {
            store.save(prefs.value)
            val restored = store.load().activeGreenhouse
            assertEquals(saved.id, restored.id)
            assertTrue(restored.setupOnly)
            assertFalse(restored.isMonitoring())
        } finally { store.clear() }
        gift.set(true)
        compose.onNodeWithText("Check availability").performClick()
        waitFor("Your account has a complimentary slot. Start monitoring to use it for this greenhouse at no charge.")
        waitFor("Start monitoring")
        compose.onNodeWithText("Start monitoring").performClick()
        compose.waitUntil(12000) { prefs.value.activeGreenhouse.isMonitoring() }
        waitFor("Standalone · This phone · Complimentary · Monitoring on")
        assertEquals(listOf(saved.id), activated.toList())
        assertEquals(2, prefs.value.greenhouses.size)
    }

    @Test fun pairedCustomerAddsANamedStandaloneGreenhouseFromGreenhousesSettings() = withOwner { account ->
        val context = compose.activity
        val secure = SecureSettingsStore(context)
        val paired = account.copy(greenhouseId = "server-house", localSensors = false)
        secure.saveCloudEnrollment(paired)
        val local = AppPreferencesStore(context, "_standalone")
        val saved = local.load()
        val localHouse = GreenhouseConfig(id = "annex", name = "Annex", billingHouseId = "annex")
        try {
            local.restore(AppPreferences(greenhouses = listOf(localHouse), activeGreenhouseId = localHouse.id))
            val pairedPrefs = mutableStateOf(AppPreferences())
            val calls = CopyOnWriteArrayList<String>()
            val newHouse = java.util.concurrent.atomic.AtomicReference<String?>()
            val serverName = java.util.concurrent.atomic.AtomicReference("Main Greenhouse")
            val revision = AtomicInteger(1)
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                if (request.method == "POST") {
                    val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                    when (request.url.encodedPath.substringAfterLast('/')) {
                        "rename" -> {
                            check(body.getString("houseId") == "server-house")
                            serverName.set(body.getString("name"))
                        }
                        "activate" -> {
                            calls += body.getString("name")
                            newHouse.set(body.getString("houseId"))
                        }
                        else -> error("Unexpected request")
                    }
                    revision.incrementAndGet()
                }
                val houses = JSONArray().put(JSONObject().put("id", "server-house").put("serverGreenhouseId", "server-house")
                    .put("name", serverName.get()).put("free", true).put("active", true))
                    .put(JSONObject().put("id", "annex").put("name", "Annex").put("free", false).put("active", true))
                newHouse.get()?.let { id ->
                    houses.put(JSONObject().put("id", id).put("name", calls.last()).put("free", false).put("active", true))
                }
                val json = JSONObject().put("houses", houses).put("extraSlots", 2).put("maxExtraSlots", 5)
                    .put("revision", revision.get()).put("paidThroughEpochMs", System.currentTimeMillis() + 86400000)
                Response.Builder().request(request).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                    .body(json.toString().toResponseBody()).build()
            }.build()
            val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", paired.deviceId), {"test"}, client = client)
            compose.activityRule.scenario.onActivity { activity ->
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                activity.setContent {
                    CompositionLocalProvider(LocalGreenhousePlanGateway provides api) {
                        StageScreen(GreenhouseUiState(screen = AppScreen.Settings, preferences = pairedPrefs.value),
                            DeviceStatus(60, false, true), java.time.LocalDateTime.now(), {}, {}, {}, {},
                            { _, _, _ -> }, { _, _ -> }, {}, {}, { _, _, _ -> }, { f -> pairedPrefs.value = f(pairedPrefs.value) },
                            Modifier.fillMaxSize())
                    }
                }
            }
            waitFor("Dashboard refresh")
            compose.onNodeWithText("Add greenhouse").assertDoesNotExist()
            compose.onNodeWithText("Your greenhouses").assertDoesNotExist()
            compose.onNodeWithText("Save ZIP").assertDoesNotExist()
            val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureLayout") == "true") {
                compose.waitForIdle()
                android.os.SystemClock.sleep(550)
                val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
                try {
                    java.io.File(context.cacheDir, "qa-general-portrait.png").outputStream().use {
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                    }
                } finally { bitmap.recycle() }
            }
            compose.onNodeWithText("General").performClick()
            compose.onNodeWithText("Greenhouses").performClick()
            waitFor("Annex")
            compose.onNodeWithText("Standalone · This phone · Monitoring on").assertIsDisplayed()
            compose.onNodeWithContentDescription("Rename Main Greenhouse").performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("Main growing house")
            compose.onNodeWithText("Save name").performClick()
            waitFor("Main growing house")
            assertEquals(paired, secure.cloudEnrollment())
            instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            waitFor("Main growing house")
            compose.onNodeWithText("Outdoor weather").performScrollTo().performClick()
            compose.waitUntil(5000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasSetTextAction()).assertIsDisplayed()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("General").performClick()
            compose.onNodeWithText("Greenhouses").performClick()
            compose.waitUntil(12000) { compose.onAllNodes(hasText("Add greenhouse") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Add greenhouse").performClick()
            compose.onNodeWithText("Cancel").performClick()
            assertEquals(paired, secure.cloudEnrollment())
            assertTrue(calls.isEmpty())
            compose.onNodeWithText("Add greenhouse").performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("Herb house")
            compose.onNodeWithText("Add").performClick()
            compose.waitUntil(12000) { secure.cloudEnrollment().isStandaloneClient() }
            assertEquals(listOf("Herb house"), calls.toList())
            assertEquals(paired.copy(localSensors = true), secure.cloudEnrollment())
            assertEquals("Herb house", local.load().activeGreenhouse.name)
            assertTrue(local.load().activeGreenhouse.isMonitoring())
            assertTrue(local.load().greenhouses.any { it.id == "annex" })
            assertEquals("Main growing house", pairedPrefs.value.activeGreenhouse.name)
        } finally { local.restore(saved) }
    }

    @Test fun phonesScreenGroupsServerActionsAndDistinguishesViewingFromPairing() = withOwner { account ->
        val context = compose.activity
        val secure = SecureSettingsStore(context)
        val standalone = account.copy(greenhouseId = "west", localSensors = true)
        secure.saveCloudEnrollment(standalone)
        val writes = CopyOnWriteArrayList<String>()
        val server = JSONObject().put("id", "server-one").put("role", "GREENHOUSE_SERVER").put("greenhouseId", "west")
            .put("online", true).put("createdAtEpochMs", 1).put("appVersion", "2.48.2").put("appVersionCode", 106)
            .put("latestReleaseCode", 111).put("latestReleaseName", "2.49.5").put("updateMode", "SELF_UPDATE")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            if (req.method != "GET") writes += req.url.encodedPath
            val body = when (req.url.encodedPath) {
                "/v1/devices" -> JSONObject().put("devices", JSONArray().put(server).put(JSONObject()
                    .put("id", account.deviceId).put("role", "VIEWER_CLIENT").put("clientRole", "PRIMARY_CLIENT").put("createdAtEpochMs", 1)))
                "/v1/server-pairing/requests" -> JSONObject().put("requests", JSONArray())
                "/v1/greenhouse-plan" -> JSONObject().put("extraSlots", 0).put("maxExtraSlots", 5).put("houses", JSONArray()
                    .put(JSONObject().put("id", "west").put("name", "Main Greenhouse").put("free", true).put("active", true).put("serverGreenhouseId", "west")))
                else -> error("Unexpected request")
            }
            Response.Builder().request(req).code(200).message("OK").protocol(Protocol.HTTP_1_1).body(body.toString().toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", account.deviceId), {"test"}, client = client)
        val selected = mutableStateOf(standalone)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.setContent {
                androidx.compose.runtime.DisposableEffect(Unit) {
                    val stop = secure.watchEnrollment { secure.cloudEnrollment()?.let { selected.value = it } }
                    onDispose { stop() }
                }
                CompositionLocalProvider(LocalGreenhousePlanGateway provides api) {
                    StageScreen(GreenhouseUiState(screen = AppScreen.Settings, standalone = selected.value.isStandaloneClient()),
                        DeviceStatus(70, false, true), java.time.LocalDateTime.now(), {}, {}, {}, {},
                        { _, _, _ -> }, { _, _ -> }, {}, {}, { _, _, _ -> }, {}, Modifier.fillMaxSize(), openSensors = true)
                }
            }
        }
        val setupButtons = listOf("Add Shelly Bluetooth sensors", "Shelly power plug",
            "Add Bluetooth thermometer", "Add Govee sensors")
        val bounds = setupButtons.map { compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        bounds.forEach {
            assertEquals(bounds.first().left, it.left)
            assertEquals(bounds.first().right, it.right)
            assertEquals(bounds.first().height, it.height, 0f)
        }
        compose.onNodeWithText("Add Govee sensors").performClick()
        compose.onNodeWithText("Connect sensors").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("test-key")
        compose.onNodeWithText("Connect sensors").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Add Govee sensors").performClick()
        compose.onNodeWithText("Connect sensors").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureLayout") == "true") {
            compose.waitForIdle()
            android.os.SystemClock.sleep(500)
            val bmp = requireNotNull(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            try { java.io.File(context.cacheDir, "qa-sensor-buttons.png").outputStream().use {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            } } finally { bmp.recycle() }
        }
        compose.onNodeWithText("Phones").performClick()
        waitFor("Main Greenhouse")
        compose.onNodeWithText("Use this server").assertIsDisplayed()
        compose.onNodeWithText("Server phone · 2.48.2 · Viewing").assertDoesNotExist()
        compose.onNodeWithText("Revoke server").assertDoesNotExist()
        compose.onNodeWithContentDescription("Options for Main Greenhouse").performClick()
        compose.onNodeWithText("Replace server").assertIsDisplayed()
        compose.onNodeWithText("Disconnect").assertIsDisplayed()
        compose.onNodeWithText("Revoke server").assertIsDisplayed()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("Update available").performClick()
        compose.onNodeWithText("Update server").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Update available").performScrollTo().performClick()
        compose.onNodeWithText("Use this server").performClick()
        waitFor("Server phone · 2.48.2 · Viewing")
        compose.onNodeWithText("Use this server").assertDoesNotExist()
        compose.onNodeWithContentDescription("Options for This phone").performClick()
        compose.onNodeWithText("Use sensors on this phone").assertIsDisplayed()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("Pair server phone").assertIsDisplayed()
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureLayout") == "true") {
            compose.waitForIdle()
            val bmp = requireNotNull(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            try { java.io.File(context.cacheDir, "qa-phones.png").outputStream().use {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            } } finally { bmp.recycle() }
        }
        compose.onNodeWithContentDescription("Back to devices").performClick()
        waitFor("Sensors")
        assertTrue(writes.isEmpty())
    }

    @Test fun renameAndOpenGreenhousesFromPortraitSettings() = withOwner { owner ->
        val context = compose.activity
        val secure = SecureSettingsStore(context)
        val cache = GreenhousePlanCache(context, owner)
        cache.rememberPreviousInstallation(AppPreferences(), false)
        val prefs = mutableStateOf(cache.applyTo(AppPreferences()))
        val serverId = "server-west"
        val serverName = java.util.concurrent.atomic.AtomicReference("Main server greenhouse")
        val checkoutAvailable = java.util.concurrent.atomic.AtomicBoolean(false)
        val requests = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                check(request.url.encodedPath.endsWith("/rename"))
                val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                check(body.getString("houseId") == serverId)
                serverName.set(body.getString("name"))
                requests += serverName.get()
            }
            val house = JSONObject().put("id", serverId).put("serverGreenhouseId", serverId)
                .put("name", serverName.get()).put("free", true).put("active", true)
            val data = JSONObject().put("houses", JSONArray().put(house)).put("revision", 1 + requests.size)
                .put("extraSlots", 0).put("maxExtraSlots", 5).put("checkoutAvailable", checkoutAvailable.get())
            Response.Builder().request(request).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .body(data.toString().toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", owner.deviceId), {"test"}, client = client)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.setContent {
                CompositionLocalProvider(LocalGreenhousePlanGateway provides api) {
                    StageScreen(GreenhouseUiState(screen = AppScreen.Settings, preferences = prefs.value, standalone = true,
                        sensors = listOf(GoveeSensor("shelly:test", "test", "Shelly H&T", greenhouseId = "main"))),
                        DeviceStatus(60, false, true), java.time.LocalDateTime.now(), {}, {}, {}, {},
                        { _, _, _ -> }, { _, _ -> }, {}, {}, { _, _, _ -> }, { update -> prefs.value = update(prefs.value) },
                        Modifier.fillMaxSize())
                }
            }
        }
        waitFor("General")
        compose.onNodeWithText("General").performClick()
        compose.onNodeWithText("Devices").performClick()
        waitFor("Shelly H&T")
        compose.onNodeWithText("Monitoring off · See Settings → Greenhouses", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Offline", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Devices").performClick()
        compose.onNodeWithText("Greenhouses").performClick()
        waitFor("Main server greenhouse")
        compose.onNodeWithText("Dashboard refresh").assertDoesNotExist()
        compose.onNodeWithText("Viewing").assertIsDisplayed()
        compose.onNodeWithText("Standalone · This phone · Additional monitoring slot needed").assertIsDisplayed()
        compose.onNodeWithText("Main server greenhouse uses your one included monitoring slot.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Purchases are unavailable for this account.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Review monthly plan").assertDoesNotExist()
        compose.onNodeWithText("Server phone · Monitoring on").assertIsDisplayed()
        compose.onNodeWithContentDescription("Rename Main Greenhouse").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Cancel this")
        compose.onNodeWithText("Cancel").performClick()
        assertEquals("Main Greenhouse", prefs.value.activeGreenhouse.name)
        compose.onNodeWithContentDescription("Rename Main Greenhouse").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Seedling house")
        compose.onNodeWithText("Save name").performClick()
        waitFor("Seedling house")
        assertEquals("main", prefs.value.activeGreenhouseId)
        compose.onNodeWithContentDescription("Rename Main server greenhouse").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("West greenhouse")
        compose.onNodeWithText("Save name").performClick()
        waitFor("West greenhouse")
        assertEquals(listOf("West greenhouse"), requests.toList())
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureLayout") == "true") {
            compose.waitForIdle()
            android.os.SystemClock.sleep(550)
            val bitmap = requireNotNull(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            try {
                java.io.File(context.cacheDir, "qa-houses.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            } finally { bitmap.recycle() }
        }
        checkoutAvailable.set(true)
        compose.onNodeWithText("Check availability").performScrollTo().performClick()
        waitFor("Review monthly plan")
        compose.onNodeWithText("Review monthly plan").performScrollTo().performClick()
        waitFor("Greenhouse plan")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Open").performClick()
        val paired = owner.copy(greenhouseId = serverId, localSensors = false)
        compose.waitUntil(5000) { secure.cloudEnrollment() == paired }
        kotlinx.coroutines.runBlocking { GreenhousePlanCache.refresh(context, paired, api) }
        val pairedCache = GreenhousePlanCache(context, paired)
        val oldSnapshot = AppPreferences(greenhouses = listOf(GreenhouseConfig(name = "Old label"),
            GreenhouseConfig(id = "annex", name = "Annex")), activeGreenhouseId = "annex")
        assertEquals("West greenhouse", pairedCache.applyTo(oldSnapshot).activeGreenhouse.name)
        pairedCache.selectViewerHouse("annex")
        assertEquals("annex", pairedCache.applyTo(oldSnapshot.copy(activeGreenhouseId = "main")).activeGreenhouseId)
    }

    @Test fun aSecondStandalonePhoneExplicitlySelectsTheExistingGreenhouseBeforeCollecting() = withOwner { owner ->
        val cache = GreenhousePlanCache(compose.activity,owner)
        val original=AppPreferences()
        cache.rememberPreviousInstallation(original,false)
        assertTrue(cache.applyTo(original).activeGreenhouse.awaitingPlanCheck)
        assertFalse(cache.applyTo(original).activeGreenhouse.isMonitoring())
        val ui=mutableStateOf(cache.applyTo(original))
        val rows=JSONArray().put(JSONObject().put("id","existing").put("name","North house").put("active",true).put("free",true))
        val data=JSONObject().put("houses",rows).put("extraSlots",0).put("maxExtraSlots",5).put("revision",1)
        val client=OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            assertEquals("GET",request.method)
            Response.Builder().request(request).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .body(data.toString().toResponseBody()).build()
        }.build()
        val api=AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid",owner.deviceId),{"test"},client=client)
        compose.activityRule.scenario.onActivity { it.setGreenhouseContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GreenhouseManager(ui.value,emptyList(),true,{ update -> ui.value=update(ui.value) },{},{},owner,api)
            }
        } }
        waitFor("Use on this phone")
        compose.runOnIdle { assertFalse("Second phone must choose a house: ${ui.value.activeGreenhouse}",ui.value.activeGreenhouse.isMonitoring()) }
        compose.onNodeWithText("Use on this phone").performScrollTo().performClick()
        val confirm = compose.onNodeWithText("Use this greenhouse")
        assertTrue(amberFraction(confirm) > 0.001)
        confirm.performClick()
        compose.waitUntil(12_000) { ui.value.activeGreenhouse.billingHouseId=="existing" }
        compose.runOnIdle {
            assertTrue(ui.value.activeGreenhouse.isMonitoring())
            assertFalse(ui.value.activeGreenhouse.awaitingPlanCheck)
            assertEquals("North house",ui.value.activeGreenhouse.name)
        }
    }

    @Test fun serverInvitationUsesTheSelectedExistingFreeOrPaidHouse() = withOwner { owner ->
        val context = compose.activity
        val store = AppPreferencesStore(context,"_standalone")
        val saved = store.load()
        val first = GreenhouseConfig(billingHouseId="south", name="South")
        val second = GreenhouseConfig(id="north", billingHouseId="north",name="North")
        val registrations = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            val data=if (request.url.encodedPath.endsWith("/invitations")) {
                val payload=JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
                registrations += payload.getString("planHouseId")
                JSONObject().put("displayCode","fixture").put("invitationId","invite")
                    .put("greenhouseId",payload.getString("greenhouseId")).put("greenhouseName",payload.getString("greenhouseName"))
                    .put("expiresAt",System.currentTimeMillis()/1000+120)
            } else {
                assertEquals("/v1/greenhouse-plan",request.url.encodedPath)
                val houses = JSONArray()
                for (house in listOf(first,second)) houses.put(JSONObject().put("id",house.billingHouseId)
                    .put("name",house.name).put("free",house == first).put("active",true))
                JSONObject().put("houses",houses).put("maxExtraSlots",5).put("extraSlots",1)
                    .put("paidThroughEpochMs",System.currentTimeMillis()+86_400_000)
            }
            Response.Builder().request(request).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .body(data.toString().toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid",owner.deviceId),{"test"},client=client)
        try {
            kotlinx.coroutines.runBlocking {
                for (local in listOf(first,second)) {
                    store.save(AppPreferences(greenhouses=listOf(first,second),activeGreenhouseId=local.id))
                    val selected=checkNotNull(selectedStandalonePlanHouse(context,owner,api))
                    api.createServerInvitation("physical-"+local.id,selected.name,planHouseId=selected.id)
                }
            }
            assertEquals(listOf("south","north"),registrations.toList())
        } finally { store.restore(saved) }
    }

    @Test fun dashboardAddsStandaloneAndSwitchesBackToOriginalServerOffline() = withOwner { account ->
        val context = compose.activity
        val secure = SecureSettingsStore(context)
        val paired = account.copy(greenhouseId = "original-server", localSensors = false)
        secure.saveCloudEnrollment(paired)
        val store = AppPreferencesStore(context, "_standalone")
        val backup = store.load()
        val offline = java.util.concurrent.atomic.AtomicBoolean(false)
        val added = java.util.concurrent.atomic.AtomicReference<String?>()
        val writes = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (offline.get()) throw java.io.IOException("offline fixture")
            val req = chain.request()
            if (req.method == "POST") {
                check(req.url.encodedPath.endsWith("/activate"))
                added.set(JSONObject(Buffer().also { req.body!!.writeTo(it) }.readUtf8()).getString("houseId"))
                writes.incrementAndGet()
            }
            val houses = JSONArray().put(JSONObject().put("id", "primary").put("serverGreenhouseId", paired.greenhouseId)
                .put("name", "My Greenhouse").put("free", true).put("active", true))
            added.get()?.let { houses.put(JSONObject().put("id", it).put("name", "Herb house").put("free", false).put("active", true)) }
            val plan = JSONObject().put("houses", houses).put("revision", 1 + writes.get()).put("extraSlots", 1)
                .put("paidThroughEpochMs", System.currentTimeMillis() + 86400000).put("maxExtraSlots", 5)
            Response.Builder().request(req).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .body(plan.toString().toResponseBody()).build()
        }.build()
        val api = AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", paired.deviceId), {"test"}, client = client)
        val root = AppPreferences(greenhouses = listOf(GreenhouseConfig(name = "My Greenhouse")), cameraMode = CameraMode.ViewerClient)
        val current = mutableStateOf(paired)
        val pairedPrefs = mutableStateOf(root)
        val localPrefs = mutableStateOf(AppPreferences())
        val header = hasClickAction() and hasText(" ▾")
        try {
            store.clear()
            compose.activityRule.scenario.onActivity { activity ->
                activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                activity.setContent {
                    androidx.compose.runtime.DisposableEffect(Unit) {
                        val stop = secure.watchEnrollment {
                            val next = secure.cloudEnrollment() ?: return@watchEnrollment
                            if (next.isStandaloneClient()) localPrefs.value = store.loadForMonitoring(next)
                            current.value = next
                        }
                        onDispose { stop() }
                    }
                    val standalone = current.value.isStandaloneClient()
                    val prefs = if (standalone) localPrefs else pairedPrefs
                    CompositionLocalProvider(LocalGreenhousePlanGateway provides api) {
                        DashboardScreen(GreenhouseUiState(preferences = prefs.value, standalone = standalone),
                            DeviceStatus(78, false, true), java.time.LocalDateTime.now(), { error("Picker left dashboard") },
                            Modifier.fillMaxSize(), onUpdatePreferences = { update ->
                                prefs.value = update(prefs.value)
                                if (standalone) store.save(prefs.value)
                            })
                    }
                }
            }
            compose.onNode(header).performClick()
            compose.waitUntil(10000) { compose.onAllNodes(hasText("Add greenhouse") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Add greenhouse").performScrollTo().performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("Herb house")
            compose.onNodeWithText("Add").performClick()
            compose.waitUntil(10000) { current.value.isStandaloneClient() && localPrefs.value.activeGreenhouse.name == "Herb house" }
            compose.onNode(header and hasText("Herb house")).assertIsDisplayed()
            // Reproduce the screenshot by opening an unassigned local floor plan.
            compose.runOnIdle {
                val old = localPrefs.value
                val unbound = GreenhouseConfig(id = "unbound", name = "New floor plan", monitoringUntilEpochMs = 0, awaitingPlanCheck = true)
                localPrefs.value = old.copy(greenhouses = old.greenhouses + unbound, activeGreenhouseId = unbound.id)
                store.save(localPrefs.value)
            }
            offline.set(true)
            compose.onNodeWithText("Switch greenhouse").performClick()
            waitFor("Retry")
            compose.onNodeWithText("Access unverified", substring = true).assertExists()
            compose.onNodeWithText("Additional monitoring slot needed", substring = true).assertDoesNotExist()
            val serverRow = hasAnyAncestor(isDialog()) and hasText("My Greenhouse") and hasClickAction()
            compose.onNode(serverRow).performScrollTo()
            if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("captureLayout") == "true") {
                compose.waitForIdle()
                val bitmap = requireNotNull(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
                try { java.io.File(context.cacheDir, "qa-dashboard-switch.png").outputStream().use {
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                } } finally { bitmap.recycle() }
            }
            compose.onNode(serverRow).performClick()
            compose.waitUntil(5000) { current.value == paired }
            assertEquals("My Greenhouse", GreenhousePlanCache(context, paired).waitingViewerPreferences().activeGreenhouse.name)
            compose.onNode(header and hasText("My Greenhouse")).assertIsDisplayed()
            compose.onNode(header).performClick()
            compose.onNode(hasAnyAncestor(isDialog()) and hasText("Herb house") and hasClickAction()).performScrollTo().performClick()
            compose.waitUntil(5000) { current.value.isStandaloneClient() && localPrefs.value.activeGreenhouse.name == "Herb house" }
            compose.onNode(header and hasText("Herb house")).assertIsDisplayed()
            waitFor("Avg Temp")
            assertEquals(1, writes.get())
            assertEquals(added.get(), store.load().activeGreenhouse.billingHouseId)
        } finally { store.restore(backup) }
    }

    @Test fun dashboardShowsReadOnlyHistoryWhenPausedAndReopensAfterVerifiedRenewal() = withOwner { owner ->
        val cache = GreenhousePlanCache(compose.activity,owner)
        val prefs = AppPreferences(greenhouses=listOf(GreenhouseConfig(),GreenhouseConfig(id="annex",name="Annex",billingHouseId="annex")),activeGreenhouseId="annex")
        val ended = GreenhousePlanState(listOf(PlanHouse("annex","Annex",false,false)),0,null,
            0,"test",true,true,5,revision=1)
        cache.record(ended)
        val ui = mutableStateOf(GreenhouseUiState(preferences=cache.applyTo(prefs),standalone=true))
        val screen = mutableStateOf(AppScreen.Dashboard)
        compose.activityRule.scenario.onActivity { it.setContent {
            DashboardScreen(ui.value,DeviceStatus(90,false,true),java.time.LocalDateTime.now(),{ target -> screen.value=target })
        } }
        waitFor("Monitoring paused")
        compose.onNodeWithText("View history").performClick()
        compose.runOnIdle { assertEquals(AppScreen.History,screen.value) }
        cache.record(ended.copy(houses=listOf(ended.houses.single().copy(active=true)),extraSlots=1,
            paidThroughEpochMs=System.currentTimeMillis()+86_400_000,revision=2))
        compose.runOnIdle { ui.value=ui.value.copy(preferences=cache.applyTo(prefs)) }
        waitFor("Avg Temp")
        compose.onNodeWithText("Monitoring paused").assertDoesNotExist()
    }

    @Test fun pausedAndExpiredHousesKeepTheirLayoutAndIgnoreOlderOrOtherAccountsAccess() = withOwner { owner ->
        val context = compose.activity
        val cache = GreenhousePlanCache(context, owner)
        val original = AppPreferences(greenhouses=listOf(GreenhouseConfig(),
            GreenhouseConfig(id="annex",name="Annex",billingHouseId="annex",
                sensorPositions=mapOf("bench" to SensorPosition(2.0,3.0,heightFeet=4.0)))),
            sensorGreenhouseIds=mapOf("bench" to "annex"))
        cache.rememberPreviousInstallation(original,false)
        val cutoff = System.currentTimeMillis()+60_000
        val primary = cache.canonicalId(original.activeGreenhouse,null)
        val plan = GreenhousePlanState(listOf(PlanHouse(primary,"Main",true,true),
            PlanHouse("annex","Annex",true,false,pauseAtEpochMs=cutoff)),1,"greenhouse_extra_1",
            cutoff,"binding",true,true,5, nextExtraSlots=0, revision=2)
        cache.record(plan)
        val local = cache.applyTo(original)
        assertEquals(cutoff,local.greenhouses[1].scheduledPauseAtEpochMs)
        assertTrue(local.greenhouses[1].isMonitoring(cutoff-1))
        assertFalse(local.greenhouses[1].isMonitoring(cutoff))
        assertTrue(local.greenhouses[0].isMonitoring(cutoff+1))
        val duplicate=original.greenhouses[1].copy(id="different-floor")
        assertFalse(cache.applyTo(original.copy(greenhouses=original.greenhouses+duplicate)).greenhouses.last().isMonitoring())
        cache.record(plan.copy(revision=3, houses=listOf(plan.houses.first(),
            plan.houses.last().copy(active=false,pauseAtEpochMs=0))))
        cache.record(plan)
        val paused = cache.applyTo(original)
        assertFalse(paused.greenhouses[1].isMonitoring())
        assertEquals(original.greenhouses[1].sensorPositions,paused.greenhouses[1].sensorPositions)
        assertEquals(original.sensorGreenhouseIds,paused.sensorGreenhouseIds)
        val secure = SecureSettingsStore(context)
        val stranger = owner.copy(tenantId="other-"+UUID.randomUUID())
        secure.saveCloudEnrollment(stranger)
        cache.record(plan.copy(revision=4))
        assertFalse(cache.applyTo(original).greenhouses[1].isMonitoring())
        val strangerCache=GreenhousePlanCache(context,stranger)
        assertNotEquals(primary,strangerCache.canonicalId(original.activeGreenhouse,null))
        assertFalse(strangerCache.applyTo(original).greenhouses[1].isMonitoring())
    }
}
