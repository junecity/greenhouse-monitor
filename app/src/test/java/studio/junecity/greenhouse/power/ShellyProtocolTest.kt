package studio.junecity.greenhouse.power

import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ShellyProtocolTest {
    private val device = "shellyplugusg4-aabbccddeeff"
    private val fixture = OkHttpClient.Builder()
    private fun reply(req:Request, json:JSONObject) = Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
        .code(200).message("OK").body(json.toString().toResponseBody()).build()

    @Test fun readsAuthenticatedStatusWithRealZeroWatts() {
        var challenged=false
        val client=fixture.addInterceptor { chain ->
            val req=chain.request()
            if (req.header("Authorization")==null) {
                challenged=true
                reply(req,JSONObject()).newBuilder().code(401)
                    .header("WWW-Authenticate","""Digest qop="auth", realm="$device", nonce="nonce123", algorithm=SHA-256""").build()
            } else {
                assertTrue(req.header("Authorization")!!.startsWith("Digest username="))
                val status=JSONObject("""{"switch:0":{"output":true,"apower":0,"aenergy":{"total":2820}},"illuminance:0":{"illumination":"dark"}}""")
                reply(req,JSONObject().put("src",device).put("result",status))
            }
        }.build()
        val frame=ShellyPlug("192.168.0.22",device,plugKey(device,"example"),client).status()
        assertTrue(challenged); assertTrue(frame.getBoolean("on"))
        assertEquals(0.0,frame.getDouble("watts"),0.0)
        assertEquals(2820.0,frame.getDouble("wh"),0.0)
        assertEquals("dark",frame.getString("light"))
    }

    @Test fun changedIpOwnerNeverReceivesSwitchOrScheduleCommand() {
        val methods=mutableListOf<String>()
        val client=fixture.addInterceptor { chain ->
            val req=chain.request()
            val buf=Buffer(); req.body!!.writeTo(buf); methods.add(JSONObject(buf.readUtf8()).getString("method"))
            reply(req,JSONObject().put("src","shellyplugusg4-112233445566").put("result",JSONObject()))
        }.build()
        val api=ShellyPlug("10.0.0.4",device,null,client)
        assertThrows(IllegalArgumentException::class.java){api.switch(false)}
        assertThrows(IllegalArgumentException::class.java){api.schedule("0 0 18 * * 1-5",false)}
        assertEquals(listOf("Shelly.GetDeviceInfo","Shelly.GetDeviceInfo"),methods)
    }
}
