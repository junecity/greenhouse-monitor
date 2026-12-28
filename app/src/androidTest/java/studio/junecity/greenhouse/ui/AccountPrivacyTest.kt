package studio.junecity.greenhouse.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.*
import studio.junecity.greenhouse.MainActivity
import studio.junecity.greenhouse.cloud.*

class AccountPrivacyTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun reviewCancelAndDeleteOnlyWest() {
        Assume.assumeTrue(android.os.Build.MODEL.contains("sdk", ignoreCase = true))
        val config = CognitoConfiguration("us-east-1", "us-east-1_test", "a".repeat(26), "https://fixture.invalid/dev/")
        val confirmed = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = JSONObject(okio.Buffer().also { request.body!!.writeTo(it) }.readUtf8())
            val reply = when (request.url.encodedPath) {
                "/dev/privacy/list" -> """{"clips":[{"id":"west","house":"West","time":10},{"id":"east","house":"East","time":20}]}"""
                "/dev/privacy/review" -> payload.put("receipt", "x".repeat(43)).put("email", "fixture@example.invalid").toString()
                "/dev/privacy/confirm" -> {
                    confirmed.add(payload.getJSONArray("selected").toString())
                    """{"status":"processing"}"""
                }
                else -> error("Unexpected request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody()).build()
        }.build()
        val api = PrivacyService(config, CloudTokenProvider { "fixture" }, client)
        var open by androidx.compose.runtime.mutableStateOf(true)
        compose.runOnUiThread { compose.activity.setContent {
            if (open)
            AccountPrivacyDialog(api, { true }, { _, _ -> false }, {}, { open = false })
        } }
        fun tap(text: String) {
            compose.waitUntil(5000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(text).performScrollTo().performClick()
        }
        tap("Delete account")
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Delete account permanently").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Delete account permanently").assertIsNotEnabled()
        tap("Cancel")
        Assert.assertTrue(confirmed.isEmpty())
        compose.runOnIdle { open = true }
        tap("Delete selected data")
        compose.waitUntil(5000) { compose.onAllNodes(isToggleable()).fetchSemanticsNodes().size == 2 }
        compose.onNodeWithText("Review selection").assertIsNotEnabled()
        compose.onAllNodes(isToggleable())[0].performScrollTo().performClick()
        tap("Review selection")
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Delete selected recordings").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Delete selected recordings").assertIsNotEnabled()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        tap("Delete selected recordings")
        compose.waitUntil(5000) { compose.onAllNodesWithText("Request received", substring = true).fetchSemanticsNodes().isNotEmpty() }
        Assert.assertEquals(listOf("[\"west\"]"), confirmed)
    }
}
