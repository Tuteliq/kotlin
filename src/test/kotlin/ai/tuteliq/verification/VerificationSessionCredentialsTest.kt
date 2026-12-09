package ai.tuteliq.verification

import ai.tuteliq.VerificationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * A session link usually reaches the app through a deep link, so its contents are not
 * trusted: it must never decide where the device uploads document images, chip data, the
 * selfie and the session token. Every value here is invented.
 */
class VerificationSessionCredentialsTest {

    private fun rejects(link: String, apiBaseUrl: String? = null) {
        assertFailsWith<VerificationException.InvalidSessionUrl>(link) {
            VerificationSessionCredentials.fromSessionUrl(link, apiBaseUrl)
        }
    }

    @Test
    fun `parses a hosted session link`() {
        val credentials = VerificationSessionCredentials.fromSessionUrl(
            "https://verify.tuteliq.ai/identity/?session=abc123&token=tok456&company=Acme%20Inc&redirect=https%3A%2F%2Facme.example%2Fdone"
        )
        assertEquals("abc123", credentials.sessionId)
        assertEquals("tok456", credentials.token)
        assertEquals(VerificationMode.IDENTITY, credentials.mode)
        assertEquals("https://api.tuteliq.ai", credentials.apiBaseUrl, "uploads go to the API, whatever host the link was on")
        assertEquals("Acme Inc", credentials.companyName)
        assertEquals("https://acme.example/done", credentials.redirectUrl)
    }

    @Test
    fun `an age link is age mode and a plus in the token stays a plus`() {
        val credentials = VerificationSessionCredentials.fromSessionUrl("https://VERIFY.tuteliq.ai/age/?session=s1&token=a+b")
        assertEquals(VerificationMode.AGE, credentials.mode)
        assertEquals("a+b", credentials.token)
    }

    @Test
    fun `rejects a link without a session or token`() {
        rejects("https://verify.tuteliq.ai/age/?session=abc")
        rejects("https://verify.tuteliq.ai/age/?token=abc")
        rejects("https://verify.tuteliq.ai/age/?session=&token=t1")
        rejects("not a url")
        rejects("/age/?session=s1&token=t1")
    }

    @Test
    fun `rejects cleartext links, custom schemes and credentials`() {
        rejects("http://verify.tuteliq.ai/age/?session=s1&token=t1")
        rejects("myapp://verify.tuteliq.ai/age/?session=s1&token=t1")
        rejects("https://user:pass@verify.tuteliq.ai/age/?session=s1&token=t1")
        rejects("https://user@verify.tuteliq.ai/age/?session=s1&token=t1")
    }

    @Test
    fun `rejects foreign hosts`() {
        rejects("https://evil.example/age/?session=s1&token=t1")
        rejects("https://verify.tuteliq.ai.evil.example/age/?session=s1&token=t1")
    }

    @Test
    fun `rejects session IDs that are not one segment`() {
        rejects("https://verify.tuteliq.ai/age/?session=a%2F..%2F..%2Fx&token=t1")
        rejects("https://verify.tuteliq.ai/age/?session=a%20b&token=t1")
        rejects("https://verify.tuteliq.ai/age/?session=..&token=t1")
    }

    @Test
    fun `an explicit override accepts its own links`() {
        val api = "https://api.staging.example"
        val credentials = VerificationSessionCredentials.fromSessionUrl("https://verify.staging.example/age/?session=s1&token=t1", api)
        assertEquals(api, credentials.apiBaseUrl)
        // The override is the app's own configuration; the link still has to be https without credentials.
        rejects("http://verify.staging.example/age/?session=s1&token=t1", api)
        rejects("https://u:p@verify.staging.example/age/?session=s1&token=t1", api)
    }

    @Test
    fun `an override must be https except on this machine`() {
        rejects("https://verify.tuteliq.ai/age/?session=s1&token=t1", "http://api.staging.example")
        rejects("https://verify.tuteliq.ai/age/?session=s1&token=t1", "https://u:p@api.staging.example")
        val local = VerificationSessionCredentials.fromSessionUrl("http://localhost:8080/age/?session=s1&token=t1", "http://localhost:8080")
        assertEquals("http://localhost:8080", local.apiBaseUrl)
    }

    @Test
    fun `a bad link error does not repeat the link`() {
        val link = "https://evil.example/age/?session=s1&token=secret-token-123"
        val error = assertFailsWith<VerificationException.InvalidSessionUrl> { VerificationSessionCredentials.fromSessionUrl(link) }
        assertFalse("$error ${error.message} ${error.detail}".contains("secret-token-123"))
    }

    @Test
    fun `ignores a redirect that is not https or carries a user name or password`() {
        for (redirect in listOf("http%3A%2F%2Fevil.example", "https%3A%2F%2Fu%3Ap%40evil.example%2Fdone", "https%3A%2F%2Fu%40evil.example%2Fdone", "javascript%3Aalert(1)")) {
            val credentials = VerificationSessionCredentials.fromSessionUrl("https://verify.tuteliq.ai/age/?session=s1&token=t1&redirect=$redirect")
            assertNull(credentials.redirectUrl, redirect)
        }
    }

    @Test
    fun `credentials never show the token`() {
        val credentials = VerificationSessionCredentials("s1", "secret-token-123", VerificationMode.AGE)
        assertFalse(credentials.toString().contains("secret-token-123"))
        assertEquals(credentials, VerificationSessionCredentials("s1", "secret-token-123", VerificationMode.AGE))
    }
}
