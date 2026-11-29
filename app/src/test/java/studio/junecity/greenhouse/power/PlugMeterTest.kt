package studio.junecity.greenhouse.power

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class PlugMeterTest {
    private val book=JSONObject()
    private fun sample(time:String,wh:Int) {
        recordEnergy(book,JSONObject().put("time",Instant.parse(time).toEpochMilli()).put("wh",wh),ZoneOffset.UTC)
    }
    @Test fun measuresDayAndNightAndIgnoresDuplicateAndCounterReset() {
        sample("2026-11-27T12:00:00Z",20000)
        sample("2026-11-27T18:00:00Z",21000)
        sample("2026-11-27T18:00:00Z",21020)
        sample("2026-11-27T21:00:00Z",20)
        sample("2026-11-27T22:00:00Z",60)
        assertEquals(1040.0,book.getJSONObject("days").getJSONObject("2026-11-27").getDouble("wh"),0.001)
    }
    @Test fun midnightAndMissingDates() {
        sample("2026-11-27T23:50:00Z",1000)
        sample("2026-11-28T00:10:00Z",1200)
        sample("2026-11-30T12:00:00Z",4200)
        val rows=book.getJSONObject("days")
        assertEquals(100.0,rows.getJSONObject("2026-11-27").getDouble("wh"),0.001)
        assertEquals(100.0,rows.getJSONObject("2026-11-28").getDouble("wh"),0.001)
        assertEquals(3000.0,book.getDouble("unallocatedWh"),0.001)
        assertFalse(rows.has("2026-11-29"))
    }
    @Test fun acceptsLocalAddressesOnly(){
        for(s in listOf("192.168.1.10","10.0.2.2:19081","172.31.0.4")) assertEquals(s,localPlugAddress(s))
        for(s in listOf("amazon.com","8.8.8.8","127.0.0.1","192.168.1.2/admin","10.0.0.1:70000","010.8.8.8","172.32.0.1")) assertNull(localPlugAddress(s))
    }
}
