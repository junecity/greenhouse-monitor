package studio.junecity.greenhouse.cloud

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PrivacyServiceTest {
    @Test fun stagedReviewConfirmationAndPrivateStatus() = runBlocking {
        val config = CognitoConfiguration("us-east-1", "us-east-1_test", "a".repeat(26), "https://fixture.invalid/dev/")
        val receipt = "r".repeat(43)
        val steps = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath
            steps.add(path)
            assertNull(request.header("x-greenhouse-device-id"))
            assertEquals("Bearer " + if (path.endsWith("-status")) receipt else "test", request.header("Authorization"))
            val body = okio.Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            val payload = JSONObject(body)
            val reply = when (path) {
                "/dev/privacy/list" -> """{"clips":[{"id":"first","house":"West","time":10},{"id":"second","house":"East","time":20}]}"""
                "/dev/privacy/review" -> payload.put("receipt", receipt).put("email", "test@example.invalid").toString()
                "/dev/privacy/confirm" -> {
                    assertEquals("DELETE", payload.getString("confirm"))
                    assertEquals(receipt, payload.getString("receipt"))
                    assertEquals("[\"first\"]", payload.getJSONArray("selected").toString())
                    """{"status":"processing"}"""
                }
                "/dev/privacy-status" -> """{"statusText":"complete"}"""
                else -> error("unexpected path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody()).build()
        }.build()
        val service = PrivacyService(config, CloudTokenProvider { "test" }, client)
        assertEquals("https://fixture.invalid/dev/delete-account", service.publicPage(PrivacyChoice.Account))
        assertTrue(runCatching { service.review(PrivacyChoice.Recordings, emptyList()) }.isFailure)
        assertTrue(steps.isEmpty())
        val clips = service.list()
        assertEquals(2, clips.size)
        val review = service.review(PrivacyChoice.Recordings, listOf(clips.first().id))
        assertEquals("processing", service.submit(review))
        assertEquals("complete", service.status(receipt))
        assertTrue(service.review(PrivacyChoice.Account, emptyList()).selected.isEmpty())
        assertEquals(5, steps.size)
    }
}
