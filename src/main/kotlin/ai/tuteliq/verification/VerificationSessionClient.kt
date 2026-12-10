package ai.tuteliq.verification

import ai.tuteliq.DocumentCountry
import ai.tuteliq.DocumentType
import ai.tuteliq.escapeFilename
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.accept
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.fromHttpToGmtDate
import kotlin.io.encoding.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Talks to the session-scoped verification endpoints, exactly like the hosted web flow:
 * every decision (document checks, liveness, face match, age) is made server-side. This
 * client only uploads what the device captured, and never logs or keeps it.
 *
 * It authenticates with the session's device credentials only, never an API key. No
 * request is retried: each upload changes the session's state, so the capture UI decides
 * whether to try again.
 *
 * Example:
 * ```kotlin
 * val credentials = VerificationSessionCredentials.fromSessionUrl(sessionUrl)
 * val session = VerificationSessionClient(credentials)
 * val mode = session.fetchMode()
 * session.reportProgress(VerificationProgressStep.CONNECTED)
 * ```
 *
 * @property credentials The session's device credentials. [toString] never shows the token.
 * @property documentCountry The country the document is from, sent with every document upload
 * and the submit. Null leaves the one the session was created with, if any.
 */
class VerificationSessionClient internal constructor(
    val credentials: VerificationSessionCredentials,
    private val timeoutMillis: Long,
    val documentCountry: DocumentCountry?,
    engine: HttpClientEngine?
) : VerificationSessionApi, Closeable {

    /**
     * @param credentials The session's device credentials, from [VerificationSessionCredentials.fromSessionUrl].
     * @param timeoutMillis Request timeout in milliseconds.
     * @param documentCountry The country the document is from, when the app knows it.
     */
    constructor(
        credentials: VerificationSessionCredentials,
        timeoutMillis: Long = 60_000L,
        documentCountry: DocumentCountry? = null
    ) : this(credentials, timeoutMillis, documentCountry, null)

    // No cookies, cache or other state: a biometric flow keeps nothing between requests.
    private val clientConfig: io.ktor.client.HttpClientConfig<*>.() -> Unit = {
        install(HttpTimeout) {
            requestTimeoutMillis = timeoutMillis
            connectTimeoutMillis = timeoutMillis
        }
    }

    private val client = if (engine != null) HttpClient(engine, clientConfig) else HttpClient(CIO, clientConfig)

    /** The session ID as one path segment, percent-encoded once. */
    private val sessionPath: String get() = "/api/v1/verify/session/${encodePathSegment(credentials.sessionId)}"

    /** Close the HTTP client. */
    override fun close() {
        client.close()
    }

    override fun toString(): String = "VerificationSessionClient($credentials)"

    // =========================================================================
    // Endpoints
    // =========================================================================

    /** `GET /verify/session/{id}/mode`: the verification mode and UI language for this end user. */
    override suspend fun fetchMode(): SessionModeInfo =
        send(SessionModeInfo.serializer(), HttpMethod.Get, "$sessionPath/mode")

    /** `POST /verify/session/{id}/progress`. Best effort: failures are ignored, as on the web. */
    override suspend fun reportProgress(step: VerificationProgressStep) {
        try {
            execute(HttpMethod.Post, "$sessionPath/progress", jsonBody { put("step", step.value) })
        } catch (e: VerificationException) {
            // Ignored: progress is informational.
        }
    }

    /** `GET /verify/age/challenge`: a server-signed liveness challenge, valid about five minutes, single use. */
    override suspend fun fetchLivenessChallenge(): LivenessChallenge =
        send(LivenessChallenge.serializer(), HttpMethod.Get, LIVENESS_CHALLENGE_PATH)

    /**
     * Fetches a liveness challenge and returns a builder for its token, on the server's
     * clock: the offset is read from the response's `Date` header, so a device clock a few
     * seconds out does not fail the user. Start the first prompt after this returns.
     */
    override suspend fun startLiveness(): LivenessTokenBuilder {
        val sent = System.currentTimeMillis()
        val answer = execute(HttpMethod.Get, LIVENESS_CHALLENGE_PATH)
        val received = System.currentTimeMillis()
        val challenge = decode(LivenessChallenge.serializer(), answer)
        val server = answer.headers[HttpHeaders.Date]?.let(::httpDateMillis)
        // The header has whole seconds; compare with the middle of the round trip.
        val offset = server?.let { it - (sent + (received - sent) / 2) } ?: 0L
        // Within a second is clock rounding, not drift.
        return LivenessTokenBuilder(challenge, received, if (abs(offset) < 1_000) 0L else offset)
    }

    /**
     * `POST /verify/session/{id}/validate-document`: quality check, then server-side OCR and
     * face template. When `retained` is true, submit needn't carry this image.
     */
    override suspend fun validateDocument(
        jpeg: ByteArray,
        side: DocumentSide,
        documentType: DocumentType,
        captureSource: DocumentCaptureSource,
        context: CaptureContext?
    ): DocumentValidationResult {
        val form = MultipartForm()
        // Fields first: the server reads `side` before the file.
        form.addField("side", side.value)
        form.addField("document_type", documentType.value)
        form.addDocumentCountry(documentCountry)
        form.addField("document_capture_source", captureSource.value)
        form.addContext(context)
        form.addFile("document", "document.jpg", JPEG, jpeg)
        return send(DocumentValidationResult.serializer(), HttpMethod.Post, "$sessionPath/validate-document", form.content())
    }

    /**
     * `GET /verify/session/{id}/chip-challenge`: a fresh challenge for the chip to sign.
     * Each call replaces the previous challenge.
     */
    override suspend fun fetchChipChallenge(): ChipChallenge {
        val wire = send(ChipChallengeWire.serializer(), HttpMethod.Get, "$sessionPath/chip-challenge")
        val bytes = hexBytes(wire.challenge) ?: throw VerificationException.InvalidResponse("Not a hex challenge")
        return ChipChallenge(bytes, wire.expiresAt)
    }

    /**
     * `POST /verify/session/{id}/chip-authentication`: starts Chip Authentication with the
     * chip's DG14, for chips that prove they are the original that way rather than with
     * Active Authentication. Relay the returned commands to the chip after reading every
     * file, and upload its response to the protected command with [validateChip].
     */
    override suspend fun startChipAuthentication(dg14: ByteArray): ChipAuthenticationCommands {
        val wire = send(
            ChipAuthenticationWire.serializer(), HttpMethod.Post, "$sessionPath/chip-authentication",
            jsonBody { put("dg14", Base64.Default.encode(dg14)) }
        )
        fun apdu(hex: String) = hexBytes(hex) ?: throw VerificationException.InvalidResponse("Not a hex APDU")
        return ChipAuthenticationCommands(wire.commands.map(::apdu), apdu(wire.protectedCommand), wire.expiresAt)
    }

    /**
     * `POST /verify/session/{id}/validate-chip`: uploads the raw, signed chip files for
     * server-side passive authentication and data extraction, and the chip's signature over
     * [fetchChipChallenge]'s challenge when it gave one.
     *
     * Returns null when the API doesn't offer chip validation (its route-not-found answer,
     * `NF_5002`), so callers can continue with the photographed document alone. Any other
     * 404, such as a missing session, a wrong base URL or a proxy, is thrown, so chip
     * evidence is never dropped silently.
     */
    override suspend fun validateChip(
        files: Map<ChipFile, ByteArray>,
        documentType: DocumentType,
        activeAuthenticationSignature: ByteArray?,
        chipAuthenticationResponse: ByteArray?,
        context: CaptureContext?
    ): ChipValidationResult? {
        val form = MultipartForm()
        form.addField("document_type", documentType.value)
        form.addContext(context)
        for (file in ChipFile.entries) {
            val data = files[file] ?: continue
            form.addFile(file.value, "${file.value}.bin", OCTET_STREAM, data)
        }
        if (activeAuthenticationSignature != null && activeAuthenticationSignature.isNotEmpty()) {
            form.addFile("aa_signature", "aa_signature.bin", OCTET_STREAM, activeAuthenticationSignature)
        }
        if (chipAuthenticationResponse != null && chipAuthenticationResponse.isNotEmpty()) {
            form.addFile("ca_response", "ca_response.bin", OCTET_STREAM, chipAuthenticationResponse)
        }
        return try {
            send(ChipValidationResult.serializer(), HttpMethod.Post, "$sessionPath/validate-chip", form.content())
        } catch (e: VerificationException.Server) {
            if (e.statusCode == 404 && e.code == ROUTE_NOT_FOUND) null else throw e
        }
    }

    /**
     * `POST /verify/session/{id}/validate-selfie`. With a liveness capture, the server runs
     * liveness, age and the face match now (`assessed: true`).
     */
    override suspend fun validateSelfie(
        jpeg: ByteArray,
        liveness: LivenessCapture?,
        context: CaptureContext?
    ): SelfieValidationResult {
        val form = MultipartForm()
        liveness?.let { form.addField("liveness_token", it.token) }
        form.addFrameKinds(liveness)
        form.addAdditionalFields(liveness)
        form.addContext(context)
        form.addFile("selfie", "selfie.jpg", JPEG, jpeg)
        liveness?.frames?.forEach { form.addFile("liveness_frame", "liveness_frame.jpg", JPEG, it) }
        return send(SelfieValidationResult.serializer(), HttpMethod.Post, "$sessionPath/validate-selfie", form.content())
    }

    /** `POST /verify/session/{id}/submit`. */
    override suspend fun submit(submission: SessionSubmission): SessionSubmitResult {
        val form = MultipartForm()
        submission.documentType?.let { form.addField("document_type", it.value) }
        form.addDocumentCountry(documentCountry)
        submission.liveness?.let { form.addField("liveness_token", it.token) }
        form.addFrameKinds(submission.liveness)
        form.addAdditionalFields(submission.liveness)
        submission.documentCaptureSource?.let { form.addField("document_capture_source", it.value) }
        form.addContext(submission.context)
        submission.documentFront?.let { front ->
            form.addFile("id_front", "id_front.jpg", JPEG, front)
            if (submission.documentType == DocumentType.PASSPORT) {
                form.addFile("passport", "passport.jpg", JPEG, front)
            }
        }
        submission.documentBack?.let { form.addFile("id_back", "id_back.jpg", JPEG, it) }
        submission.tiltFrames.take(2).forEachIndexed { index, frame ->
            form.addFile("tilt_frame_${index + 1}", "tilt_${index + 1}.jpg", JPEG, frame)
        }
        submission.selfie?.let { form.addFile("selfie", "selfie.jpg", JPEG, it) }
        submission.liveness?.frames?.forEach { form.addFile("liveness_frame", "liveness_frame.jpg", JPEG, it) }
        return send(SessionSubmitResult.serializer(), HttpMethod.Post, "$sessionPath/submit", form.content())
    }

    // =========================================================================
    // Transport
    // =========================================================================

    /** A response read in full: status, headers and body. */
    private class Answer(val status: Int, val headers: Headers, val body: String)

    private suspend fun <T> send(
        deserializer: DeserializationStrategy<T>,
        method: HttpMethod,
        path: String,
        body: OutgoingContent? = null
    ): T = decode(deserializer, execute(method, path, body))

    private fun <T> decode(deserializer: DeserializationStrategy<T>, answer: Answer): T {
        if (answer.status !in 200..299) {
            throw error(answer.status, answer.body, answer.headers[HttpHeaders.RetryAfter])
        }
        return try {
            json.decodeFromString(deserializer, answer.body)
        } catch (e: SerializationException) {
            throw VerificationException.InvalidResponse(firstLine(e))
        } catch (e: IllegalArgumentException) {
            throw VerificationException.InvalidResponse(firstLine(e))
        }
    }

    private suspend fun execute(method: HttpMethod, path: String, body: OutgoingContent? = null): Answer {
        try {
            val response = client.request(credentials.apiBaseUrl.trimEnd('/') + path) {
                this.method = method
                header(HttpHeaders.Authorization, "Bearer ${credentials.token}")
                accept(ContentType.Application.Json)
                if (body != null) setBody(body)
            }
            return Answer(response.status.value, response.headers, response.bodyAsText())
        } catch (e: HttpRequestTimeoutException) {
            throw VerificationException.Timeout()
        } catch (e: ConnectTimeoutException) {
            throw VerificationException.Timeout()
        } catch (e: java.net.SocketTimeoutException) {
            throw VerificationException.Timeout()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw VerificationException.Network(e.message ?: e::class.java.simpleName)
        }
    }

    private fun jsonBody(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): OutgoingContent =
        TextContent(buildJsonObject(build).toString(), ContentType.Application.Json)

    @Serializable
    private data class ChipChallengeWire(
        val challenge: String,
        @SerialName("expires_at") val expiresAt: Long
    )

    @Serializable
    private data class ChipAuthenticationWire(
        val commands: List<String>,
        @SerialName("protected_command") val protectedCommand: String,
        @SerialName("expires_at") val expiresAt: Long
    )

    internal companion object {
        const val LIVENESS_CHALLENGE_PATH = "/api/v1/verify/age/challenge"

        /** The API's route-not-found code. */
        const val ROUTE_NOT_FOUND = "NF_5002"

        const val JPEG = "image/jpeg"
        const val OCTET_STREAM = "application/octet-stream"

        val json = Json { ignoreUnknownKeys = true }

        /**
         * The session ID as one path segment: every byte other than letters, digits, `-`
         * and `_` is percent-encoded, so an ID built by hand cannot leave the segment.
         */
        fun encodePathSegment(value: String): String = buildString {
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt().toChar()
                if (byte >= 0 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_')) {
                    append(c)
                } else {
                    append('%').append("%02X".format(byte.toInt() and 0xFF))
                }
            }
        }

        /** Maps an error response to a [VerificationException]. */
        fun error(status: Int, body: String, retryAfter: String?, nowMillis: Long = System.currentTimeMillis()): VerificationException {
            val envelope = try {
                json.parseToJsonElement(body).jsonObject["error"]?.jsonObject
            } catch (e: Exception) {
                null
            }
            val code = (envelope?.get("code") as? JsonPrimitive)?.contentOrNull
            val message = (envelope?.get("message") as? JsonPrimitive)?.contentOrNull
                ?: HttpStatusCode.fromValue(status).description

            return when (code) {
                "VERIFY_11006" -> VerificationException.SessionNotFound()
                "VERIFY_11007" -> VerificationException.SessionExpired()
                "VERIFY_11008" -> VerificationException.InvalidSessionToken()
                "VERIFY_11009" -> VerificationException.SessionAlreadyCompleted()
                "VERIFY_11010" -> VerificationException.SessionWrongState()
                else -> when (status) {
                    410 -> VerificationException.SessionExpired()
                    429 -> VerificationException.RateLimited(retryAfter?.let { retryDelaySeconds(it, nowMillis) })
                    else -> VerificationException.Server(message, code, status)
                }
            }
        }

        /**
         * `Retry-After` is whole seconds or an HTTP date (RFC 9110 section 10.2.3). Anything
         * else is ignored, and the delay is capped at a day.
         */
        fun retryDelaySeconds(header: String, nowMillis: Long): Long? {
            val max = VerificationException.MAX_RETRY_AFTER_SECONDS
            if (header.isNotEmpty() && header.all { it in '0'..'9' }) {
                return minOf(header.toLongOrNull() ?: max, max)
            }
            val date = httpDateMillis(header) ?: return null
            return ceil((date - nowMillis) / 1000.0).toLong().coerceIn(0, max)
        }

        /** An HTTP date (`Fri, 15 Jan 2027 08:00:30 GMT`) in epoch milliseconds, or null. */
        fun httpDateMillis(value: String): Long? = try {
            if (value.endsWith(" GMT")) value.fromHttpToGmtDate().timestamp else null
        } catch (e: Exception) {
            null
        }

        /** Bytes from an even-length hex string; null when empty or not hex. */
        fun hexBytes(hex: String): ByteArray? {
            if (hex.isEmpty() || hex.length % 2 != 0) return null
            return ByteArray(hex.length / 2) { index ->
                val high = Character.digit(hex[index * 2], 16)
                val low = Character.digit(hex[index * 2 + 1], 16)
                if (high < 0 || low < 0) return null
                ((high shl 4) or low).toByte()
            }
        }

        private fun firstLine(e: Exception): String =
            e.message?.lineSequence()?.firstOrNull() ?: e::class.java.simpleName
    }
}

/** `multipart/form-data` body builder. Fields and files keep the order they are added in. */
internal class MultipartForm {
    val boundary = "TuteliqBoundary-${UUID.randomUUID()}"
    private val body = ByteArrayOutputStream()

    fun addField(name: String, value: String) {
        write("--$boundary\r\nContent-Disposition: form-data; name=\"${escapeFilename(name)}\"\r\n\r\n")
        write(value)
        write("\r\n")
    }

    fun addFile(name: String, filename: String, mimeType: String, data: ByteArray) {
        write("--$boundary\r\nContent-Disposition: form-data; name=\"${escapeFilename(name)}\"; filename=\"${escapeFilename(filename)}\"\r\n")
        write("Content-Type: $mimeType\r\n\r\n")
        body.write(data)
        write("\r\n")
    }

    /** The capture's additional fields, in name order, leaving out reserved names in any letter case. */
    fun addAdditionalFields(liveness: LivenessCapture?) {
        liveness?.additionalFields.orEmpty().toSortedMap()
            .filterKeys { it.lowercase() !in RESERVED_FIELDS }
            .forEach { (name, value) -> addField(name, value) }
    }

    /** `liveness_frame_kinds`: what each `liveness_frame` shows, in upload order (JSON array). */
    fun addFrameKinds(liveness: LivenessCapture?) {
        val kinds = liveness?.frameKinds.orEmpty()
        if (kinds.isNotEmpty()) addField("liveness_frame_kinds", JsonArray(kinds.map { JsonPrimitive(it.value) }).toString())
    }

    /** The `capture_context` field, when there is one. */
    fun addContext(context: CaptureContext?) {
        context?.let { addField("capture_context", it.encodedJson()) }
    }

    /** The `document_country` field, when there is one. */
    fun addDocumentCountry(country: DocumentCountry?) {
        country?.let { addField("document_country", it.value) }
    }

    fun encoded(): ByteArray = body.toByteArray() + "--$boundary--\r\n".toByteArray(Charsets.UTF_8)

    fun content(): OutgoingContent =
        ByteArrayContent(encoded(), ContentType.parse("multipart/form-data; boundary=$boundary"))

    private fun write(text: String) = body.write(text.toByteArray(Charsets.UTF_8))

    companion object {
        /** The fields the session routes read themselves: an additional field never replaces one. */
        val RESERVED_FIELDS: Set<String> = setOf(
            "liveness_token", "liveness_frame", "liveness_frame_kinds", "capture_context", "selfie",
            "document_type", "document_country", "document_capture_source", "id_front", "id_back", "passport",
            "tilt_frame_1", "tilt_frame_2"
        )
    }
}
