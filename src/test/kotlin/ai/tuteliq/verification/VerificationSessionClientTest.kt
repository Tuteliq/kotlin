package ai.tuteliq.verification

import ai.tuteliq.ChipPolicy
import ai.tuteliq.DocumentCountry
import ai.tuteliq.DocumentType
import ai.tuteliq.Tuteliq
import ai.tuteliq.VerificationCheck
import ai.tuteliq.CreateVerificationSessionInput
import ai.tuteliq.VerificationMode
import io.ktor.client.engine.mock.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.util.date.GMTDate
import io.ktor.util.date.Month
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The device-side session client's wire format, checked against a stub of the API.
 * Every value here is invented.
 */
class VerificationSessionClientTest {

    private class Stub(
        private val status: HttpStatusCode = HttpStatusCode.OK,
        private val headers: Map<String, String> = emptyMap(),
        private val respond: (HttpRequestData) -> String = { "{}" }
    ) {
        val requests = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()

        val engine = MockEngine { request ->
            requests += request
            bodies += String(request.body.toByteArray(), Charsets.ISO_8859_1)
            val all = headers + (HttpHeaders.ContentType to "application/json")
            respond(respond(request), status, Headers.build { all.forEach { (k, v) -> append(k, v) } })
        }

        fun client(
            credentials: VerificationSessionCredentials = VerificationSessionCredentials.fromSessionUrl(LINK),
            documentCountry: DocumentCountry? = null
        ) = VerificationSessionClient(credentials, 5_000L, documentCountry, engine)

        val last get() = requests.last()
        val body get() = bodies.last()
    }

    private companion object {
        const val LINK = "https://verify.tuteliq.ai/age/?session=s1&token=t1"
        const val DOCUMENT_OK = """{"valid":true,"quality":"good","issues":[],"retained":true}"""
        const val SELFIE_OK = """{"valid":true,"face_detected":true,"assessed":true}"""
        const val SUBMIT_OK = """{"ok":true,"status":"completed"}"""
        const val CHIP_OK = """{"valid":true,"issues":[],"retained":true}"""
    }

    private val capture = LivenessCapture("""{"id":"x"}""", listOf("f1".toByteArray(), "f2".toByteArray()), "n")

    private fun String.field(name: String, value: String) = contains("name=\"$name\"\r\n\r\n$value\r\n")

    private fun String.file(name: String, filename: String, type: String) =
        contains("name=\"$name\"; filename=\"$filename\"\r\nContent-Type: $type\r\n\r\n")

    private fun String.count(text: String) = split(text).size - 1

    // =========================================================================
    // Authentication and paths
    // =========================================================================

    @Test
    fun `requests carry the session token and never an API key`() = runTest {
        val stub = Stub { """{"verification_mode":"full"}""" }
        stub.client().fetchMode()
        assertEquals("Bearer t1", stub.last.headers[HttpHeaders.Authorization])
        assertNull(stub.last.headers["X-API-Key"])
        assertEquals("application/json", stub.last.headers[HttpHeaders.Accept])
        assertEquals("https://api.tuteliq.ai/api/v1/verify/session/s1/mode", stub.last.url.toString())
        assertEquals(HttpMethod.Get, stub.last.method)
    }

    @Test
    fun `an API base URL override is where requests go`() = runTest {
        val stub = Stub { """{"verification_mode":"full"}""" }
        val credentials = VerificationSessionCredentials.fromSessionUrl(
            "https://verify.staging.example/age/?session=s1&token=t1", "https://api.staging.example/"
        )
        stub.client(credentials).fetchMode()
        assertEquals("https://api.staging.example/api/v1/verify/session/s1/mode", stub.last.url.toString())
    }

    @Test
    fun `a session ID is encoded once and stays one segment`() = runTest {
        val stub = Stub()
        for (id in listOf("a b", "a/../../x", "..")) {
            stub.client(VerificationSessionCredentials(id, "t", VerificationMode.AGE)).reportProgress(VerificationProgressStep.CONNECTED)
        }
        assertEquals(
            listOf(
                "/api/v1/verify/session/a%20b/progress",
                "/api/v1/verify/session/a%2F%2E%2E%2F%2E%2E%2Fx/progress",
                "/api/v1/verify/session/%2E%2E/progress"
            ),
            stub.requests.map { it.url.encodedPath }
        )
    }

    // =========================================================================
    // Mode and progress
    // =========================================================================

    @Test
    fun `fetchMode decodes the session configuration`() = runTest {
        val stub = Stub {
            """{"verification_mode":"full","country":"SE","region":null,"market":"eu","lang":"sv","age_threshold":18,"chip_policy":"instead_of_photo","auto_capture":false,"document_type":"passport","recommended_image_width":1600}"""
        }
        val mode = stub.client().fetchMode()
        assertEquals(VerificationCheck.FULL, mode.verificationMode)
        assertEquals("sv", mode.lang)
        assertEquals(18, mode.ageThreshold)
        assertEquals(ChipPolicy.INSTEAD_OF_PHOTO, mode.chipPolicy)
        assertEquals(false, mode.autoCapture)
        assertFalse(mode.capturesAutomatically)
        assertEquals(DocumentType.PASSPORT, mode.documentType)
        assertEquals(1600, mode.recommendedImageWidth)
    }

    @Test
    fun `values the SDK cannot read do not break fetchMode`() = runTest {
        val stub = Stub {
            """{"verification_mode":"something_new","chip_policy":"something_new","auto_capture":"sometimes","document_type":"library_card","lang":"sv"}"""
        }
        val mode = stub.client().fetchMode()
        assertEquals(VerificationCheck.UNKNOWN, mode.verificationMode)
        assertEquals(ChipPolicy.UNKNOWN, mode.chipPolicy)
        assertNull(mode.autoCapture)
        assertTrue(mode.capturesAutomatically, "a missing or unreadable auto capture means on")
        assertNull(mode.documentType)
        assertEquals("sv", mode.lang)
    }

    @Test
    fun `reportProgress posts the step as JSON`() = runTest {
        val stub = Stub { """{"ok":true}""" }
        stub.client().reportProgress(VerificationProgressStep.CHIP_NOT_FOUND)
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/verify/session/s1/progress", stub.last.url.encodedPath)
        assertEquals(ContentType.Application.Json, stub.last.body.contentType?.withoutParameters())
        assertEquals(buildJsonObject { put("step", "chip_not_found") }, Json.parseToJsonElement(stub.body))
    }

    @Test
    fun `reportProgress sends chip_check_failed`() = runTest {
        val stub = Stub { """{"ok":true}""" }
        stub.client().reportProgress(VerificationProgressStep.CHIP_CHECK_FAILED)
        assertEquals(buildJsonObject { put("step", "chip_check_failed") }, Json.parseToJsonElement(stub.body))
    }

    @Test
    fun `reportProgress ignores failures`() = runTest {
        Stub(HttpStatusCode.TooManyRequests) { """{"error":{"code":"RATE_LIMIT_EXCEEDED","message":"x"}}""" }
            .client().reportProgress(VerificationProgressStep.CONNECTED)
        val offline = MockEngine { throw IOException("offline") }
        VerificationSessionClient(VerificationSessionCredentials.fromSessionUrl(LINK), 5_000L, null, offline)
            .reportProgress(VerificationProgressStep.CONNECTED)
    }

    // =========================================================================
    // Liveness
    // =========================================================================

    @Test
    fun `fetchLivenessChallenge uses the public challenge route`() = runTest {
        val stub = Stub { """{"nonce":"n","signature":"s","expires_at":1760000300000,"challenges":["center","blink"]}""" }
        val challenge = stub.client().fetchLivenessChallenge()
        assertEquals("https://api.tuteliq.ai/api/v1/verify/age/challenge", stub.last.url.toString())
        assertEquals(LivenessChallenge("n", "s", 1760000300000, listOf("center", "blink")), challenge)
    }

    @Test
    fun `startLiveness reads the server's clock from the Date header`() = runTest {
        val serverNow = GMTDate(System.currentTimeMillis() - 30_000).toHttpDate()
        val stub = Stub(headers = mapOf(HttpHeaders.Date to serverNow)) {
            """{"nonce":"n","signature":"s","expires_at":9999999999999,"challenges":["center"]}"""
        }
        val builder = stub.client().startLiveness()
        assertEquals("/api/v1/verify/age/challenge", stub.last.url.encodedPath)
        assertEquals("n", builder.challenge.nonce)
        assertTrue(builder.clockOffsetMillis in -32_000L..-28_000L, "offset ${builder.clockOffsetMillis}")
    }

    @Test
    fun `startLiveness without a Date header uses the device clock`() = runTest {
        val stub = Stub { """{"nonce":"n","signature":"s","expires_at":9999999999999,"challenges":["center"]}""" }
        assertEquals(0L, stub.client().startLiveness().clockOffsetMillis)
    }

    @Test
    fun `startLiveness through the interface keeps the server's clock`() = runTest {
        val serverNow = GMTDate(System.currentTimeMillis() + 45_000).toHttpDate()
        val stub = Stub(headers = mapOf(HttpHeaders.Date to serverNow)) {
            """{"nonce":"n","signature":"s","expires_at":9999999999999,"challenges":["center"]}"""
        }
        val api: VerificationSessionApi = stub.client()
        val builder = api.startLiveness()
        assertEquals("n", builder.challenge.nonce)
        assertTrue(builder.clockOffsetMillis in 43_000L..47_000L, "offset ${builder.clockOffsetMillis}")
    }

    @Test
    fun `another implementation starts liveness from its challenge on the device's clock`() = runTest {
        val challenge = LivenessChallenge("fake", "s", 9999999999999, listOf("center", "blink"))
        val api = ChallengeOnlyApi(challenge)
        val before = System.currentTimeMillis()
        val builder = api.startLiveness()
        assertEquals(challenge, builder.challenge)
        assertEquals(0L, builder.clockOffsetMillis)
        assertTrue(builder.createdAt in before..System.currentTimeMillis())
    }

    /** Another implementation of the interface, as a capture UI's fake would be: only the challenge works. */
    private class ChallengeOnlyApi(private val challenge: LivenessChallenge) : VerificationSessionApi {
        override suspend fun fetchLivenessChallenge() = challenge
        override suspend fun fetchMode(): SessionModeInfo = error("unused")
        override suspend fun reportProgress(step: VerificationProgressStep) = error("unused")
        override suspend fun validateDocument(
            jpeg: ByteArray, side: DocumentSide, documentType: DocumentType, captureSource: DocumentCaptureSource, context: CaptureContext?
        ): DocumentValidationResult = error("unused")
        override suspend fun fetchChipChallenge(): ChipChallenge = error("unused")
        override suspend fun startChipAuthentication(dg14: ByteArray): ChipAuthenticationCommands = error("unused")
        override suspend fun validateChip(
            files: Map<ChipFile, ByteArray>, documentType: DocumentType, activeAuthenticationSignature: ByteArray?,
            chipAuthenticationResponse: ByteArray?, context: CaptureContext?
        ): ChipValidationResult? = error("unused")
        override suspend fun validateSelfie(jpeg: ByteArray, liveness: LivenessCapture?, context: CaptureContext?): SelfieValidationResult =
            error("unused")
        override suspend fun submit(submission: SessionSubmission): SessionSubmitResult = error("unused")
    }

    // =========================================================================
    // Document
    // =========================================================================

    @Test
    fun `validateDocument sends its fields before the file`() = runTest {
        val stub = Stub { DOCUMENT_OK }
        val result = stub.client().validateDocument("IMG".toByteArray(), DocumentSide.PASSPORT, DocumentType.PASSPORT, DocumentCaptureSource.CAMERA)
        assertTrue(result.retained)
        assertEquals(DocumentQuality.GOOD, result.quality)
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/verify/session/s1/validate-document", stub.last.url.encodedPath)
        assertEquals(ContentType.MultiPart.FormData, stub.last.body.contentType?.withoutParameters())
        val body = stub.body
        assertTrue(body.field("side", "passport"), body)
        assertTrue(body.field("document_type", "passport"), body)
        assertTrue(body.field("document_capture_source", "camera"), body)
        assertTrue(body.file("document", "document.jpg", "image/jpeg"), body)
        assertTrue(body.indexOf("name=\"side\"") < body.indexOf("name=\"document\";"), "fields before the file")
        assertFalse(body.contains("capture_context"), "no context, no field")
        assertFalse(body.contains("document_country"), "no country, no field")
        assertTrue(body.endsWith("--\r\n"))
    }

    @Test
    fun `an unknown document quality decodes instead of throwing`() = runTest {
        val stub = Stub { """{"valid":false,"quality":"blurry_v2","issues":["glare"],"retained":false}""" }
        val result = stub.client().validateDocument(byteArrayOf(1), DocumentSide.FRONT, DocumentType.NATIONAL_ID, DocumentCaptureSource.FILE)
        assertEquals(DocumentQuality.UNKNOWN, result.quality)
        assertEquals(listOf("glare"), result.issues)
    }

    @Test
    fun `the document country travels with the document and the submit`() = runTest {
        val stub = Stub { if (it.url.encodedPath.endsWith("/submit")) SUBMIT_OK else DOCUMENT_OK }
        val client = stub.client(documentCountry = DocumentCountry.SWEDEN)
        client.validateDocument("IMG".toByteArray(), DocumentSide.FRONT, DocumentType.DRIVERS_LICENSE, DocumentCaptureSource.CAMERA)
        assertTrue(stub.body.field("document_country", "SE"), stub.body)
        assertTrue(stub.body.indexOf("name=\"document_country\"") < stub.body.indexOf("name=\"document\";"))
        client.submit(SessionSubmission(documentType = DocumentType.DRIVERS_LICENSE, selfie = "S".toByteArray(), liveness = capture))
        assertTrue(stub.body.field("document_country", "SE"), stub.body)
    }

    // =========================================================================
    // Chip
    // =========================================================================

    @Test
    fun `fetchChipChallenge decodes the challenge bytes`() = runTest {
        val stub = Stub { """{"challenge":"0a1b2c3d4e5f6071","expires_at":1760000120000}""" }
        val challenge = stub.client().fetchChipChallenge()
        assertContentEquals(byteArrayOf(0x0A, 0x1B, 0x2C, 0x3D, 0x4E, 0x5F, 0x60, 0x71), challenge.challenge)
        assertEquals(1760000120000, challenge.expiresAt)
        assertEquals("/api/v1/verify/session/s1/chip-challenge", stub.last.url.encodedPath)
        assertEquals(HttpMethod.Get, stub.last.method)
        assertEquals("Bearer t1", stub.last.headers[HttpHeaders.Authorization])
    }

    @Test
    fun `a malformed chip challenge is an invalid response`() = runTest {
        for (hex in listOf("xyz0", "abc", "")) {
            val stub = Stub { """{"challenge":"$hex","expires_at":1}""" }
            assertFailsWith<VerificationException.InvalidResponse>(hex) { stub.client().fetchChipChallenge() }
        }
    }

    @Test
    fun `startChipAuthentication sends DG14 as base64 and decodes the commands`() = runTest {
        val stub = Stub { """{"commands":["002241a4","00860000"],"protected_command":"0cb08100","expires_at":1760000120000}""" }
        val start = stub.client().startChipAuthentication(byteArrayOf(0x6E, 0x01, 0x02))
        assertEquals(2, start.commands.size)
        assertContentEquals(byteArrayOf(0x00, 0x22, 0x41, 0xA4.toByte()), start.commands[0])
        assertContentEquals(byteArrayOf(0x00, 0x86.toByte(), 0x00, 0x00), start.commands[1])
        assertContentEquals(byteArrayOf(0x0C, 0xB0.toByte(), 0x81.toByte(), 0x00), start.protectedCommand)
        assertEquals(1760000120000, start.expiresAt)
        assertEquals("/api/v1/verify/session/s1/chip-authentication", stub.last.url.encodedPath)
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals(ContentType.Application.Json, stub.last.body.contentType?.withoutParameters())
        assertEquals(buildJsonObject { put("dg14", "bgEC") }, Json.parseToJsonElement(stub.body))
    }

    @Test
    fun `malformed chip authentication commands are an invalid response`() = runTest {
        val stub = Stub { """{"commands":["zz"],"protected_command":"0c","expires_at":1}""" }
        assertFailsWith<VerificationException.InvalidResponse> { stub.client().startChipAuthentication(byteArrayOf(0x6E)) }
    }

    @Test
    fun `validateChip uploads every chip file raw`() = runTest {
        val stub = Stub { CHIP_OK }
        val files = ChipFile.entries.associateWith { byteArrayOf(0x60) }
        val result = stub.client().validateChip(files, DocumentType.PASSPORT)
        assertEquals(true, result?.retained)
        assertNull(result?.usableAsDocument)
        assertEquals("/api/v1/verify/session/s1/validate-chip", stub.last.url.encodedPath)
        val body = stub.body
        assertTrue(body.field("document_type", "passport"), body)
        val names = listOf("ef_com", "dg1", "dg2", "dg11", "dg12", "dg14", "dg15", "ef_sod")
        for (name in names) assertTrue(body.file(name, "$name.bin", "application/octet-stream"), name)
        assertEquals(names, names.sortedBy { body.indexOf("name=\"$it\";") }, "files in chip file order")
        assertFalse(body.contains("aa_signature"))
        assertFalse(body.contains("ca_response"))
    }

    @Test
    fun `validateChip sends the Active Authentication signature`() = runTest {
        val stub = Stub { """{"valid":true,"issues":[],"retained":true,"usable_as_document":true}""" }
        val result = stub.client().validateChip(
            mapOf(ChipFile.DG1 to byteArrayOf(0x61), ChipFile.DG15 to byteArrayOf(0x6F), ChipFile.SOD to byteArrayOf(0x77)),
            DocumentType.PASSPORT,
            activeAuthenticationSignature = byteArrayOf(0xAA.toByte(), 0xBB.toByte())
        )
        assertEquals(true, result?.usableAsDocument)
        assertTrue(stub.body.file("aa_signature", "aa_signature.bin", "application/octet-stream"), stub.body)
        assertFalse(stub.body.contains("ca_response"))
    }

    @Test
    fun `validateChip sends the Chip Authentication response`() = runTest {
        val stub = Stub { """{"valid":true,"issues":[],"retained":true,"usable_as_document":true}""" }
        stub.client().validateChip(
            mapOf(ChipFile.DG1 to byteArrayOf(0x61), ChipFile.DG14 to byteArrayOf(0x6E), ChipFile.SOD to byteArrayOf(0x77)),
            DocumentType.PASSPORT,
            chipAuthenticationResponse = byteArrayOf(0x99.toByte(), 0x02, 0x90.toByte(), 0x00)
        )
        assertTrue(stub.body.file("ca_response", "ca_response.bin", "application/octet-stream"), stub.body)
        assertFalse(stub.body.contains("aa_signature"))
    }

    @Test
    fun `validateChip sends no empty signature or response`() = runTest {
        val stub = Stub { CHIP_OK }
        stub.client().validateChip(mapOf(ChipFile.DG1 to byteArrayOf(0x61)), DocumentType.PASSPORT, byteArrayOf(), byteArrayOf())
        assertFalse(stub.body.contains("aa_signature"))
        assertFalse(stub.body.contains("ca_response"))
    }

    @Test
    fun `validateChip is null when the API lacks the route`() = runTest {
        val stub = Stub(HttpStatusCode.NotFound) { """{"error":{"code":"NF_5002","message":"Route not found"}}""" }
        assertNull(stub.client().validateChip(mapOf(ChipFile.DG1 to byteArrayOf(0x61)), DocumentType.PASSPORT))
    }

    @Test
    fun `validateChip throws for a missing session`() = runTest {
        val stub = Stub(HttpStatusCode.NotFound) { """{"error":{"code":"VERIFY_11006","message":"Session not found"}}""" }
        assertFailsWith<VerificationException.SessionNotFound> {
            stub.client().validateChip(mapOf(ChipFile.DG1 to byteArrayOf(0x61)), DocumentType.PASSPORT)
        }
    }

    @Test
    fun `validateChip throws for any other 404`() = runTest {
        for ((body, code) in listOf("""{"error":{"code":"OTHER","message":"x"}}""" to "OTHER", "<html>Not Found</html>" to null)) {
            val stub = Stub(HttpStatusCode.NotFound) { body }
            val error = assertFailsWith<VerificationException.Server>(body) {
                stub.client().validateChip(mapOf(ChipFile.DG1 to byteArrayOf(0x61)), DocumentType.PASSPORT)
            }
            assertEquals(code, error.code)
            assertEquals(404, error.statusCode)
        }
    }

    // =========================================================================
    // Selfie
    // =========================================================================

    @Test
    fun `validateSelfie sends the token, frame kinds and frames`() = runTest {
        val stub = Stub { SELFIE_OK }
        val capture = LivenessCapture(
            "{}", listOf("A".toByteArray(), "B".toByteArray()), "n",
            listOf(LivenessFrameKind.BLINK_CLOSED, LivenessFrameKind.BLINK_OPEN)
        )
        val result = stub.client().validateSelfie("IMG".toByteArray(), capture)
        assertTrue(result.assessed)
        assertTrue(result.faceDetected)
        assertEquals("/api/v1/verify/session/s1/validate-selfie", stub.last.url.encodedPath)
        val body = stub.body
        assertTrue(body.field("liveness_token", "{}"), body)
        assertTrue(body.field("liveness_frame_kinds", """["blink_closed","blink_open"]"""), body)
        assertTrue(body.file("selfie", "selfie.jpg", "image/jpeg"), body)
        assertEquals(2, body.count("name=\"liveness_frame\"; filename=\"liveness_frame.jpg\"\r\nContent-Type: image/jpeg"))
        assertTrue(body.indexOf("name=\"selfie\"") < body.indexOf("name=\"liveness_frame\""), "selfie before the frames")
        assertTrue(body.indexOf("A\r\n") < body.indexOf("B\r\n"), "frames in capture order")
    }

    @Test
    fun `validateSelfie without a capture sends only the selfie`() = runTest {
        val stub = Stub { """{"valid":false,"face_detected":true,"message":"Only one person, please","reason":"multiple_faces","assessed":false}""" }
        val result = stub.client().validateSelfie("IMG".toByteArray(), null)
        assertEquals(SelfieRefusalReason.MULTIPLE_FACES, result.reason)
        assertFalse(result.assessed)
        assertFalse(stub.body.contains("liveness_token"))
        assertFalse(stub.body.contains("liveness_frame"))
        assertEquals(1, stub.body.count("Content-Disposition"))
    }

    @Test
    fun `the capture context travels as a field before the files`() = runTest {
        val stub = Stub { SELFIE_OK }
        val context = CaptureContext(
            CaptureContext.SdkInfo("my-capture-ui", "1.0", "android", "16", "Pixel 9"),
            "custom", 3,
            face = CaptureContext.FaceCaptureInfo("front_wide", "custom", 1)
        )
        stub.client().validateSelfie("IMG".toByteArray(), null, context)
        val body = stub.body
        assertTrue(body.field("capture_context", context.encodedJson()), body)
        assertTrue(body.indexOf("name=\"capture_context\"") < body.indexOf("name=\"selfie\""))
        assertTrue(body.contains("\"pipeline_version\":3"))
        assertTrue(body.contains("\"liveness_engine\":\"custom\""))
    }

    @Test
    fun `additional fields travel with the capture, before the files`() = runTest {
        val stub = Stub { if (it.url.encodedPath.endsWith("/submit")) SUBMIT_OK else SELFIE_OK }
        val capture = LivenessCapture(
            "{}", listOf("A".toByteArray()), "n",
            additionalFields = mapOf("extra_two" to "value-2", "extra_one" to "value-1")
        )
        stub.client().validateSelfie("IMG".toByteArray(), capture)
        stub.client().submit(SessionSubmission(selfie = "IMG".toByteArray(), liveness = capture))
        assertEquals(2, stub.bodies.size)
        for (body in stub.bodies) {
            assertTrue(body.field("extra_one", "value-1"), body)
            assertTrue(body.field("extra_two", "value-2"), body)
            assertTrue(body.indexOf("name=\"extra_one\"") < body.indexOf("name=\"extra_two\""), "in name order")
            assertTrue(body.indexOf("name=\"extra_two\"") < body.indexOf("name=\"selfie\""), "fields come before the files")
        }
    }

    @Test
    fun `platform attestation fields travel as additional fields`() = runTest {
        val stub = Stub { if (it.url.encodedPath.endsWith("/submit")) SUBMIT_OK else SELFIE_OK }
        val capture = LivenessCapture(
            "{}", listOf("A".toByteArray()), "n",
            additionalFields = mapOf("app_attest_attestation" to "YXR0ZXN0", "app_attest_key_id" to "a2V5")
        )
        stub.client().validateSelfie("IMG".toByteArray(), capture)
        stub.client().submit(SessionSubmission(selfie = "IMG".toByteArray(), liveness = capture))
        for (body in stub.bodies) {
            assertTrue(body.field("app_attest_attestation", "YXR0ZXN0"), body)
            assertTrue(body.field("app_attest_key_id", "a2V5"), body)
        }
    }

    @Test
    fun `additional fields cannot replace the request's own fields in any letter case`() = runTest {
        val stub = Stub { SELFIE_OK }
        val reserved = MultipartForm.RESERVED_FIELDS.flatMap { listOf(it, it.uppercase(), it.replaceFirstChar(Char::uppercase)) }
        val capture = LivenessCapture(
            """{"real":1}""", listOf("A".toByteArray()), "n",
            additionalFields = reserved.associateWith { "forged" } + ("extra" to "kept")
        )
        stub.client().validateSelfie("IMG".toByteArray(), capture)
        val body = stub.body
        assertEquals(1, body.count("name=\"liveness_token\""), "one liveness_token, the capture's own")
        assertTrue(body.field("liveness_token", """{"real":1}"""))
        assertFalse(body.contains("forged"), body)
        assertFalse(body.lowercase().contains("name=\"capture_context\""))
        assertTrue(body.field("extra", "kept"))
    }

    @Test
    fun `an additional field name cannot break out of its part header`() = runTest {
        val stub = Stub { SELFIE_OK }
        val capture = LivenessCapture("{}", emptyList(), "n", additionalFields = mapOf("a\"\r\nX-Injected: 1" to "v"))
        stub.client().validateSelfie("IMG".toByteArray(), capture)
        assertFalse(stub.body.contains("\r\nX-Injected"), stub.body)
        assertTrue(stub.body.contains("name=\"a\\\"X-Injected: 1\""), stub.body)
    }

    // =========================================================================
    // Submit
    // =========================================================================

    @Test
    fun `submit sends a passport as the front and as the passport`() = runTest {
        val stub = Stub { SUBMIT_OK }
        val result = stub.client().submit(
            SessionSubmission(
                documentType = DocumentType.PASSPORT, documentFront = "P".toByteArray(),
                documentCaptureSource = DocumentCaptureSource.CAMERA, selfie = "S".toByteArray(), liveness = capture
            )
        )
        assertEquals(SessionSubmitStatus.COMPLETED, result.status)
        assertEquals("/api/v1/verify/session/s1/submit", stub.last.url.encodedPath)
        val body = stub.body
        assertTrue(body.field("document_type", "passport"), body)
        assertTrue(body.field("document_capture_source", "camera"), body)
        assertTrue(body.file("id_front", "id_front.jpg", "image/jpeg"), body)
        assertTrue(body.file("passport", "passport.jpg", "image/jpeg"), body)
        assertTrue(body.file("selfie", "selfie.jpg", "image/jpeg"), body)
        assertTrue(body.field("liveness_token", """{"id":"x"}"""), body)
        assertEquals(2, body.count("name=\"liveness_frame\""))
        assertFalse(body.contains("name=\"id_back\""))
        assertFalse(body.contains("liveness_frame_kinds"), "no kinds, no field")
    }

    @Test
    fun `submit sends the back and at most two tilt frames`() = runTest {
        val stub = Stub { SUBMIT_OK }
        stub.client().submit(
            SessionSubmission(
                documentType = DocumentType.NATIONAL_ID, documentFront = "F".toByteArray(), documentBack = "B".toByteArray(),
                tiltFrames = listOf("T1".toByteArray(), "T2".toByteArray(), "T3".toByteArray())
            )
        )
        val body = stub.body
        assertTrue(body.file("id_back", "id_back.jpg", "image/jpeg"), body)
        assertTrue(body.file("tilt_frame_1", "tilt_1.jpg", "image/jpeg"), body)
        assertTrue(body.file("tilt_frame_2", "tilt_2.jpg", "image/jpeg"), body)
        assertFalse(body.contains("tilt_frame_3"))
        assertFalse(body.contains("name=\"passport\""))
        assertFalse(body.contains("liveness_token"))
    }

    @Test
    fun `an empty submit sends only the closing boundary`() = runTest {
        val stub = Stub { SUBMIT_OK }
        stub.client().submit(SessionSubmission())
        assertFalse(stub.body.contains("Content-Disposition"))
        assertTrue(stub.body.startsWith("--TuteliqBoundary-") && stub.body.endsWith("--\r\n"), stub.body)
    }

    @Test
    fun `submit says why it needs a document`() = runTest {
        val stub = Stub { """{"ok":true,"status":"document_required","reason":"chip_not_usable"}""" }
        val result = stub.client().submit(SessionSubmission(documentType = DocumentType.PASSPORT))
        assertEquals(SessionSubmitStatus.DOCUMENT_REQUIRED, result.status)
        assertEquals(SessionSubmitReason.CHIP_NOT_USABLE, result.reason)

        val later = Stub { """{"ok":true,"status":"some_new_state","reason":"later_reason"}""" }
            .client().submit(SessionSubmission())
        assertEquals(SessionSubmitStatus.UNKNOWN, later.status)
        assertEquals(SessionSubmitReason.UNKNOWN, later.reason)
    }

    @Test
    fun `no request is retried`() = runTest {
        val stub = Stub(HttpStatusCode.InternalServerError) { """{"error":{"code":"SRV_9001","message":"Internal error"}}""" }
        val client = stub.client()
        assertFailsWith<VerificationException.Server> { client.submit(SessionSubmission(selfie = byteArrayOf(1), liveness = capture)) }
        assertFailsWith<VerificationException.Server> { client.validateSelfie(byteArrayOf(1), capture) }
        assertFailsWith<VerificationException.Server> {
            client.validateDocument(byteArrayOf(1), DocumentSide.FRONT, DocumentType.PASSPORT, DocumentCaptureSource.FILE)
        }
        assertEquals(3, stub.requests.size)
    }

    // =========================================================================
    // Errors
    // =========================================================================

    @Test
    fun `session error codes map to their own errors`() {
        val cases = mapOf(
            "VERIFY_11006" to VerificationException.SessionNotFound::class,
            "VERIFY_11007" to VerificationException.SessionExpired::class,
            "VERIFY_11008" to VerificationException.InvalidSessionToken::class,
            "VERIFY_11009" to VerificationException.SessionAlreadyCompleted::class,
            "VERIFY_11010" to VerificationException.SessionWrongState::class
        )
        for ((code, type) in cases) {
            val error = VerificationSessionClient.error(400, """{"error":{"code":"$code","message":"m"}}""", null)
            assertEquals(type, error::class, code)
            assertEquals(code, error.code)
        }
    }

    @Test
    fun `a 410 is an expired session and a 429 is rate limited`() {
        assertIs<VerificationException.SessionExpired>(VerificationSessionClient.error(410, "", null))
        val limited = VerificationSessionClient.error(429, """{"error":{"code":"RATE_LIMIT_EXCEEDED","message":"x"}}""", "12")
        assertEquals(12L, assertIs<VerificationException.RateLimited>(limited).retryAfterSeconds)
        assertEquals("Too many attempts. Try again in 12 seconds.", limited.message)
        val noHeader = assertIs<VerificationException.RateLimited>(VerificationSessionClient.error(429, "", null))
        assertNull(noHeader.retryAfterSeconds)
        assertEquals("Too many attempts. Try again shortly.", noHeader.message)
    }

    @Test
    fun `any other error keeps the API's code, message and status`() {
        val error = assertIs<VerificationException.Server>(
            VerificationSessionClient.error(400, """{"error":{"code":"VAL_2001","message":"document_type is invalid"}}""", null)
        )
        assertEquals("VAL_2001", error.code)
        assertEquals("document_type is invalid", error.message)
        assertEquals(400, error.statusCode)
        val bare = assertIs<VerificationException.Server>(VerificationSessionClient.error(502, "<html>", null))
        assertNull(bare.code)
        assertEquals("Bad Gateway", bare.message)
    }

    @Test
    fun `an error response reaches the caller as a typed error`() = runTest {
        val stub = Stub(HttpStatusCode.Gone) { """{"error":{"code":"VERIFY_11007","message":"Session expired"}}""" }
        assertFailsWith<VerificationException.SessionExpired> { stub.client().fetchMode() }
    }

    @Test
    fun `Retry-After is whole seconds or an HTTP date, capped at a day`() {
        val now = GMTDate(0, 0, 8, 15, Month.JANUARY, 2027).timestamp
        assertEquals(12L, VerificationSessionClient.retryDelaySeconds("12", now))
        assertEquals(0L, VerificationSessionClient.retryDelaySeconds("0", now))
        assertEquals(86_400L, VerificationSessionClient.retryDelaySeconds("3000000000", now))
        assertEquals(86_400L, VerificationSessionClient.retryDelaySeconds("99999999999999999999999999999999", now))
        assertEquals(30L, VerificationSessionClient.retryDelaySeconds("Fri, 15 Jan 2027 08:00:30 GMT", now))
        assertEquals(0L, VerificationSessionClient.retryDelaySeconds("Fri, 15 Jan 2027 07:00:00 GMT", now))
        for (header in listOf("", "-5", "1.5", " 12", "soon", "Fri, 15 Jan 2027 08:00:30 PST")) {
            assertNull(VerificationSessionClient.retryDelaySeconds(header, now), header)
        }
    }

    @Test
    fun `an undecodable success is an invalid response`() = runTest {
        val stub = Stub { "not json" }
        assertFailsWith<VerificationException.InvalidResponse> { stub.client().fetchMode() }
    }

    @Test
    fun `a transport failure is a network error`() = runTest {
        val engine = MockEngine { throw IOException("connection reset") }
        val client = VerificationSessionClient(VerificationSessionCredentials.fromSessionUrl(LINK), 5_000L, null, engine)
        val error = assertFailsWith<VerificationException.Network> { client.fetchMode() }
        assertEquals("Network error: connection reset", error.message)
    }

    // =========================================================================
    // Redaction and credentials from the server SDK
    // =========================================================================

    @Test
    fun `nothing that prints the client or a capture shows a secret`() {
        val secret = "secret-token-123"
        val credentials = VerificationSessionCredentials.fromSessionUrl("https://verify.tuteliq.ai/age/?session=s1&token=$secret")
        val client = VerificationSessionClient(credentials)
        val capture = LivenessCapture("""{"signature":"$secret"}""", listOf(byteArrayOf(1)), "n", additionalFields = mapOf("extra" to secret))
        for (text in listOf(credentials.toString(), client.toString(), capture.toString())) {
            assertFalse(text.contains(secret), text)
        }
        assertTrue(credentials.toString().contains("s1"), "the session ID is not a secret and helps debugging")
        assertTrue(capture.toString().contains("extra"), "field names are shown, never their values")
        client.close()
    }

    @Test
    fun `createVerificationCredentials points the device at the server client's API`() = runTest {
        val engine = MockEngine {
            respond(
                """{"session_id":"s9","mobile_url":"https://verify.staging.example/identity/?session=s9&token=tk","expires_at":1763380900000,"mode":"identity"}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")
            )
        }
        val server = Tuteliq("test-api-key-12345", 5_000L, 3, 1L, "https://api.staging.example", engine)
        val credentials = server.createVerificationCredentials(CreateVerificationSessionInput(VerificationMode.IDENTITY))
        assertEquals("s9", credentials.sessionId)
        assertEquals("tk", credentials.token)
        assertEquals(VerificationMode.IDENTITY, credentials.mode)
        assertEquals("https://api.staging.example", credentials.apiBaseUrl)
        assertEquals(1, engine.requestHistory.size, "session creation is not retried")
    }
}
