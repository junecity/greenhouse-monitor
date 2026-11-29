package studio.junecity.greenhouse.power

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer

class PlugBluetoothTest {
    private val plug = "shellyplugusg4-0123456789ab"
    private fun header(n: Int) = ByteBuffer.allocate(4).putInt(n).array()

    @Test fun readsChunksAndIgnoresUnrelatedFrames() {
        val request = JSONObject().put("id", 23).put("method", "Shelly.GetStatus")
        val change = """{"method":"NotifyStatus"}""".toByteArray()
        val result = """{"id":23,"src":"$plug","result":{"watts":73}}""".toByteArray()
        val reads = ArrayDeque(listOf(header(0), header(change.size), change, header(result.size),
            result.copyOfRange(0, 5), result.copyOfRange(5, result.size)))
        val writes = mutableListOf<ByteArray>()
        var waits = 0
        val response = exchangePlugFrame(request, { _, data -> writes.add(data) }, { reads.removeFirst() }, { waits++ })
        assertArrayEquals(header(writes[1].size), writes[0])
        assertEquals(request.toString(), writes[1].toString(Charsets.UTF_8))
        assertEquals(1, waits)
        assertEquals(73, response.getJSONObject("result").getInt("watts"))
    }

    @Test fun truncatedFrameIsAnError() {
        val reads = ArrayDeque(listOf(header(30), byteArrayOf()))
        assertThrows(IOException::class.java) {
            exchangePlugFrame(JSONObject().put("id", 23), { _, _ -> }, { reads.removeFirst() }, {})
        }
    }

    @Test fun retriesOnlyAfterAnAuthenticationChallenge() {
        var calls = 0
        val key = plugKey(plug,"example")
        val value = bluetoothPlugCall("Switch.GetStatus", JSONObject(), plug, key) { frame ->
            calls++
            val response = JSONObject().put("src",plug).put("id",frame.getInt("id"))
            if (calls == 1) response.put("error",JSONObject().put("code",401).put("message",
                JSONObject().put("nonce",1834).put("realm",plug).put("algorithm","SHA-256").toString()))
            else {
                val auth = frame.getJSONObject("auth")
                assertEquals(hash("$key:1834:00000001:${auth.getInt("cnonce")}:auth:"+hash("dummy_method:dummy_uri")), auth.getString("response"))
                response.put("result",JSONObject().put("output",false))
            }
        }
        assertFalse(value.getBoolean("output"))
        assertEquals(2,calls)
        assertThrows(IllegalArgumentException::class.java) {
            bluetoothPlugCall("Shelly.GetDeviceInfo", JSONObject(),plug,null) { JSONObject().put("src","different") }
        }
    }
}
