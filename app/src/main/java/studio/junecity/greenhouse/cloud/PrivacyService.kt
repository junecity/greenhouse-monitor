package studio.junecity.greenhouse.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal const val PLAY_SUBSCRIPTIONS = "https://play.google.com/store/account/subscriptions"

internal enum class PrivacyChoice(val path: String, val title: String) {
    Recordings("data", "Delete selected data"),
    Account("account", "Delete account")
}

internal data class RecordingChoice(val id: String, val house: String, val timestamp: Long)
internal data class DeletionReview(val choice: PrivacyChoice, val selected: List<String>, val receipt: String, val email: String)

internal class PrivacyService(config: CognitoConfiguration, private val identity: CloudTokenProvider,
    client: OkHttpClient = OkHttpClient()
) {
    private val base = config.apiBaseUrl.trimEnd('/')
    private val network = client.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(28, TimeUnit.SECONDS).build()

    fun publicPage(action: PrivacyChoice) = base + "/delete-" + action.path

    private suspend fun send(path: String, payload: JSONObject, proof: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val credential = proof ?: identity.accessToken()
            val request = Request.Builder().url("$base/$path")
                .header("Authorization", "Bearer $credential")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            network.newCall(request).execute().use { result ->
                val json = JSONObject(result.body?.string().orEmpty().ifBlank { "{}" })
                if (!result.isSuccessful) throw CloudApiException(result.code, json.optString("error", "unavailable"))
                json
            }
        }

    suspend fun list(): List<RecordingChoice> {
        val rows = send("privacy/list", JSONObject().put("action", "data")).getJSONArray("clips")
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            RecordingChoice(row.getString("id"), row.getString("house"), row.getLong("time") * 1000)
        }
    }

    suspend fun review(choice: PrivacyChoice, selected: List<String>): DeletionReview {
        require(if (choice == PrivacyChoice.Account) selected.isEmpty() else selected.size in 1..25)
        val preview = send("privacy/review", JSONObject().put("action", choice.path).put("selected", JSONArray(selected)))
        val ids = preview.getJSONArray("selected")
        check(preview.getString("action") == choice.path && List(ids.length()) { ids.getString(it) } == selected)
        return DeletionReview(choice, selected, preview.getString("receipt"), preview.getString("email"))
    }

    suspend fun submit(review: DeletionReview) =
        send("privacy/confirm", JSONObject().put("action", review.choice.path)
            .put("selected", JSONArray(review.selected)).put("receipt", review.receipt)
            .put("confirm", "DELETE")).getString("status")

    suspend fun status(receipt: String): String {
        require(receipt.matches(Regex("[A-Za-z0-9_-]{43}")))
        return send("privacy-status", JSONObject(), receipt).getString("statusText")
    }
}
