package studio.junecity.greenhouse.cloud

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import studio.junecity.greenhouse.model.*
import studio.junecity.greenhouse.settings.*

class PlantSnapshotTest {
    @Test fun viewerUsesServerPresetAndHonorsItsOwnFloorOverrideAndPausedMonitoring() {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val owner=CloudEnrollment("viewer","cloud-floor",CloudDeviceRole.ViewerClient,tenantId="test-plant")
        val key=PlantWarnings.source(owner,owner.greenhouseId)
        val server=AccountDevice(RegisteredDevice("collector",owner.tenantId,CloudDeviceRole.GreenhouseServer,greenhouseId=owner.greenhouseId),1)
        val store=AppPreferencesStore(c,"_plant_snapshot_test")
        val warm=PlantProfiles(mapOf("" to PlantTarget(Crop.Tropical)))
        val local=AppPreferences(greenhouses=listOf(GreenhouseConfig(plantProfiles=warm)))
        val now=System.currentTimeMillis()
        val limits=NotificationPreferences()
        var evidence: JSONObject? = null
        fun feed(at:Long,paused:Boolean=false) {
            val sensor=GoveeSensor("sensor","BLE","Back bench",58.0,50.0,true,at)
            val snapshot=JSONObject().put("schema",2).put("preferences",store.exportJson().put("plantObservations",evidence))
                .put("sensors",CurrentSensorCodec.encode(listOf(sensor))).put("monitoringPaused",paused)
                .put("serverHealth",DeviceStatus(90,false,true,reportedAt=at,sourceDeviceId="collector").toHealthJson())
            PlantWarnings.fromSnapshot(c,owner,server.copy(lastDataUploadEpochMs=at),snapshot,limits,true,at)
        }
        try {
            store.save(local)
            for(i in 2 downTo 0) feed(now-i*600_000)
            assertEquals(1,PlantWarnings.active(c,key,now).size)
            PlantWarnings.saveViewerProfile(c,key,"different-floor",PlantProfiles())
            feed(now+100)
            assertEquals(1,PlantWarnings.active(c,key,now+100).size)
            PlantWarnings.saveViewerProfile(c,key,"main",PlantProfiles())
            feed(now+200)
            assertTrue(PlantWarnings.active(c,key,now+200).isEmpty())
            PlantWarnings.saveViewerProfile(c,key,"main",null)
            for(i in 0..2) feed(now+300+i*600_000)
            assertEquals(1,PlantWarnings.active(c,key,now+1200300).size)
            val collector = CloudEnrollment("collector",owner.greenhouseId,CloudDeviceRole.GreenhouseServer,tenantId=owner.tenantId)
            val localKey = PlantWarnings.source(collector,"local/main")
            try {
                for(i in 0..2) {
                    val at=now+400+i*600_000
                    PlantWarnings.evaluate(c,localKey,"Bench",warm,listOf(GoveeSensor("sensor","BLE","Back bench",58.0,50.0,true,at)),limits,limits,true,at)
                }
                evidence=PlantWarnings.collectorEvidence(c,collector,"main")
                PlantWarnings.clear(c,key)
                feed(now+1200500)
                assertEquals(1,PlantWarnings.active(c,key,now+1200500).size)
                PlantWarnings.clear(c,key)
                val replacement=warm.updated("",PlantTarget(Crop.Warm))
                PlantWarnings.saveViewerProfile(c,key,"main",replacement)
                feed(now+1200600)
                assertTrue(PlantWarnings.active(c,key,now+1200600).isEmpty())
            } finally {
                PlantWarnings.saveViewerProfile(c,key,"main",null)
                PlantWarnings.clear(c,localKey)
            }
            feed(now+1200700,true)
            assertTrue(PlantWarnings.active(c,key,now+1200400).isEmpty())
        } finally {
            PlantWarnings.saveViewerProfile(c,key,"different-floor",null)
            PlantWarnings.saveViewerProfile(c,key,"main",null)
            PlantWarnings.clear(c,key)
            store.clear()
        }
    }
}
