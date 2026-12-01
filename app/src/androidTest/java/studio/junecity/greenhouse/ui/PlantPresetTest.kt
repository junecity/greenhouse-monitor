package studio.junecity.greenhouse.ui

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.AppPreferencesStore
import studio.junecity.greenhouse.cloud.PlantWarnings

class PlantPresetTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun shot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("plantCapture") != "true") return
        compose.waitForIdle()
        Thread.sleep(350)
        val instr=InstrumentationRegistry.getInstrumentation()
        File(instr.targetContext.getExternalFilesDir(null),"plant-$name.png").outputStream().use {
            check(instr.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG,100,it))
        }
    }
    @Test fun customerSetupAndZoneOverride() {
        val ctx=compose.activity
        val prefs=mutableStateOf(AppPreferences(greenhouses=listOf(GreenhouseConfig(name="A-Frame"))))
        val sensor=GoveeSensor("bench","H5179","Bench sensor",57.0,58.0,true,System.currentTimeMillis(),zone="Zone 1")
        compose.activityRule.scenario.onActivity { a ->
            a.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            a.setContent {
                val state=GreenhouseUiState(screen=AppScreen.Settings,sensors=listOf(sensor),standalone=true,preferences=prefs.value)
                StageScreen(state,DeviceStatus(80,false,true),LocalDateTime.now(),{},{},{},{},{_,_,_->},{_,_->},{},{},{_,_,_->},{ fn->prefs.value=fn(prefs.value) })
            }
        }
        fun click(text:String) { compose.onNodeWithText(text).performClick() }
        click("General"); click("Greenhouses")
        shot("entry"); click("Plant presets · A-Frame"); shot("list")
        compose.onNodeWithText("Tropical foliage").performScrollTo().performClick()
        shot("edit"); compose.onNodeWithText("Apply preset").performScrollTo().performClick()
        assertEquals(Crop.Tropical,prefs.value.activeGreenhouse.plantProfiles.forZone("Zone 1")?.crop)
        shot("applied"); click("Greenhouse default ▾"); shot("scope"); click("Zone 1"); shot("zone-list")
        compose.onNodeWithText("Cool-season greens").performScrollTo().performClick()
        shot("zone-edit")
        compose.onNodeWithText("Apply preset").performScrollTo().performClick()
        shot("override")
        val store=AppPreferencesStore(ctx,"_plant_test")
        try {
            store.save(prefs.value)
            val saved=store.load().activeGreenhouse.plantProfiles
            assertEquals(Crop.Greens,saved.forZone("Zone 1")?.crop)
            assertEquals(Crop.Tropical,saved.forZone("Zone 2")?.crop)
        } finally { store.clear() }
        compose.onNodeWithText("Use greenhouse default").performScrollTo().performClick()
        assertEquals(Crop.Tropical,prefs.value.activeGreenhouse.plantProfiles.forZone("Zone 1")?.crop)
    }

    @Test fun zonesOpensInLandscapeAndValidatesCustomRange() {
        val prefs=mutableStateOf(AppPreferences(temperatureFahrenheit=false))
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation=ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            activity.setContent {
                StageScreen(GreenhouseUiState(screen=AppScreen.Zones,standalone=true,preferences=prefs.value),
                    DeviceStatus(80,false,true),LocalDateTime.now(),{},{},{},{},{_,_,_->},{_,_->},{},{},{_,_,_->},
                    { change->prefs.value=change(prefs.value) })
            }
        }
        compose.onNodeWithText("Plant presets").performClick()
        compose.onNodeWithText("Custom").performScrollTo().performClick()
        compose.onNodeWithText("Day low °C").performScrollTo().performTextReplacement("45")
        compose.onNodeWithText("Apply preset").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Day low °C").performScrollTo().performTextReplacement("18")
        compose.onNodeWithText("Apply preset").performScrollTo().performClick()
        val custom=requireNotNull(prefs.value.activeGreenhouse.plantProfiles.forZone("New zone"))
        assertEquals(Crop.Custom,custom.crop)
        assertEquals(64,custom.values.first())
    }

    @Test fun twoSensorsAndHumidityWarnIndependentlyAndClear() {
        val ctx=compose.activity
        val p=PlantProfiles(mapOf("" to PlantTarget(Crop.Tropical), "Zone 1" to PlantTarget(Crop.Greens)),ZoneId.systemDefault().id)
        val key="test-plant-ledger"
        val limits=NotificationPreferences()
        val start=System.currentTimeMillis()-1200_000
        fun row(id:String,at:Long,temp:Double,rh:Double)=GoveeSensor(id,"BLE",id,temp,rh,true,at,zone="Zone 2")
        fun feed(time:Long,rows:List<GoveeSensor>)=PlantWarnings.evaluate(ctx,key,"A-Frame",p,rows,limits,limits,true,time)
        try {
            for (at in listOf(start,start+600_000,start+1200_000)) feed(at,listOf(row("a",at,57.0,70.0),row("b",at,57.0,55.0)))
            val now=start+1200_000
            assertEquals(3,PlantWarnings.active(ctx,key,now).size)
            feed(now+1000,listOf(row("a",now+1000,70.0,55.0),row("b",now+1000,57.0,55.0)))
            assertEquals(1,PlantWarnings.active(ctx,key,now+1000).size)
            feed(now+2000,emptyList())
            assertTrue(PlantWarnings.active(ctx,key,now+2000).isEmpty())
        } finally { PlantWarnings.clear(ctx,key) }
    }
}
