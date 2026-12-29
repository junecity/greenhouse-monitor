package studio.junecity.greenhouse.cloud

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class AccountQuickStartTest {
    private fun bootstrap(status: Int) = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.encodedPath == "/v1/bootstrap" && request.method == "POST")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("test")
                .body("""{"accountId":"account-1","tenantId":"tenant-1"}""".toResponseBody()).build()
        }.build()
        AuthenticatedCloudGateway(CloudApiConfig("https://fixture.invalid", "new-phone"),
            CloudTokenProvider { "fixture" }, client = client).bootstrap()
    }

    @Test fun existingAccountSkipsSetupEvenOnNewPhoneOrRepeatedConfirmation() {
        val account = bootstrap(200)
        assertFalse(account.needsQuickStart(afterSignUp = false))
        assertFalse(account.needsQuickStart(afterSignUp = true))
    }

    @Test fun onlyFreshSignupShowsSetup() {
        val account = bootstrap(201)
        assertTrue(account.needsQuickStart(afterSignUp = true))
        assertFalse(account.needsQuickStart(afterSignUp = false))
    }
}
