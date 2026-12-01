package studio.junecity.greenhouse.ui

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.data.*
import studio.junecity.greenhouse.model.*

class HeatingForecastTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun compareWaterStorageFromEnergy() {
        val context = instrumentation.targetContext
        val house = GreenhouseConfig(id = "water-ui-" + java.util.UUID.randomUUID())
        val store = HeatingStore(context, null, house.id)
        val zone = java.time.ZoneOffset.UTC
        val now = System.currentTimeMillis()
        // Place the fixture at a longitude with sunset in the past hour, independent of test time.
        val hour = now / HEATING_HOUR * HEATING_HOUR
        val date = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val solar = mapOf(date to SolarDay(hour - 10 * HEATING_HOUR, hour),
            date.plusDays(1) to SolarDay(hour + 12 * HEATING_HOUR, hour + 24 * HEATING_HOUR))
        val weather = WeatherReading("06382", "Test", 40.0, "Clear", now, zone = zone, solarDays = solar,
            hourlyOutdoorF = (-12..24).associate { hour + it * HEATING_HOUR to 40.0 })
        val history = (0..120).map { HistoryReading("s", "Bench", 80.0, 50.0, hour - it * HEATING_HOUR / 12) }
        val state = GreenhouseUiState(weather = weather, history = history,
            sensors = listOf(GoveeSensor("s", "H5179", "Bench", greenhouseId = house.id)),
            preferences = AppPreferences(greenhouses = listOf(house), activeGreenhouseId = house.id))
        val training = (0..4).map { ThermalPoint(date.minusDays(1), hour - 24 * HEATING_HOUR + it * HEATING_HOUR/4,
            60.0, 40.0, listOf("s")) }
        compose.activityRule.scenario.onActivity { a ->
            a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            a.setContent { NightHeatingContent(state, store, {}, training) }
        }
        compose.onNodeWithText("Water storage").performClick()
        compose.waitUntil(8000) { compose.onAllNodesWithText("Stored at sunset").fetchSemanticsNodes().isNotEmpty() }
        val image = instrumentation.uiAutomation.takeScreenshot()
        try {
            java.io.File(context.cacheDir, "qa-water-storage.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally { image.recycle() }
        val field = compose.onNodeWithText("Total water (US gallons)")
        field.performScrollTo().performTextReplacement("110")
        compose.onNodeWithText("Barrel location", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Bench").performClick()
        compose.onNodeWithText("Save setup").performScrollTo().performClick()
        assertEquals("s", HeatingStore(context, null, house.id).waterSensorId())
        assertEquals(110.0, HeatingStore(context, null, house.id).waterGallons(), 0.0)
        assertEquals(55.0, HeatingStore(context, null, house.id + "-other").waterGallons(), 0.0)
    }

    @Test fun liveFuelAndWeatherFeeds() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveEnergy") == "true")
        for (fuel in EnergyUnit.entries) {
            val prices = parsePrices(fuel, publicEnergyData(fuel.priceUrl()))
            for (area in listOf("CT", "US")) {
                val price = requireNotNull(prices[area]) { "Missing ${fuel.fuel} quote for $area" }
                check(price.dollars > 0 && price.period.isNotBlank())
            }
        }
        val weather = kotlinx.coroutines.runBlocking {
            StationWeather(instrumentation.targetContext).update(LiveWeatherProvider().current("06382"))
        }
        assertEquals("CT", weather.stateCode)
        check(weather.stationId != null && weather.stationHours.isNotEmpty())
        val now = System.currentTimeMillis()
        val nights = NightHeating.forecast(weather, 60.0, now)
        check(nights.size == 7 && nights.all { it.degreeHours != null })
        check(weather.stationHours.keys.any { it in (now - 24 * HEATING_HOUR)..now })
    }

    @Test fun forecastAndRevisedMonthSurviveReopenAndFuelChange() {
        assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val context = instrumentation.targetContext
        val date = java.time.LocalDate.now(java.time.ZoneOffset.UTC).withDayOfMonth(1).minusDays(1)
        val house = GreenhouseConfig(id = "energy-test-" + java.util.UUID.randomUUID())
        val owner = studio.junecity.greenhouse.settings.SecureSettingsStore(context).cloudEnrollment()
        val store = HeatingStore(context, owner, house.id)
        val h = HEATING_HOUR
        val start = date.toEpochDay() * 24 * h + 18 * h
        val sunrise = start + 12 * h
        val solar = mapOf(date to SolarDay(start-12*h, start), date.plusDays(1) to SolarDay(sunrise, sunrise+12*h))
        val hourly = (0..11).associate { start + it*h to 40.0 }
        val weather = WeatherReading("06382", "Fixture", 40.0, "Clear", start-h, zone=java.time.ZoneOffset.UTC,
            solarDays=solar, hourlyOutdoorF=hourly)
        val training = (0..4).map { ThermalPoint(date.minusDays(1), start - 24*h + it*h/4, 60.0, 40.0, listOf("S1")) }
        val expired = training.first().copy(time=start-91*24*h)
        store.update("06382", training + expired, start)
        store.update("06382", training, start)
        assertEquals(training, HeatingStore(context, owner, house.id).history("06382"))
        check(HeatingStore(context, owner, house.id+"-other").history("06382").isEmpty())
        val quote = FuelPrice(0.2, "CT", "2026-08")
        val original = EnergyArchive(context).use { db ->
            db.record(store.namespace, house, weather, training, EnergyUnit.Kwh, quote, start-h)
            db.nights(store.namespace, weather.zipCode).single()
        }
        check(original.first == original.estimate && !original.finished)
        val revised = weather.copy(updatedAtEpochMs=sunrise+h, stationHours=hourly.keys.associateWith { StationHour(50.0, it) })
        EnergyArchive(context).use { db ->
            repeat(2) { db.record(store.namespace, house, revised, training, EnergyUnit.Wood,
                FuelPrice(8.0, "US", "2024"), sunrise+h) }
            db.record(store.namespace, house, weather, training, EnergyUnit.Kwh, quote, start-h)
            val final = db.nights(store.namespace, weather.zipCode).single()
            assertEquals(original.first, final.first)
            assertEquals(original.estimate/2, final.estimate, 0.000001)
            assertEquals("Electric", final.fuel)
            assertEquals(12.0, final.stationHours, 0.0)
            check(final.finished && db.nights("other", weather.zipCode).isEmpty())
            check(db.nights(store.namespace, "90210").isEmpty())
        }
        val state = GreenhouseUiState(preferences = AppPreferences(greenhouses=listOf(house), activeGreenhouseId=house.id),
            weather=weather)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.setContent { EnergySettings(state) }
        }
        compose.waitUntil(8000) { compose.onAllNodesWithText("Earlier").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Earlier").performClick()
        compose.onNodeWithText("Estimated heating for 1 completed night", substring=true).assertExists()
        compose.onNodeWithText("View nightly costs").performScrollTo().performClick()
        compose.onNodeWithText("First forecast", substring=true).assertExists()
        compose.onNodeWithText("Historical estimate", substring=true).assertExists()
        compose.onNodeWithText("Training data").performScrollTo().assertExists()
        compose.onNodeWithText("How it works").performScrollTo().assertExists()
    }

    @Test fun firstRunSinglePhoneGuideValidatesAndReturnsInputs() {
        assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        var result: studio.junecity.greenhouse.cloud.QuickStartData? = null
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.setContent {
                studio.junecity.greenhouse.cloud.QuickStartScreen(
                    studio.junecity.greenhouse.settings.CloudEnrollment("fixture", "", studio.junecity.greenhouse.cloud.CloudDeviceRole.ViewerClient),
                    {}, save = { result = it })
            }
        }
        fun node(text: String) = compose.onNodeWithText(text)
        node("Use this phone only").performClick()
        node("Continue").assertIsNotEnabled()
        node("Greenhouse ZIP code").performTextInput("06382")
        node("Length (ft)").performTextInput("16")
        node("Width (ft)").performTextInput("8")
        node("Continue").performScrollTo().performClick()
        compose.waitUntil(3500) { compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isEmpty() }
        node("Govee API key").assertDoesNotExist()
        node("Finish setup").assertIsDisplayed()
        node("Skip for now").assertIsDisplayed()
        val fuelBounds = listOf("Electric", "Natural gas", "Propane", "Wood")
            .map { node(it).getUnclippedBoundsInRoot() }
        val reference = fuelBounds.first()
        assertTrue(fuelBounds.all {
            kotlin.math.abs(((it.right - it.left) - (reference.right - reference.left)).value) < 1f &&
                kotlin.math.abs(((it.bottom - it.top) - (reference.bottom - reference.top)).value) < 1f
        })
        assertTrue(fuelBounds[1].left - fuelBounds[0].right >= 7.dp)
        assertTrue(fuelBounds[2].top - fuelBounds[0].bottom >= 7.dp)
        val actionGap = node("Skip for now").getUnclippedBoundsInRoot().top -
            node("Finish setup").getUnclippedBoundsInRoot().bottom
        assertTrue("Finish and Skip gap = $actionGap", actionGap >= 9.dp)
        node("Natural gas").performClick()
        captureQuickStart("qa-quick-start")
        node("Finish setup").performClick()
        compose.runOnIdle {
            assertEquals("06382", result!!.zip)
            assertEquals(EnergyUnit.Therm, result!!.unit)
            assertEquals(16.0, result!!.length, .0001)
            assertEquals("", result!!.key)
            assertTrue(result!!.shellySensors.isEmpty())
        }
    }

    @Test fun quickStartStagesShellyWithoutRequiringGovee() {
        assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val context = instrumentation.targetContext
        for (permission in studio.junecity.greenhouse.sensors.SensorBluetooth.permissions)
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)
        val id = "shelly:F0:00:00:00:00:03"
        var result: studio.junecity.greenhouse.cloud.QuickStartData? = null
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity.setContent {
                studio.junecity.greenhouse.cloud.QuickStartScreen(
                    studio.junecity.greenhouse.settings.CloudEnrollment("fixture", "", studio.junecity.greenhouse.cloud.CloudDeviceRole.ViewerClient),
                    {}, { result = it }, discoverShelly = {
                    kotlinx.coroutines.flow.flow {
                        emit(studio.junecity.greenhouse.sensors.ShellyAdvertisement(id,
                            studio.junecity.greenhouse.sensors.ShellyModel.HT,
                            studio.junecity.greenhouse.sensors.ShellyBeacon(65.0, 70.0, null, null, false),
                            System.currentTimeMillis()))
                        kotlinx.coroutines.awaitCancellation()
                    }
                })
            }
        }
        fun node(text: String) = compose.onNodeWithText(text)
        node("Use this phone only").performClick()
        node("Greenhouse ZIP code").performTextInput("06382")
        node("Length (ft)").performTextInput("16")
        node("Width (ft)").performTextInput("8")
        node("Continue").performScrollTo().performClick()
        node("Add sensors").performClick()
        node("Connect Govee").performClick()
        node("Govee API key").assertIsDisplayed()
        node("Save key").assertIsNotEnabled()
        node("Back").performClick()
        node("Scan for Shelly").performClick()
        node("Scanning…").assertIsDisplayed()
        compose.onNodeWithText("press the button on your Shelly sensor once", substring = true).assertIsDisplayed()
        captureQuickStart("qa-shelly-scanning")
        node("Add sensor").performClick()
        node("Added").assertIsDisplayed()
        compose.onAllNodesWithText("Done").onLast().performClick()
        node("Done").performClick()
        node("1 Shelly selected").assertIsDisplayed()
        node("Finish setup").performClick()
        compose.runOnIdle {
            assertEquals("", result!!.key)
            assertEquals(id, result!!.shellySensors.single().id)
        }
    }

    private fun captureQuickStart(name: String) {
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        try {
            java.io.File(instrumentation.targetContext.cacheDir, "$name.png").outputStream().use {
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally { image.recycle() }
    }

    @Test fun heatingForecastDisplaysAndRestoresPricedHouse() {
        assumeTrue("Use isolated emulator", android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val context = instrumentation.targetContext
        val g = GreenhouseConfig(id = "heat-fixture", name = "Test greenhouse")
        val store = HeatingStore(context, null, g.id)
        val original = store.settings()
        val zone = java.time.ZoneId.of("UTC")
        val today = java.time.LocalDate.now(zone)
        fun time(day: java.time.LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val sun = (-1L..8L).associate { i -> val d = today.plusDays(i); d to SolarDay(time(d,6),time(d,18)) }
        val h = 3_600_000L
        val outdoor = (0..239).associate { time(today.minusDays(1),0) + it*h to 40.0 }
        val weather = WeatherReading("06382", "Fixture", 40.0, "Clear", System.currentTimeMillis(),
            zone = zone, hourlyOutdoorF = outdoor, solarDays = sun)
        val previousNight = time(today.minusDays(1),18)
        val sensor = GoveeSensor("a", "H5179", "Test sensor", greenhouseId = g.id)
        val history = (0..4).map { HistoryReading("a", "Test sensor", 63.0, 60.0, previousNight + it*h/4) }
        val state = GreenhouseUiState(weather = weather, sensors = listOf(sensor), history = history, preferences = AppPreferences(greenhouses = listOf(g), activeGreenhouseId = g.id))
        val rate = HeatingSettings()
        try {
            store.save(rate)
            compose.activityRule.scenario.onActivity { a ->
                a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                val reopened = HeatingStore(a, null, g.id)
                a.setContent { NightHeatingContent(state, reopened, {}) }
            }
            fun label(text: String) = compose.onNodeWithText(text)
            compose.waitUntil(8000) { compose.onAllNodesWithText("First 8 hours · est.").fetchSemanticsNodes().isNotEmpty() }
            label("First 8 hours · est.").assertExists()
            label(if (java.time.LocalTime.now(zone).hour < 6) "Next night" else "Tomorrow").performClick()
            label("Change fuel").performClick()
            label("Propane").performClick()
            assertEquals(HeatingSettings(EnergyUnit.Propane), HeatingStore(context,null,g.id).settings())
            compose.onNodeWithText("Propane  ·", substring=true).assertExists()
            label("Change fuel").performClick()
            label("Wood").performClick()
            compose.onNodeWithText("million Btu",substring=true).assertExists()
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            try {
                java.io.File(context.cacheDir, "qa-heating-estimate.png").outputStream().use {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
                }
            } finally { screenshot.recycle() }
        } finally { store.save(original) }
    }

}
