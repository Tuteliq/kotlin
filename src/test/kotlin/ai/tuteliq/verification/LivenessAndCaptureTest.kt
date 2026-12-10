package ai.tuteliq.verification

import ai.tuteliq.DocumentCountry
import kotlinx.serialization.json.*
import java.util.Locale
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The liveness token, the capture context and the document country. Every value here is invented. */
class LivenessAndCaptureTest {

    private val now = System.currentTimeMillis()

    private fun challenge(types: List<String> = listOf("center", "blink"), expiresIn: Long = 300_000) =
        LivenessChallenge("nonce-1", "sig", now + expiresIn, types)

    // =========================================================================
    // Liveness token
    // =========================================================================

    @Test
    fun `the token has the server's shape`() {
        // In the past: a completion may not be recorded in the future.
        val start = now - 10_000
        val builder = LivenessTokenBuilder(challenge(), start)
        builder.complete("center", start + 1_000)
        builder.complete("blink", start + 2_000)

        val json = Json.parseToJsonElement(builder.encoded()).jsonObject
        assertEquals(listOf("challenges", "createdAt", "id", "nonce", "nonceExpiresAt", "signature"), json.keys.toList())
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(json["id"]!!.jsonPrimitive.content))
        assertEquals("nonce-1", json["nonce"]?.jsonPrimitive?.content)
        assertEquals("sig", json["signature"]?.jsonPrimitive?.content)
        assertEquals(now + 300_000, json["nonceExpiresAt"]?.jsonPrimitive?.long)
        assertEquals(start, json["createdAt"]?.jsonPrimitive?.long)
        val steps = json["challenges"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("center", "blink"), steps.map { it["type"]?.jsonPrimitive?.content })
        assertEquals(listOf(true, true), steps.map { it["passed"]?.jsonPrimitive?.boolean })
        assertEquals(listOf(start + 1_000, start + 2_000), steps.map { it["completedAt"]?.jsonPrimitive?.long })
    }

    @Test
    fun `out of order, too fast and incomplete sequences are refused`() {
        val start = now - 10_000
        val builder = LivenessTokenBuilder(challenge(), start)
        assertFailsWith<VerificationException.LivenessFailed> { builder.complete("blink", start + 1_000) }
        assertFailsWith<VerificationException.LivenessFailed> { builder.complete("center", start + 200) }
        builder.complete("center", start + 600)
        assertEquals("blink", builder.nextChallenge)
        assertFailsWith<VerificationException.LivenessFailed>("incomplete") { builder.encoded() }
    }

    @Test
    fun `a completion in the future is refused`() {
        val builder = LivenessTokenBuilder(challenge(), now - 5_000)
        assertFailsWith<VerificationException.LivenessFailed> { builder.complete("center", now + 30_000, now) }
    }

    @Test
    fun `an expired token is not encoded`() {
        val start = now - 400_000
        val builder = LivenessTokenBuilder(challenge(expiresIn = -10_000), start)
        builder.complete("center", start + 1_000)
        builder.complete("blink", start + 2_000)
        assertTrue(builder.isComplete)
        assertTrue(builder.isExpired(now))
        assertFailsWith<VerificationException.LivenessFailed> { builder.encoded(now) }
    }

    @Test
    fun `a token older than its maximum age expires even if its challenge has not`() {
        val start = now - LivenessTokenBuilder.MAXIMUM_AGE_MILLIS - 1_000
        assertTrue(LivenessTokenBuilder(challenge(expiresIn = 3_600_000), start).isExpired(now))
    }

    @Test
    fun `the earliest next completion is the minimum interval after the last step`() {
        val start = now - 10_000
        val builder = LivenessTokenBuilder(challenge(), start)
        assertEquals(start + LivenessTokenBuilder.MINIMUM_STEP_INTERVAL_MILLIS, builder.earliestNextCompletion)
        builder.complete("center", start + 2_000)
        assertEquals(start + 2_000 + LivenessTokenBuilder.MINIMUM_STEP_INTERVAL_MILLIS, builder.earliestNextCompletion)
        assertFalse(builder.isExpired(now))
    }

    /** A phone a few seconds fast must not fail a real user: timestamps are sent on the server's clock. */
    @Test
    fun `timestamps are sent on the server's clock`() {
        val start = now - 10_000
        val builder = LivenessTokenBuilder(challenge(), start, clockOffsetMillis = -7_000)
        builder.complete("center", start + 1_000)
        assertEquals(start + 1_000 + LivenessTokenBuilder.MINIMUM_STEP_INTERVAL_MILLIS, builder.earliestNextCompletion, "device clock")
        builder.complete("blink", start + 2_000)
        val json = Json.parseToJsonElement(builder.encoded()).jsonObject
        assertEquals(start - 7_000, json["createdAt"]?.jsonPrimitive?.long)
        assertEquals(start - 6_000, json["challenges"]!!.jsonArray[0].jsonObject["completedAt"]?.jsonPrimitive?.long)
    }

    @Test
    fun `the builder never prints the challenge signature`() {
        val id = UUID.fromString("00000000-0000-4000-8000-000000000000")
        val builder = LivenessTokenBuilder(LivenessChallenge("n", "secret-signature", now + 1_000, listOf("center")), now, id = id)
        assertEquals("00000000-0000-4000-8000-000000000000", builder.id)
        assertFalse(builder.toString().contains("secret-signature"))
    }

    // =========================================================================
    // Liveness capture
    // =========================================================================

    @Test
    fun `frame kinds that do not match the frames are dropped`() {
        val capture = LivenessCapture("{}", listOf("A".toByteArray()), "n", listOf(LivenessFrameKind.CENTER, LivenessFrameKind.SMILE))
        assertEquals(emptyList(), capture.frameKinds)
        assertNull(capture.labeledFrames.first().first)
        assertEquals(emptyMap(), LivenessCapture("{}", emptyList(), "n").additionalFields)
    }

    @Test
    fun `labeled frames pair each frame with its kind`() {
        val capture = LivenessCapture("{}", listOf("A".toByteArray(), "B".toByteArray()), "n", listOf(LivenessFrameKind.CENTER, LivenessFrameKind.TURN_LEFT))
        assertEquals(listOf(LivenessFrameKind.CENTER, LivenessFrameKind.TURN_LEFT), capture.labeledFrames.map { it.first })
    }

    @Test
    fun `the capture carries the depth result and prints only its verdict`() {
        val depth = LivenessDepthEvidence("tof", LivenessDepthEvidence.Verdict.FLAT, 10, 9, 0.123, 0.456, 0.789)
        val capture = LivenessCapture("{}", listOf("A".toByteArray()), "n", depth = depth)
        assertEquals(depth, capture.depth)
        val printed = capture.toString()
        assertTrue(printed.contains("depth=flat"), printed)
        for (detail in listOf("tof", "0.123", "0.456", "0.789")) assertFalse(printed.contains(detail), printed)
        assertNull(LivenessCapture("{}", emptyList(), "n").depth)
        assertTrue(LivenessCapture("{}", emptyList(), "n").toString().contains("depth=none"))
    }

    @Test
    fun `the depth result is optional and keeps positional arguments`() {
        val capture = LivenessCapture("{}", listOf("A".toByteArray()), "n", listOf(LivenessFrameKind.CENTER), mapOf("k" to "v"))
        assertEquals(listOf(LivenessFrameKind.CENTER), capture.frameKinds)
        assertEquals(mapOf("k" to "v"), capture.additionalFields)
        assertNull(capture.depth)
    }

    // =========================================================================
    // Capture context
    // =========================================================================

    private val sdk = CaptureContext.SdkInfo("x", "1", "android", "16", "Pixel 9")

    @Test
    fun `the capture context is compact JSON with sorted snake_case keys and no nulls`() {
        val context = CaptureContext(
            sdk, "native-android", 1,
            document = CaptureContext.DocumentCaptureInfo("back_wide", autoCaptured = true),
            chip = CaptureContext.ChipReadInfo("pace", "mrz", accessKeyFromPhoto = true, dataGroups = listOf(1, 2, 14))
        )
        assertEquals(
            """{"chip":{"access_key":"mrz","access_key_from_photo":true,"access_protocol":"pace","active_authentication":"not_performed","chip_authentication":"not_performed","data_groups":[1,2,14]},""" +
                """"document":{"auto_captured":true,"camera":"back_wide"},"pipeline":"native-android","pipeline_version":1,""" +
                """"sdk":{"device_model":"Pixel 9","name":"x","os_version":"16","platform":"android","version":"1"}}""",
            context.encodedJson()
        )
    }

    /** Only the derived verdict, counts and pass rates are sent: no facial measurement. */
    @Test
    fun `the capture context sends only the derived depth result`() {
        val depth = LivenessDepthEvidence("tof", LivenessDepthEvidence.Verdict.LIVE, 10, 9, 0.9, 1.0, 0.8)
        val context = CaptureContext(sdk, "native-android", 1, face = CaptureContext.FaceCaptureInfo("front_wide", "e", 1, depth))
        val face = Json.parseToJsonElement(context.encodedJson()).jsonObject["face"]!!.jsonObject
        val sent = face["depth"]!!.jsonObject
        assertEquals(setOf("sensor", "verdict", "frames_analyzed", "frames_with_depth", "relief_pass_rate", "size_pass_rate", "coverage"), sent.keys)
        assertEquals("live", sent["verdict"]?.jsonPrimitive?.content)
    }

    @Test
    fun `the document liveness evidence uses the wire names`() {
        val liveness = DocumentLivenessEvidence(DocumentLivenessEvidence.Verdict.SUSPICIOUS, 24.5, 6, 0.2, 0.7, 0.1, listOf("screen_pattern"))
        val context = CaptureContext(sdk, "native-android", 1, document = CaptureContext.DocumentCaptureInfo("back_wide", false, liveness))
        val sent = Json.parseToJsonElement(context.encodedJson()).jsonObject["document"]!!.jsonObject["liveness"]!!.jsonObject
        assertEquals(
            setOf("verdict", "tilt_range_degrees", "tilt_frames", "optical_variability", "screen_score", "print_score", "reasons"),
            sent.keys
        )
        assertEquals("suspicious", sent["verdict"]?.jsonPrimitive?.content)
    }

    // =========================================================================
    // Document country
    // =========================================================================

    @Test
    fun `reads an alpha-2 code in any case, and UK`() {
        assertEquals(DocumentCountry.SWEDEN, DocumentCountry.fromIsoCode("se"))
        assertEquals(DocumentCountry.NORTH_MACEDONIA, DocumentCountry.fromIsoCode(" MK "))
        assertEquals(DocumentCountry.UNITED_KINGDOM, DocumentCountry.fromIsoCode("UK"))
        assertEquals(DocumentCountry.UNITED_KINGDOM, DocumentCountry.fromIsoCode("GB"))
    }

    @Test
    fun `is null for a country the API does not read`() {
        assertNull(DocumentCountry.fromIsoCode("XX"))
        assertNull(DocumentCountry.fromIsoCode("SWE"))
        assertNull(DocumentCountry.fromIsoCode(""))
    }

    @Test
    fun `every country is a distinct two-letter region with a name`() {
        assertEquals(54, DocumentCountry.entries.size)
        assertEquals(54, DocumentCountry.entries.map { it.value }.toSet().size)
        for (country in DocumentCountry.entries) {
            assertTrue(Regex("^[A-Z]{2}$").matches(country.value), country.value)
            assertTrue(country.displayName(Locale.US) != country.value, "$country has no region name")
        }
        assertEquals("Sweden", DocumentCountry.SWEDEN.displayName(Locale.US))
    }
}
