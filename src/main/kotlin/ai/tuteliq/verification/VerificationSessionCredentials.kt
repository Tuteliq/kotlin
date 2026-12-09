package ai.tuteliq.verification

import ai.tuteliq.VerificationMode
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

/**
 * What the capture device needs to drive a verification session.
 *
 * A session is created server-side with an API key (`Tuteliq.createVerificationSession`);
 * its `url` carries the session ID and a session-scoped token. The device only ever uses
 * that token, never your API key. [toString] never shows the token.
 *
 * @property token Session-scoped bearer token. Treat it as a secret.
 * @property apiBaseUrl Origin serving the session endpoints. [DEFAULT_API_BASE_URL] unless the app overrides it.
 * @property companyName Company name to show in the UI, when the session URL carries one.
 * @property redirectUrl Where the hosted flow would send the user afterwards (`https` only). It comes
 * from the link, so it is not verified: anyone can craft a link with any `redirect`. Prefer the redirect
 * you configured for your account, and never open this URL without checking it against that.
 */
class VerificationSessionCredentials(
    val sessionId: String,
    val token: String,
    val mode: VerificationMode,
    val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    val companyName: String? = null,
    val redirectUrl: String? = null
) {
    override fun equals(other: Any?): Boolean =
        other is VerificationSessionCredentials && sessionId == other.sessionId && token == other.token &&
            mode == other.mode && apiBaseUrl == other.apiBaseUrl && companyName == other.companyName &&
            redirectUrl == other.redirectUrl

    override fun hashCode(): Int = listOf(sessionId, token, mode, apiBaseUrl, companyName, redirectUrl).hashCode()

    override fun toString(): String =
        "VerificationSessionCredentials(sessionId=$sessionId, mode=$mode, apiBaseUrl=$apiBaseUrl, token=<redacted>)"

    companion object {
        /** Where uploads go when the app sets no override. */
        const val DEFAULT_API_BASE_URL = "https://api.tuteliq.ai"

        /** The hosts Tuteliq issues session links on. */
        val SESSION_LINK_HOSTS: Set<String> = setOf("verify.tuteliq.ai")

        /**
         * Parses a session URL (`VerificationSession.url`), e.g.
         * `https://verify.tuteliq.ai/age/?session=...&token=...`.
         *
         * A link usually reaches the app from outside it (a deep link), so it never decides
         * where the device uploads. Uploads go to [DEFAULT_API_BASE_URL] unless the app passes
         * [apiBaseUrl] itself. The link must be `https`, carry no user name or password, and,
         * without an override, be on one of [SESSION_LINK_HOSTS].
         *
         * @param apiBaseUrl Your own API origin, e.g. a staging deployment. Must be `https`, or
         * `http` on `localhost`. With an override, links on other hosts are accepted.
         * @throws VerificationException.InvalidSessionUrl when the link is not accepted. The error never repeats the link.
         */
        fun fromSessionUrl(sessionUrl: String, apiBaseUrl: String? = null): VerificationSessionCredentials {
            val override = apiBaseUrl?.let { parse(it) ?: invalid("The API base URL must use https") }
            if (override != null && !isAllowedOrigin(override)) invalid("The API base URL must use https")

            val link = parse(sessionUrl) ?: invalid("Not a URL")
            val scheme = link.scheme?.lowercase()
            val host = link.host?.lowercase()
            if (scheme == null || host == null) invalid("Not an absolute URL")
            if (link.rawUserInfo != null) invalid("The link must not carry a user name or password")
            val localOverride = override != null && override.scheme == "http" && isLocal(override.host) && isLocal(host)
            if (scheme != "https" && !(scheme == "http" && localOverride)) invalid("The link must use https")
            if (override == null && host !in SESSION_LINK_HOSTS) invalid("The link is not a Tuteliq verification link")

            val query = queryParameters(link.rawQuery)
            val session = query["session"]
            val token = query["token"]
            if (session == null || token == null) invalid("Missing session or token parameter")
            if (!isSessionId(session)) invalid("The session ID is not valid")

            val firstSegment = link.path?.split('/')?.firstOrNull { it.isNotEmpty() }
            val mode = if (firstSegment == "identity") VerificationMode.IDENTITY else VerificationMode.AGE

            val redirect = query["redirect"]?.takeIf { value ->
                val uri = parse(value)
                uri != null && uri.scheme?.lowercase() == "https" && uri.host != null && uri.rawUserInfo == null
            }

            return VerificationSessionCredentials(
                sessionId = session,
                token = token,
                mode = mode,
                apiBaseUrl = apiBaseUrl?.trimEnd('/') ?: DEFAULT_API_BASE_URL,
                companyName = query["company"],
                redirectUrl = redirect
            )
        }

        private fun invalid(detail: String): Nothing = throw VerificationException.InvalidSessionUrl(detail)

        private fun parse(value: String): URI? = try {
            URI(value)
        } catch (e: URISyntaxException) {
            null
        }

        /** The first non-empty value of each parameter, percent-decoded (a `+` stays a `+`). */
        private fun queryParameters(rawQuery: String?): Map<String, String> {
            val result = mutableMapOf<String, String>()
            rawQuery?.split('&')?.forEach { pair ->
                val name = decode(pair.substringBefore('='))
                val value = decode(pair.substringAfter('=', ""))
                if (name != null && !value.isNullOrEmpty() && name !in result) result[name] = value
            }
            return result
        }

        private fun decode(value: String): String? = try {
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        } catch (e: IllegalArgumentException) {
            null
        }

        /** Letters, digits, `-` and `_`: one path segment as it is, with nothing to encode. */
        internal fun isSessionId(value: String): Boolean =
            value.isNotEmpty() && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

        private fun isLocal(host: String?): Boolean =
            host?.lowercase()?.removeSurrounding("[", "]") in setOf("localhost", "127.0.0.1", "::1")

        private fun isAllowedOrigin(uri: URI): Boolean {
            if (uri.rawUserInfo != null || uri.host == null) return false
            val scheme = uri.scheme?.lowercase()
            return scheme == "https" || (scheme == "http" && isLocal(uri.host))
        }
    }
}
