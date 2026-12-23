package ai.tuteliq

import io.ktor.client.engine.mock.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Request and response shapes checked against a stub of the API.
 * Every value here is invented.
 */
class ApiContractTest {

    private class Stub(private val responseBody: String, private val status: HttpStatusCode = HttpStatusCode.OK) {
        val requests = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()

        val engine = MockEngine { request ->
            requests += request
            bodies += String(request.body.toByteArray())
            respond(responseBody, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        fun client() = Tuteliq("test-api-key-12345", 5_000L, 1, 1L, "https://api.test", engine)

        val last get() = requests.last()
        val lastJson get() = Json.parseToJsonElement(bodies.last()).jsonObject
    }

    // =========================================================================
    // Uploads
    // =========================================================================

    private val imageResponse = """{"overall_risk_score":0.1,"overall_severity":"none"}"""

    @Test
    fun `image upload part carries the image content type`() = runTest {
        val stub = Stub(imageResponse)
        stub.client().analyzeImage(byteArrayOf(1, 2, 3), "photo.png")
        assertTrue(stub.bodies.last().contains("Content-Type: image/png"), stub.bodies.last())
        assertEquals(ContentType.MultiPart.FormData, stub.last.body.contentType?.withoutParameters())
        assertNull(stub.last.headers[HttpHeaders.ContentType], stub.last.headers.toString())
    }

    @Test
    fun `voice upload part carries the audio content type`() = runTest {
        val stub = Stub("""{"overall_risk_score":0.1}""")
        stub.client().analyzeVoice(byteArrayOf(1, 2, 3), "note.mp3")
        assertTrue(stub.bodies.last().contains("Content-Type: audio/mpeg"), stub.bodies.last())
    }

    @Test
    fun `video upload part carries the video content type`() = runTest {
        val stub = Stub("""{"frames_analyzed":1,"safety_findings":[],"overall_risk_score":0.0,"overall_severity":"none"}""")
        stub.client().analyzeVideo(byteArrayOf(1, 2, 3), "clip.mov")
        assertTrue(stub.bodies.last().contains("Content-Type: video/quicktime"), stub.bodies.last())
    }

    // =========================================================================
    // Verification sessions
    // =========================================================================

    @Test
    fun `session status document_required decodes`() = runTest {
        val stub = Stub("""{"session_id":"sess_1","status":"document_required","chip_policy":"required","created_at":1763380000000,"expires_at":1763380900000}""")
        val result = stub.client().getVerificationSession("sess_1")
        assertEquals(VerificationSessionStatus.DOCUMENT_REQUIRED, result.status)
    }

    @Test
    fun `an unknown session status decodes instead of throwing`() = runTest {
        val stub = Stub("""{"session_id":"sess_1","status":"some_future_state"}""")
        val result = stub.client().getVerificationSession("sess_1")
        assertEquals(VerificationSessionStatus.UNKNOWN, result.status)
    }

    @Test
    fun `cancelVerificationSession accepts the ok body`() = runTest {
        val stub = Stub("""{"ok":true}""")
        val result = stub.client().cancelVerificationSession("sess_1")
        assertTrue(result.ok)
        assertEquals(HttpMethod.Delete, stub.last.method)
        assertEquals("/api/v1/verify/session/sess_1", stub.last.url.encodedPath)
    }

    @Test
    fun `ID_CARD sends national_id`() = runTest {
        val stub = Stub("""{"session_id":"sess_1","mobile_url":"https://verify.example/age/","expires_at":1763380900000,"mode":"age"}""")
        stub.client().createVerificationSession(CreateVerificationSessionInput(VerificationMode.AGE, DocumentType.ID_CARD))
        assertEquals("national_id", stub.lastJson["document_type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `age verification record decodes the fields the API returns`() = runTest {
        val stub = Stub("""{"verification_id":"ver_1","status":"verified","is_minor":false,"face_matched":true,"liveness_valid":true,"failure_reasons":[],"created_at":"2026-11-01T10:00:00.000Z"}""")
        val result = stub.client().getAgeVerification("ver_1")
        assertEquals(true, result.faceMatched)
        assertEquals(true, result.livenessValid)
        assertEquals(emptyList(), result.failureReasons)
    }

    @Test
    fun `identity verification record decodes the fields the API returns`() = runTest {
        val stub = Stub("""{"verification_id":"ver_2","status":"failed","face_matched":false,"face_confidence":0.31,"liveness_valid":true,"failure_reasons":["face_mismatch"],"created_at":"2026-11-01T10:00:00.000Z"}""")
        val result = stub.client().getIdentityVerification("ver_2")
        assertEquals(false, result.faceMatched)
        assertEquals(0.31, result.faceConfidence)
        assertEquals(listOf("face_mismatch"), result.failureReasons)
    }

    @Test
    fun `face match decodes match_score without a distance`() {
        val json = Json { ignoreUnknownKeys = true }
        val match = json.decodeFromString(FaceMatchResult.serializer(), """{"matched":true,"confidence":0.62,"match_score":0.81}""")
        assertEquals(0.81, match.matchScore)
        assertNull(match.distance)
    }

    // =========================================================================
    // Webhooks
    // =========================================================================

    private val webhookRow = """{"id":"wh_1","name":"Moderation","url":"https://hooks.example.com/t","events":["incident.created"],"is_active":true,"failure_count":0,"last_triggered_at":null,"last_error":null,"created_at":"2026-11-01T10:00:00.000Z","updated_at":"2026-11-01T10:00:00.000Z"}"""

    @Test
    fun `listWebhooks decodes is_active`() = runTest {
        val stub = Stub("""{"webhooks":[$webhookRow]}""")
        val result = stub.client().listWebhooks()
        assertTrue(result.webhooks.single().active)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `createWebhook sends a name and no active field`() = runTest {
        val stub = Stub("""{"id":"wh_1","name":"hooks.example.com","url":"https://hooks.example.com/t","secret":"whsec_invented","events":["incident.created"],"is_active":true,"created_at":"2026-11-01T10:00:00.000Z"}""")
        stub.client().createWebhook(CreateWebhookInput("https://hooks.example.com/t", listOf("incident.created")))
        val body = stub.lastJson
        assertEquals("hooks.example.com", body["name"]?.jsonPrimitive?.content)
        assertFalse("active" in body)
    }

    @Test
    fun `createWebhook sends the given name and headers and returns the secret`() = runTest {
        val stub = Stub("""{"id":"wh_1","name":"Moderation","url":"https://hooks.example.com/t","secret":"whsec_invented","events":["incident.created"],"is_active":true,"created_at":"2026-11-01T10:00:00.000Z"}""")
        val result = stub.client().createWebhook(
            CreateWebhookInput("Moderation", "https://hooks.example.com/t", listOf("incident.created"), mapOf("X-Team" to "safety"))
        )
        val body = stub.lastJson
        assertEquals("Moderation", body["name"]?.jsonPrimitive?.content)
        assertEquals("safety", body["headers"]?.jsonObject?.get("X-Team")?.jsonPrimitive?.content)
        assertEquals("whsec_invented", result.secret)
    }

    @Test
    fun `updateWebhook sends is_active with PUT`() = runTest {
        val stub = Stub("""{"id":"wh_1","name":"Moderation","url":"https://hooks.example.com/t","events":["incident.created"],"is_active":false,"updated_at":"2026-11-01T10:00:00.000Z"}""")
        stub.client().updateWebhook("wh_1", UpdateWebhookInput(active = false))
        assertEquals(HttpMethod.Put, stub.last.method)
        assertEquals(false, stub.lastJson["is_active"]?.jsonPrimitive?.boolean)
    }

    @Test
    fun `testWebhook posts the webhook id to the test route`() = runTest {
        val stub = Stub("""{"success":true,"status_code":200,"latency_ms":42}""")
        val result = stub.client().testWebhook("wh_1")
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/webhooks/test", stub.last.url.encodedPath)
        assertEquals("wh_1", stub.lastJson["webhook_id"]?.jsonPrimitive?.content)
        assertEquals(200, result.statusCode)
    }

    @Test
    fun `regenerateWebhookSecret decodes the secret-only body`() = runTest {
        val stub = Stub("""{"secret":"whsec_invented"}""")
        val result = stub.client().regenerateWebhookSecret("wh_1")
        assertEquals("/api/v1/webhooks/wh_1/regenerate-secret", stub.last.url.encodedPath)
        assertEquals("whsec_invented", result.secret)
    }

    // =========================================================================
    // Languages
    // =========================================================================

    @Test
    fun `Language lists the 32 supported codes`() {
        val expected = listOf(
            "en", "es", "pt", "uk", "sv", "no", "da", "fi", "de", "fr", "nl", "pl", "it", "tr", "ro", "el",
            "cs", "hu", "bg", "hr", "sk", "lt", "lv", "et", "sl", "mt", "ga", "zh", "ja", "ko", "ar", "ru"
        )
        assertEquals(expected, Language.all.map { it.code })
    }

    // =========================================================================
    // Session creation
    // =========================================================================

    @Test
    fun `createVerificationSession sends chip policy and auto capture and decodes the response`() = runTest {
        val stub = Stub("""{"session_id":"sess_1","mobile_url":"https://verify.example/age/?session=sess_1","expires_at":1763380900000,"mode":"identity","verification_mode":"full","chip_policy":"instead_of_photo","auto_capture":false,"recommended_image_width":1600}""")
        val session = stub.client().createVerificationSession(
            CreateVerificationSessionInput(VerificationMode.IDENTITY, DocumentType.PASSPORT, ChipPolicy.INSTEAD_OF_PHOTO, autoCapture = false)
        )
        val body = stub.lastJson
        assertEquals("identity", body["mode"]?.jsonPrimitive?.content)
        assertEquals("passport", body["document_type"]?.jsonPrimitive?.content)
        assertEquals("instead_of_photo", body["chip_policy"]?.jsonPrimitive?.content)
        assertEquals(false, body["auto_capture"]?.jsonPrimitive?.boolean)
        assertEquals(1763380900000L, session.expiresAt)
        assertEquals(ChipPolicy.INSTEAD_OF_PHOTO, session.chipPolicy)
        assertEquals(false, session.autoCapture)
        assertEquals(1600, session.recommendedImageWidth)
        assertEquals("https://verify.example/age/?session=sess_1", session.url)
    }

    @Test
    fun `createVerificationSession sends the document country only when set`() = runTest {
        val response = """{"session_id":"sess_1","mobile_url":"https://verify.example/age/?session=sess_1","expires_at":1763380900000,"mode":"age"}"""
        val withCountry = Stub(response)
        withCountry.client().createVerificationSession(
            CreateVerificationSessionInput(VerificationMode.AGE, DocumentType.DRIVERS_LICENSE, documentCountry = DocumentCountry.SWEDEN)
        )
        assertEquals("SE", withCountry.lastJson["document_country"]?.jsonPrimitive?.content)

        val without = Stub(response)
        without.client().createVerificationSession(CreateVerificationSessionInput(VerificationMode.AGE))
        assertFalse("document_country" in without.lastJson)
    }

    @Test
    fun `createVerificationSession is not retried`() = runTest {
        val stub = Stub("""{"error":{"message":"Internal error"}}""", HttpStatusCode.InternalServerError)
        val client = Tuteliq("test-api-key-12345", 5_000L, 3, 1L, "https://api.test", stub.engine)
        runCatching { client.createVerificationSession(CreateVerificationSessionInput(VerificationMode.AGE)) }
        assertEquals(1, stub.requests.size)
    }

    @Test
    fun `session result decodes the typed outcome`() = runTest {
        val stub = Stub("""{"session_id":"sess_1","status":"completed","mode":"age","verification_mode":"liveness_only","chip_policy":"optional","result":{"status":"verified","age":24,"age_range":{"low":21,"high":27},"is_minor":false,"face_match":null,"liveness":{"valid":true},"failure_reasons":null},"created_at":1763380000000,"expires_at":1763380900000}""")
        val result = stub.client().getVerificationSession("sess_1")
        assertEquals(VerificationCheck.LIVENESS_ONLY, result.verificationMode)
        assertEquals(VerificationStatus.VERIFIED, result.result?.status)
        assertEquals(21.0, result.result?.ageRange?.low)
        assertEquals(true, result.result?.liveness?.valid)
    }

    @Test
    fun `getVerification and getVerificationConfig use the right routes`() = runTest {
        val stub = Stub("""{"verification_id":"ver_1","status":"needs_review","age":null,"is_minor":null,"face_matched":null,"face_confidence":null,"liveness_valid":true,"failure_reasons":[],"created_at":"2026-11-01T10:00:00.000Z"}""")
        val record = stub.client().getVerification("ver_1")
        assertEquals("/api/v1/verify/ver_1", stub.last.url.encodedPath)
        assertEquals(VerificationStatus.NEEDS_REVIEW, record.status)

        val config = Stub("""{"mode":"liveness_only","age_threshold":18,"country":"DE"}""")
        val result = config.client().getVerificationConfig(country = "DE")
        assertEquals("/api/v1/verify/age/config", config.last.url.encodedPath)
        assertEquals("DE", config.last.url.parameters["country"])
        assertEquals(VerificationCheck.LIVENESS_ONLY, result.mode)
    }

    // =========================================================================
    // Document analysis
    // =========================================================================

    @Test
    fun `analyzeDocument uploads a typed PDF part with its options`() = runTest {
        val stub = Stub("""{"document_hash":"ab12","total_pages":2,"pages_analyzed":2,"extraction_summary":{"text_layer_pages":2,"ocr_pages":0,"failed_pages":0,"average_ocr_confidence":0},"page_results":[{"page_number":1,"text_preview":"Invented page","extraction_method":"text_layer","results":[{"endpoint":"unsafe","detected":false,"severity":0,"confidence":0.9,"risk_score":0,"level":"none","categories":[],"evidence":[],"recommended_action":"none","rationale":"Nothing found."}],"page_risk_score":0,"page_severity":"none"}],"overall_risk_score":0,"overall_severity":"none","detected_endpoints":[],"flagged_pages":[],"credits_used":4,"processing_time_ms":812}""")
        val result = stub.client().analyzeDocument(
            AnalyzeDocumentInput(byteArrayOf(37, 80, 68, 70), "report.pdf", endpoints = listOf("unsafe", "grooming"), splitBySender = true)
        )
        val body = stub.bodies.last()
        assertEquals("/api/v1/safety/document", stub.last.url.encodedPath)
        assertTrue(body.contains("Content-Type: application/pdf"), body)
        assertTrue(body.contains("[\"unsafe\",\"grooming\"]"), body)
        assertTrue(body.contains("name=split_by_sender"), body)
        assertEquals(2, result.totalPages)
        assertEquals("unsafe", result.pageResults.single().results.single().endpoint)
    }

    // =========================================================================
    // Incidents
    // =========================================================================

    @Test
    fun `listIncidents sends encoded filters and decodes the page`() = runTest {
        val stub = Stub("""{"incidents":[{"id":"inc_1","risk_category":"grooming","risk_level":"high","confidence_score":0.9,"detected_patterns":[],"recommended_actions":[],"platform":"chat","language":"en","source":"text","file_id":null,"status":"new","policy_action":null,"recommended_status":null,"external_id":null,"customer_id":null,"created_at":"2026-11-01T10:00:00.000Z"}],"next_cursor":"cur_2","total_returned":1}""")
        val result = stub.client().listIncidents(
            ListIncidentsInput(category = "grooming", from = "2026-11-01T00:00:00+01:00", limit = 10, includeSummary = true)
        )
        val url = stub.last.url
        assertEquals("/api/v1/incidents", url.encodedPath)
        assertEquals("grooming", url.parameters["category"])
        assertEquals("2026-11-01T00:00:00+01:00", url.parameters["from"])
        assertEquals("10", url.parameters["limit"])
        assertEquals("true", url.parameters["include_summary"])
        assertEquals("cur_2", result.nextCursor)
        assertEquals("high", result.incidents.single().riskLevel)
    }

    @Test
    fun `incident detail, overview and trends use the right routes`() = runTest {
        val detail = Stub("""{"id":"inc_1","risk_category":"bullying","risk_level":"low","status":"reviewed","summary":"Invented summary","message_analysis":[{"message_index":0,"risk_score":0.2,"flags":[]}]}""")
        assertEquals("bullying", detail.client().getIncident("inc_1").riskCategory)
        assertEquals("/api/v1/incidents/inc_1", detail.last.url.encodedPath)

        val overview = Stub("""{"timeframe":{"from":"2026-10-01T00:00:00.000Z","to":"2026-11-01T00:00:00.000Z"},"total_incidents":3,"requires_review_count":1,"last_24h_count":0,"last_7d_count":1,"last_30d_count":3,"counts_by_category":{"bullying":3},"counts_by_severity":{"low":3},"counts_by_source":{"text":3},"counts_by_status":{"new":1},"top_platforms":[{"platform":"chat","count":3}]}""")
        assertEquals(3, overview.client().getIncidentsOverview(from = "2026-10-01").totalIncidents)
        assertEquals("/api/v1/incidents/overview", overview.last.url.encodedPath)

        val trends = Stub("""{"bucket_size":"week","timeframe":{"from":"2026-10-01T00:00:00.000Z","to":"2026-11-01T00:00:00.000Z"},"series":[{"bucket_start":"2026-10-06T00:00:00.000Z","total":2,"by_severity":{"low":2}}]}""")
        assertEquals(2, trends.client().getIncidentTrends(IncidentTrendBucket.WEEK).series.single().total)
        assertEquals("week", trends.last.url.parameters["bucket"])
    }

    @Test
    fun `reviewIncident and batchReviewIncidents send the review`() = runTest {
        val single = Stub("""{"incident_id":"inc_1","original":{"risk_category":"bullying","risk_level":"high"},"revised":{"risk_category":"bullying","risk_level":"low"},"audit_receipt":null}""")
        val result = single.client().reviewIncident(
            "inc_1", ReviewIncidentInput(ModeratorAction.DOWNGRADE, ModeratorReasonCode.INSUFFICIENT_SEVERITY, "mod_7", newRiskLevel = "low")
        )
        assertEquals("/api/v1/incidents/inc_1/review", single.last.url.encodedPath)
        assertEquals("downgrade", single.lastJson["action"]?.jsonPrimitive?.content)
        assertEquals("insufficient_severity", single.lastJson["reason_code"]?.jsonPrimitive?.content)
        assertEquals("mod_7", single.lastJson["moderator_external_id"]?.jsonPrimitive?.content)
        assertEquals("low", result.revised?.riskLevel)

        val batch = Stub("""{"total":2,"succeeded":1,"failed":1,"results":[{"incident_id":"inc_1","ok":true},{"incident_id":"inc_2","ok":false,"error":"not found"}]}""")
        val batchResult = batch.client().batchReviewIncidents(
            BatchReviewIncidentsInput(listOf("inc_1", "inc_2"), ModeratorAction.DISMISS, ModeratorReasonCode.FALSE_POSITIVE, "mod_7")
        )
        assertEquals("/api/v1/incidents/batch-review", batch.last.url.encodedPath)
        assertEquals(2, batch.lastJson["incident_ids"]?.jsonArray?.size)
        assertEquals(1, batchResult.failed)
    }

    @Test
    fun `reclassify without a new category is refused before any request`() = runTest {
        val stub = Stub("{}")
        val error = runCatching {
            stub.client().reviewIncident("inc_1", ReviewIncidentInput(ModeratorAction.RECLASSIFY, ModeratorReasonCode.INCORRECT_CATEGORY, "mod_7"))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(0, stub.requests.size)
    }

    // =========================================================================
    // Other endpoints
    // =========================================================================

    @Test
    fun `detectNickname sends the name and context`() = runTest {
        val stub = Stub("""{"signal":"none","categories":[],"parts":[{"text":"Star","reading":"ordinary","category":null}],"rationale":"An ordinary name.","recommendation":"allow","recommendation_detail":"Nothing to do.","confidence":0.95,"language":"en","strictness":"balanced","reading_complete":true,"credits_used":1}""")
        val result = stub.client().detectNickname(DetectNicknameInput("Star", NicknameStrictness.STRICT, conversationType = "gaming_chat"))
        assertEquals("/api/v1/safety/nickname", stub.last.url.encodedPath)
        assertEquals("strict", stub.lastJson["strictness"]?.jsonPrimitive?.content)
        assertEquals("gaming_chat", stub.lastJson["context"]?.jsonObject?.get("conversation_type")?.jsonPrimitive?.content)
        assertEquals("allow", result.recommendation)
    }

    @Test
    fun `synthetic text and media use their routes`() = runTest {
        val text = Stub("""{"endpoint":"synthetic-content","detected":false,"severity":0,"level":"none","classification":"unknown","confidence":0.5,"risk_score":0,"categories":[],"recommended_action":"none","rationale":"Invented."}""")
        val result = text.client().detectSyntheticText(DetectSyntheticTextInput("Invented sample text", supportThreshold = "high"))
        assertEquals("/api/v1/safety/synthetic-content", text.last.url.encodedPath)
        assertEquals("high", text.lastJson["options"]?.jsonObject?.get("support_threshold")?.jsonPrimitive?.content)
        assertEquals("unknown", result.classification)

        val image = Stub("""{"detected":false,"classification":"confirmed_authentic","input_type":"image","semantic_analysis":{"is_likely_synthetic":false}}""")
        image.client().detectSyntheticImage(DetectSyntheticMediaInput(byteArrayOf(1), "a.webp"))
        assertEquals("/api/v1/safety/synthetic-content/image", image.last.url.encodedPath)
        assertTrue(image.bodies.last().contains("Content-Type: image/webp"))

        val video = Stub("""{"detected":false,"input_type":"video"}""")
        video.client().detectSyntheticVideo(DetectSyntheticMediaInput(byteArrayOf(1), "a.mp4", maxFrames = 8))
        assertEquals("/api/v1/safety/synthetic-content/video", video.last.url.encodedPath)
        assertTrue(video.bodies.last().contains("name=max_frames"))

        val audio = Stub("""{"detected":false,"input_type":"audio"}""")
        audio.client().detectSyntheticAudio(DetectSyntheticMediaInput(byteArrayOf(1), "a.wav"))
        assertEquals("/api/v1/safety/synthetic-content/audio", audio.last.url.encodedPath)
        assertTrue(audio.bodies.last().contains("Content-Type: audio/wav"))
    }

    private val detectionResponse = """{"endpoint":"x","detected":false,"severity":0,"confidence":0.9,"risk_score":0,"level":"none","categories":[],"recommended_action":"none","rationale":"Invented.","language":"en","language_status":"stable"}"""

    @Test
    fun `distress signals and tfgbv use their routes`() = runTest {
        val distress = Stub(detectionResponse)
        distress.client().detectDistressSignals("Invented message")
        assertEquals("/api/v1/safety/distress-signals", distress.last.url.encodedPath)

        val tfgbv = Stub(detectionResponse)
        tfgbv.client().detectTfgbv("Invented message")
        assertEquals("/api/v1/safety/tfgbv", tfgbv.last.url.encodedPath)
    }

    @Test
    fun `verifyImageMatch sends base64 images and decodes the checks`() = runTest {
        val stub = Stub("""{"schema_version":"1.0","checks_run":["face_match","age"],"face_match":{"matched":true,"similarity":0.6,"match_score":0.74},"age":{"estimated_age":31,"confidence":0.99},"credits_used":3,"processing_ms":420}""")
        val result = stub.client().verifyImageMatch(
            VerifyImageMatchInput(byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6), listOf(ImageMatchCheck.FACE_MATCH, ImageMatchCheck.AGE))
        )
        assertEquals("/api/v1/verify-image-match", stub.last.url.encodedPath)
        assertEquals("AQID", stub.lastJson["image"]?.jsonPrimitive?.content)
        assertEquals("BAUG", stub.lastJson["reference_image"]?.jsonPrimitive?.content)
        assertEquals(0.74, result.faceMatch?.matchScore)
    }

    @Test
    fun `usage summary and quota decode`() = runTest {
        val summary = Stub("""{"apiKeyId":"key_1","tier":"pro","date":"2026-11-17","usage":{"totalRequests":12,"successRequests":11,"errorRequests":1},"quota":{"requestsPerMinute":120,"requestsPerMonth":-1,"requestsPerDay":-1,"remainingToday":-1}}""")
        val s = summary.client().getUsageSummary("2026-11-17")
        assertEquals("/api/v1/usage/summary", summary.last.url.encodedPath)
        assertEquals("2026-11-17", summary.last.url.parameters["date"])
        assertEquals(12, s.usage.totalRequests)
        assertEquals(-1, s.quota.requestsPerMonth)

        val quota = Stub("""{"apiKeyId":"key_1","tier":"pro","resetsInSeconds":30,"limits":{"requestsPerMinute":120,"requestsPerMonth":-1,"requestsPerDay":-1},"current":{"requestsThisMinute":3,"requestsToday":12},"remaining":{"requestsThisMinute":117,"requestsToday":-1}}""")
        val q = quota.client().getUsageQuota()
        assertEquals("/api/v1/usage/quota", quota.last.url.encodedPath)
        assertEquals(117, q.remaining.requestsThisMinute)
    }

    @Test
    @Suppress("DEPRECATION")
    fun `getQuota still calls the quota route`() = runTest {
        val stub = Stub("""{"tier":"pro","remaining":{"requestsThisMinute":5,"requestsToday":-1}}""")
        assertEquals(5, stub.client().getQuota().remaining.requestsThisMinute)
        assertEquals("/api/v1/usage/quota", stub.last.url.encodedPath)
    }

    @Test
    fun `redact sends text or messages`() = runTest {
        val stub = Stub("""{"messages":["Hi [NAME_1]","Bye [NAME_1]"],"counts":{"name":2},"entities_total":2,"mode":"precise","strict_anonymisation":false,"model_applied":true,"credits_used":1}""")
        val result = stub.client().redact(RedactInput(messages = listOf("Hi Alex", "Bye Alex"), mode = RedactMode.PRECISE))
        assertEquals("/api/v1/privacy/redact", stub.last.url.encodedPath)
        assertEquals(2, stub.lastJson["messages"]?.jsonArray?.size)
        assertFalse("text" in stub.lastJson)
        assertEquals("precise", stub.lastJson["mode"]?.jsonPrimitive?.content)
        assertEquals(2, result.counts["name"])
    }

    @Test
    fun `RedactInput needs exactly one of text or messages`() {
        assertTrue(runCatching { RedactInput() }.isFailure)
        assertTrue(runCatching { RedactInput(text = "a", messages = listOf("b")) }.isFailure)
    }

    // =========================================================================
    // Policy
    // =========================================================================

    @Test
    fun `getPolicy and setPolicy use the policy route`() = runTest {
        val get = Stub("""{"success":true,"config":{"bullying":{"enabled":true}}}""")
        val policy = get.client().getPolicy()
        assertEquals(HttpMethod.Get, get.last.method)
        assertEquals("/api/v1/policy", get.last.url.encodedPath)
        assertTrue(policy.success)
        assertEquals(true, policy.config?.get("bullying")?.jsonObject?.get("enabled")?.jsonPrimitive?.boolean)

        val set = Stub("""{"success":true,"config":{"bullying":{"minRiskScoreToFlag":0.5}},"message":"Policy updated"}""")
        val updated = set.client().setPolicy(mapOf("bullying" to mapOf("minRiskScoreToFlag" to 0.5)))
        assertEquals(HttpMethod.Put, set.last.method)
        assertEquals("/api/v1/policy", set.last.url.encodedPath)
        assertEquals(0.5, set.lastJson["config"]?.jsonObject?.get("bullying")?.jsonObject?.get("minRiskScoreToFlag")?.jsonPrimitive?.double)
        assertEquals("Policy updated", updated.message)
    }

    // =========================================================================
    // Policy automation rules
    // =========================================================================

    private val ruleJson = """{"id":"rule_1","name":"Escalate critical grooming","enabled":true,"endpoints":["grooming"],"conditions":{"min_severity":"critical","min_risk_score":0.8},"action":{"type":"escalate","escalate_to":"safety-team","override_severity":"high"},"priority":1,"created_at":"2026-11-01T10:00:00.000Z","updated_at":"2026-11-01T10:00:00.000Z"}"""

    @Test
    fun `listPolicyRules decodes the rules`() = runTest {
        val stub = Stub("""{"success":true,"rules":[$ruleJson]}""")
        val rule = stub.client().listPolicyRules().rules.single()
        assertEquals(HttpMethod.Get, stub.last.method)
        assertEquals("/api/v1/policy/automation", stub.last.url.encodedPath)
        assertEquals(RuleSeverity.CRITICAL, rule.conditions.minSeverity)
        assertEquals(0.8, rule.conditions.minRiskScore)
        assertEquals(RuleActionType.ESCALATE, rule.action.type)
        assertEquals("safety-team", rule.action.escalateTo)
        assertEquals(RuleSeverity.HIGH, rule.action.overrideSeverity)
        assertEquals(1, rule.priority)
    }

    @Test
    fun `createPolicyRule sends every required field in snake case`() = runTest {
        val stub = Stub("""{"success":true,"rule":$ruleJson}""")
        val result = stub.client().createPolicyRule(
            CreatePolicyRuleInput(
                name = "Escalate critical grooming",
                endpoints = listOf("grooming"),
                conditions = PolicyRuleConditions(minSeverity = RuleSeverity.CRITICAL, ageGroups = listOf("13-17")),
                action = PolicyRuleAction(RuleActionType.LOG_ONLY, notifyChannel = "email")
            )
        )
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/policy/automation", stub.last.url.encodedPath)
        val body = stub.lastJson
        assertEquals(setOf("name", "enabled", "endpoints", "conditions", "action", "priority"), body.keys)
        assertEquals(true, body["enabled"]?.jsonPrimitive?.boolean)
        assertEquals(0, body["priority"]?.jsonPrimitive?.int)
        assertEquals("critical", body["conditions"]?.jsonObject?.get("min_severity")?.jsonPrimitive?.content)
        assertEquals("13-17", body["conditions"]?.jsonObject?.get("age_groups")?.jsonArray?.single()?.jsonPrimitive?.content)
        assertFalse("min_risk_score" in body["conditions"]!!.jsonObject)
        assertEquals("log_only", body["action"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals("email", body["action"]?.jsonObject?.get("notify_channel")?.jsonPrimitive?.content)
        assertEquals(setOf("type", "notify_channel"), body["action"]?.jsonObject?.keys)
        assertEquals("rule_1", result.rule.id)
    }

    @Test
    fun `getPolicyRule, updatePolicyRule and deletePolicyRule use the rule path`() = runTest {
        val get = Stub("""{"success":true,"rule":$ruleJson}""")
        assertEquals("rule_1", get.client().getPolicyRule("rule_1").rule.id)
        assertEquals(HttpMethod.Get, get.last.method)
        assertEquals("/api/v1/policy/automation/rule_1", get.last.url.encodedPath)

        val update = Stub("""{"success":true,"rule":$ruleJson}""")
        update.client().updatePolicyRule("rule_1", UpdatePolicyRuleInput(enabled = false, priority = 3))
        assertEquals(HttpMethod.Put, update.last.method)
        assertEquals("/api/v1/policy/automation/rule_1", update.last.url.encodedPath)
        assertEquals(setOf("enabled", "priority"), update.lastJson.keys)
        assertEquals(false, update.lastJson["enabled"]?.jsonPrimitive?.boolean)

        val delete = Stub("""{"success":true,"message":"Rule deleted"}""")
        val deleted = delete.client().deletePolicyRule("rule_1")
        assertEquals(HttpMethod.Delete, delete.last.method)
        assertEquals("/api/v1/policy/automation/rule_1", delete.last.url.encodedPath)
        assertTrue(deleted.success)
        assertEquals("Rule deleted", deleted.message)
    }

    @Test
    fun `evaluatePolicyRules sends the hypothetical result and decodes the evaluation`() = runTest {
        val stub = Stub("""{"success":true,"evaluation":{"rules_evaluated":2,"rules_matched":[{"rule_id":"rule_1","rule_name":"Escalate","action":"escalate","priority":1}],"policy_action":"escalate","policy_message":"Escalated","applied_rule":"rule_1"}}""")
        val result = stub.client().evaluatePolicyRules(
            EvaluatePolicyRulesInput("grooming", 0.92, RuleSeverity.CRITICAL, listOf("isolation"), ageGroup = "13-17")
        )
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/policy/automation/evaluate", stub.last.url.encodedPath)
        assertEquals(0.92, stub.lastJson["risk_score"]?.jsonPrimitive?.double)
        assertEquals("critical", stub.lastJson["severity"]?.jsonPrimitive?.content)
        assertEquals("13-17", stub.lastJson["age_group"]?.jsonPrimitive?.content)
        assertEquals(PolicyAction.ESCALATE, result.evaluation.policyAction)
        assertEquals(RuleActionType.ESCALATE, result.evaluation.rulesMatched.single().action)
        assertEquals("rule_1", result.evaluation.appliedRule)
    }

    @Test
    fun `policy enums decode allow and fall back to UNKNOWN`() = runTest {
        val stub = Stub("""{"success":true,"evaluation":{"rules_evaluated":1,"rules_matched":[{"rule_id":"r","action":"quarantine","priority":0}],"policy_action":"allow"}}""")
        val evaluation = stub.client().evaluatePolicyRules(EvaluatePolicyRulesInput("bullying", 0.1, RuleSeverity.LOW)).evaluation
        assertEquals(PolicyAction.ALLOW, evaluation.policyAction)
        assertEquals(RuleActionType.UNKNOWN, evaluation.rulesMatched.single().action)

        val rule = Json.decodeFromString(PolicyRule.serializer(), """{"id":"r","name":"n","conditions":{"min_severity":"extreme"},"action":{"type":"flag","override_severity":"extreme"}}""")
        assertEquals(RuleSeverity.UNKNOWN, rule.conditions.minSeverity)
        assertEquals(RuleSeverity.UNKNOWN, rule.action.overrideSeverity)
    }

    // =========================================================================
    // Detection settings
    // =========================================================================

    @Test
    fun `getDetectionSettings decodes the settings`() = runTest {
        val stub = Stub("""{"disabled_endpoints":["grooming"],"default_context":{"age_group":"13-17","platform":"chat","country":"SE"},"default_conversation_type":"gaming_chat","default_flag_profanity":false,"default_flag_risk_terms":true,"merge_incidents_by_external_id":true,"available_endpoints":["bullying","grooming"],"updated_at":"2026-11-01T10:00:00.000Z"}""")
        val settings = stub.client().getDetectionSettings()
        assertEquals(HttpMethod.Get, stub.last.method)
        assertEquals("/api/v1/settings/detection", stub.last.url.encodedPath)
        assertNull(settings.enabledEndpoints)
        assertEquals(listOf("grooming"), settings.disabledEndpoints)
        assertEquals("SE", settings.defaultContext?.country)
        assertEquals("gaming_chat", settings.defaultConversationType)
        assertEquals(true, settings.defaultFlagRiskTerms)
        assertEquals(true, settings.mergeIncidentsByExternalId)
        assertEquals(2, settings.availableEndpoints.size)
    }

    @Test
    fun `updateDetectionSettings sends only the fields set`() = runTest {
        val stub = Stub("""{"success":true,"settings":{"enabled_endpoints":["unsafe"]},"message":"Detection settings updated."}""")
        val result = stub.client().updateDetectionSettings(
            UpdateDetectionSettingsInput(
                enabledEndpoints = listOf("unsafe"),
                defaultContext = DetectionDefaultContext(ageGroup = "adult"),
                defaultConversationType = "gaming_chat",
                mergeIncidentsByExternalId = false
            )
        )
        assertEquals(HttpMethod.Put, stub.last.method)
        assertEquals("/api/v1/settings/detection", stub.last.url.encodedPath)
        assertEquals(setOf("enabled_endpoints", "default_context", "default_conversation_type", "merge_incidents_by_external_id"), stub.lastJson.keys)
        assertEquals(setOf("age_group"), stub.lastJson["default_context"]?.jsonObject?.keys)
        assertEquals(false, stub.lastJson["merge_incidents_by_external_id"]?.jsonPrimitive?.boolean)
        assertTrue(result.success)
        assertTrue(result.settings!!.containsKey("enabled_endpoints"))
    }

    @Test
    fun `enabled and disabled endpoints together are refused`() {
        assertTrue(runCatching {
            UpdateDetectionSettingsInput(enabledEndpoints = listOf("unsafe"), disabledEndpoints = listOf("grooming"))
        }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `resetDetectionSettings uses DELETE`() = runTest {
        val stub = Stub("""{"success":true,"message":"Detection settings reset."}""")
        val result = stub.client().resetDetectionSettings()
        assertEquals(HttpMethod.Delete, stub.last.method)
        assertEquals("/api/v1/settings/detection", stub.last.url.encodedPath)
        assertTrue(result.success)
    }

    // =========================================================================
    // Threat intelligence
    // =========================================================================

    @Test
    fun `getIntelligenceTrends sends the filters and decodes the trends`() = runTest {
        val stub = Stub("""{"period":{"start":"2026-10-01T00:00:00.000Z","end":"2026-11-01T00:00:00.000Z"},"total_signals":40,"trends_by_endpoint":[{"endpoint":"grooming","count":40}],"trends_by_category":[],"trends_by_age_group":[],"trends_by_platform":[],"emerging_threats":[],"geographic_trends":[]}""")
        val result = stub.client().getIntelligenceTrends(days = 14, endpoint = "grooming", ageGroup = "13_17", platform = "chat")
        val url = stub.last.url
        assertEquals(HttpMethod.Get, stub.last.method)
        assertEquals("/api/v1/intelligence/trends", url.encodedPath)
        assertEquals("14", url.parameters["days"])
        assertEquals("grooming", url.parameters["endpoint"])
        assertEquals("13_17", url.parameters["age_group"])
        assertEquals("chat", url.parameters["platform"])
        assertEquals(40, result.totalSignals)
        assertEquals("2026-10-01T00:00:00.000Z", result.period?.start)
        assertEquals("grooming", result.trendsByEndpoint.single()["endpoint"]?.jsonPrimitive?.content)
    }

    @Test
    fun `getIntelligenceTrends without filters sends no query`() = runTest {
        val stub = Stub("""{"total_signals":0}""")
        stub.client().getIntelligenceTrends()
        assertEquals("", stub.last.url.encodedQuery)
    }

    @Test
    fun `emerging threats, weekly digest and risk trends use their routes`() = runTest {
        val emerging = Stub("""{"period_days":7,"emerging_threats":[{"category":"sextortion","change_pct":80}]}""")
        val threats = emerging.client().getEmergingThreats(days = 7)
        assertEquals("/api/v1/intelligence/emerging", emerging.last.url.encodedPath)
        assertEquals("7", emerging.last.url.parameters["days"])
        assertEquals(7, threats.periodDays)
        assertEquals(1, threats.emergingThreats.size)

        val digest = Stub("""{"generated_at":"2026-11-08T00:00:00.000Z","period":{"start":"2026-11-01T00:00:00.000Z","end":"2026-11-08T00:00:00.000Z"},"summary":"Invented summary.","total_signals":12,"top_endpoints":[],"top_categories":[],"emerging_threats":[],"notable_changes":["Invented change"]}""")
        val weekly = digest.client().getWeeklyDigest()
        assertEquals("/api/v1/intelligence/weekly-digest", digest.last.url.encodedPath)
        assertEquals("Invented summary.", weekly.summary)
        assertEquals(listOf("Invented change"), weekly.notableChanges)

        val risk = Stub("""{"success":true,"trends":{"days":30,"total":5}}""")
        val trends = risk.client().getRiskTrends(days = 30)
        assertEquals("/api/v1/safety/risk-trends", risk.last.url.encodedPath)
        assertEquals("30", risk.last.url.parameters["days"])
        assertEquals(5, trends.trends["total"]?.jsonPrimitive?.int)
    }

    // =========================================================================
    // Batch analysis
    // =========================================================================

    @Test
    fun `batchAnalyze sends each item type with its data`() = runTest {
        val stub = Stub("""{"results":[],"summary":{"total":0,"successful":0,"failed":0,"processingTimeMs":1,"total_credits_used":0}}""")
        stub.client().batchAnalyze(
            BatchAnalyzeInput(
                listOf(
                    BatchItem.Bullying("b1", "Invented text", AnalysisContext(ageGroup = "13-17")),
                    BatchItem.Grooming("g1", listOf(GroomingMessage(MessageRole.ADULT, "Invented message")), childAge = 12),
                    BatchItem.Unsafe("u1", "Invented text"),
                    BatchItem.Emotions("e1", listOf(EmotionMessage("user", "Invented message"))),
                    BatchItem.Text("t1", BatchTextType.ROMANCE_SCAM, "Invented text", AnalysisContext(platform = "chat"))
                ),
                parallel = false
            )
        )
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/batch/analyze", stub.last.url.encodedPath)
        assertEquals(false, stub.lastJson["parallel"]?.jsonPrimitive?.boolean)
        val items = stub.lastJson["items"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("bullying", "grooming", "unsafe", "emotions", "romance_scam"), items.map { it["type"]?.jsonPrimitive?.content })
        assertEquals(listOf("b1", "g1", "u1", "e1", "t1"), items.map { it["id"]?.jsonPrimitive?.content })

        val bullying = items[0]["data"]!!.jsonObject
        assertEquals("Invented text", bullying["text"]?.jsonPrimitive?.content)
        assertEquals("13-17", bullying["context"]?.jsonObject?.get("age_group")?.jsonPrimitive?.content)
        assertEquals("Kotlin SDK", bullying["context"]?.jsonObject?.get("platform")?.jsonPrimitive?.content)

        val grooming = items[1]["data"]!!.jsonObject
        val message = grooming["messages"]!!.jsonArray.single().jsonObject
        assertEquals("adult", message["sender_role"]?.jsonPrimitive?.content)
        assertEquals("Invented message", message["text"]?.jsonPrimitive?.content)
        assertEquals(12, grooming["context"]?.jsonObject?.get("child_age")?.jsonPrimitive?.int)

        val emotions = items[3]["data"]!!.jsonObject
        assertEquals("user", emotions["messages"]!!.jsonArray.single().jsonObject["sender"]?.jsonPrimitive?.content)

        val text = items[4]["data"]!!.jsonObject
        assertEquals("chat - Kotlin SDK", text["context"]?.jsonObject?.get("platform")?.jsonPrimitive?.content)
    }

    @Test
    fun `batchAnalyze decodes results and typed item results`() = runTest {
        val stub = Stub("""{"results":[{"id":"b1","type":"bullying","success":true,"result":{"is_bullying":false,"severity":"low","bullying_type":[],"confidence":0.9,"rationale":"Invented.","recommended_action":"none","risk_score":0.1},"credits_used":1},{"id":"x1","type":"future_type","success":false,"error":"Invented failure","error_code":"ANALYSIS_6009"}],"summary":{"total":2,"successful":1,"failed":1,"processingTimeMs":250,"total_credits_used":1}}""")
        val result = stub.client().batchAnalyze(BatchAnalyzeInput(listOf(BatchItem.Bullying("b1", "Invented text"))))
        val ok = result.results[0]
        assertEquals(BatchAnalysisType.BULLYING, ok.type)
        assertEquals(1, ok.creditsUsed)
        assertEquals(false, ok.decodeResult(BullyingResult.serializer())?.isBullying)
        val failed = result.results[1]
        assertEquals(BatchAnalysisType.UNKNOWN, failed.type)
        assertEquals("ANALYSIS_6009", failed.errorCode)
        assertNull(failed.decodeResult(BullyingResult.serializer()))
        assertEquals(250, result.summary.processingTimeMs)
        assertEquals(1, result.summary.totalCreditsUsed)
    }

    @Test
    fun `batchAnalyze refuses an empty or oversized batch before any request`() = runTest {
        val stub = Stub("{}")
        assertTrue(runCatching { stub.client().batchAnalyze(BatchAnalyzeInput(emptyList())) }.exceptionOrNull() is IllegalArgumentException)
        val tooMany = (1..51).map { BatchItem.Unsafe("u$it", "Invented text") }
        assertTrue(runCatching { stub.client().batchAnalyze(BatchAnalyzeInput(tooMany)) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, stub.requests.size)
    }

    // =========================================================================
    // Encryption keys
    // =========================================================================

    private val keyJson = """{"algorithm":"RSA-OAEP-4096","public_key_pem":"-----BEGIN PUBLIC KEY-----\nINVENTED\n-----END PUBLIC KEY-----","key_fingerprint":"ab12","registered_at":"2026-11-01T10:00:00.000Z","rotated_from":"cd34"}"""

    @Test
    fun `registerEncryptionKey sends the algorithm and key`() = runTest {
        val stub = Stub(keyJson)
        val key = stub.client().registerEncryptionKey(
            RegisterEncryptionKeyInput(CustomerKeyAlgorithm.RSA_OAEP_4096, "-----BEGIN PUBLIC KEY-----\nINVENTED\n-----END PUBLIC KEY-----")
        )
        assertEquals(HttpMethod.Post, stub.last.method)
        assertEquals("/api/v1/account/encryption-key", stub.last.url.encodedPath)
        assertEquals("RSA-OAEP-4096", stub.lastJson["algorithm"]?.jsonPrimitive?.content)
        assertTrue(stub.lastJson["public_key_pem"]!!.jsonPrimitive.content.startsWith("-----BEGIN PUBLIC KEY-----"))
        assertEquals(CustomerKeyAlgorithm.RSA_OAEP_4096, key.algorithm)
        assertEquals("ab12", key.keyFingerprint)
        assertEquals("cd34", key.rotatedFrom)
    }

    @Test
    fun `getEncryptionKey returns the key, or null when none is registered`() = runTest {
        val found = Stub(keyJson)
        assertEquals("ab12", found.client().getEncryptionKey()?.keyFingerprint)
        assertEquals(HttpMethod.Get, found.last.method)
        assertEquals("/api/v1/account/encryption-key", found.last.url.encodedPath)

        val missing = Stub("""{"error":{"code":"RESOURCE_NOT_FOUND","message":"No customer encryption key registered"}}""", HttpStatusCode.NotFound)
        assertNull(missing.client().getEncryptionKey())
    }

    @Test
    fun `revokeEncryptionKey uses DELETE`() = runTest {
        val stub = Stub("""{"ok":true}""")
        assertTrue(stub.client().revokeEncryptionKey().ok)
        assertEquals(HttpMethod.Delete, stub.last.method)
        assertEquals("/api/v1/account/encryption-key", stub.last.url.encodedPath)
    }

    // =========================================================================
    // Audit receipts
    // =========================================================================

    @Test
    fun `getAuditReceipt decodes the signed receipt`() = runTest {
        val stub = Stub("""{"payload":{"v":1,"request_id":"req_1","timestamp":"2026-11-01T10:00:00.000Z","endpoint":"/incidents/review","decision":"downgrade","deployer":"f00d","retention_class":"limited-risk","external_ref":"ref_1","thresholds_applied":{"flag":0.5},"moderator_review":{"target_request_id":"req_0","target_incident_id":"inc_1","action":"downgrade","reason_code":"insufficient_severity","moderator_external_id":"mod_7","original":{"risk_category":"bullying","risk_level":"high"},"revised":{"risk_category":"bullying","risk_level":"low"}}},"signature":{"algorithm":"HMAC_SHA256","key_id":"kid_1","signature":"c2ln","signed_at":"2026-11-01T10:00:01.000Z"},"canonical":"{}"}""")
        val receipt = stub.client().getAuditReceipt("req_1")
        assertEquals(HttpMethod.Get, stub.last.method)
        assertEquals("/api/v1/audit/receipts/req_1", stub.last.url.encodedPath)
        assertEquals(RetentionClass.LIMITED_RISK, receipt.payload.retentionClass)
        assertEquals("ref_1", receipt.payload.externalRef)
        assertEquals(0.5, receipt.payload.thresholdsApplied?.get("flag"))
        assertEquals(ModeratorAction.DOWNGRADE, receipt.payload.moderatorReview?.action)
        assertEquals(ModeratorReasonCode.INSUFFICIENT_SEVERITY, receipt.payload.moderatorReview?.reasonCode)
        assertEquals("low", receipt.payload.moderatorReview?.revised?.riskLevel)
        assertEquals(ReceiptSignatureAlgorithm.HMAC_SHA256, receipt.signature.algorithm)
        assertEquals("{}", receipt.canonical)
    }

    @Test
    fun `receipt enums fall back to UNKNOWN`() {
        val json = Json { ignoreUnknownKeys = true }
        val receipt = json.decodeFromString(AuditReceipt.serializer(), """{"payload":{"v":2,"request_id":"r","timestamp":"t","endpoint":"e","decision":"d","deployer":"x","retention_class":"future-class","moderator_review":{"target_request_id":"a","target_incident_id":"b","action":"future_action","reason_code":"future_reason"}},"signature":{"algorithm":"FUTURE_ALG","key_id":"k","signature":"s","signed_at":"t"},"canonical":"{}"}""")
        assertEquals(RetentionClass.UNKNOWN, receipt.payload.retentionClass)
        assertEquals(ModeratorAction.UNKNOWN, receipt.payload.moderatorReview?.action)
        assertEquals(ModeratorReasonCode.UNKNOWN, receipt.payload.moderatorReview?.reasonCode)
        assertEquals(ReceiptSignatureAlgorithm.UNKNOWN, receipt.signature.algorithm)
    }

    // =========================================================================
    // Path ids and upload filenames
    // =========================================================================

    @Test
    fun `ids are encoded in every path`() = runTest {
        val id = "a/b c"
        val encoded = "a%2Fb%20c"
        val stub = Stub("""{"ok":true}""")
        val client = stub.client()
        runCatching { client.getVerificationSession(id) }
        runCatching { client.cancelVerificationSession(id) }
        runCatching { client.getAgeVerification(id) }
        runCatching { client.getIdentityVerification(id) }
        runCatching { client.updateWebhook(id, UpdateWebhookInput(name = "n")) }
        runCatching { client.deleteWebhook(id) }
        runCatching { client.regenerateWebhookSecret(id) }
        runCatching { client.getPolicyRule(id) }
        runCatching { client.updatePolicyRule(id, UpdatePolicyRuleInput(name = "n")) }
        runCatching { client.deletePolicyRule(id) }
        runCatching { client.getAuditReceipt(id) }
        runCatching { client.getBreach(id) }
        runCatching { client.updateBreachStatus(id, UpdateBreachInput(BreachStatus.CONTAINED)) }
        assertEquals(13, stub.requests.size)
        stub.requests.forEach { assertTrue(it.url.encodedPath.endsWith(encoded) || it.url.encodedPath.contains("$encoded/"), it.url.encodedPath) }
    }

    @Test
    fun `upload filename is escaped in the part header`() = runTest {
        val stub = Stub(imageResponse)
        stub.client().analyzeImage(byteArrayOf(1, 2, 3), "a\"b\r\nX: y.png")
        val body = stub.bodies.last()
        assertTrue(body.contains("filename=\"a\\\"bX: y.png\""), body)
        assertFalse(body.contains("\nX: y.png"), body)
    }

    // =========================================================================
    // Action plan
    // =========================================================================

    private val actionPlanResponse = """{"steps":["Invented step"],"tone":"calm","resources":[],"urgency":"low"}"""

    @Test
    fun `action plan sends country when set`() = runTest {
        val stub = Stub(actionPlanResponse)
        stub.client().getActionPlan(GetActionPlanInput(situation = "Invented situation", country = "SE"))
        assertEquals("/api/v1/guidance/action-plan", stub.last.url.encodedPath)
        assertEquals("SE", stub.lastJson["country"]?.jsonPrimitive?.content)
    }

    @Test
    fun `action plan omits country when not set`() = runTest {
        val stub = Stub(actionPlanResponse)
        stub.client().getActionPlan(GetActionPlanInput(situation = "Invented situation"))
        assertFalse(stub.lastJson.containsKey("country"), stub.lastJson.toString())
    }

    @Test
    fun `action plan decodes general_guidance`() = runTest {
        val general = Stub("""{"steps":["Invented step"],"tone":"calm","resources":[],"urgency":"low","general_guidance":true}""")
        assertTrue(general.client().getActionPlan(GetActionPlanInput(situation = "Invented situation")).generalGuidance)

        val tailored = Stub(actionPlanResponse)
        assertFalse(tailored.client().getActionPlan(GetActionPlanInput(situation = "Invented situation")).generalGuidance)
    }

    // =========================================================================
    // Grooming: age sources and first contact
    // =========================================================================

    private val groomingResponse = """{"grooming_risk":"none","flags":[],"confidence":0.1,"rationale":"OK","risk_score":0.0,"recommended_action":"none"}"""

    private fun JsonObject.obj(key: String) = this[key]!!.jsonObject
    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content
    private fun JsonObject.firstMessage() = this["messages"]!!.jsonArray.first().jsonObject

    @Test
    fun `grooming sends the age sources and the first contact time`() = runTest {
        val stub = Stub(groomingResponse)
        stub.client().detectGrooming(
            DetectGroomingInput(
                messages = listOf(
                    GroomingMessage(
                        MessageRole.ADULT, "hi",
                        senderAge = 34, senderAgeSource = AgeSource.SELF_DECLARED, timestamp = "2026-12-22T11:00:00Z",
                    ),
                ),
                childAge = 12, childAgeSource = AgeSource.VERIFIED,
                participantAge = 34, participantAgeSource = AgeSource.ESTIMATED,
                firstContact = FirstContact.At("2026-12-22T10:00:00Z"),
            )
        )
        val context = stub.lastJson.obj("context")
        assertEquals("verified", context.text("child_age_source"))
        assertEquals("34", context.text("participant_age"))
        assertEquals("estimated", context.text("participant_age_source"))
        assertEquals("2026-12-22T10:00:00Z", context.text("first_contact_at"))
        assertFalse(context.containsKey("first_contact_elapsed_seconds"), context.toString())
        val message = stub.lastJson.firstMessage()
        assertEquals("34", message.text("sender_age"))
        assertEquals("self_declared", message.text("sender_age_source"))
        assertEquals("2026-12-22T11:00:00Z", message.text("timestamp"))
    }

    @Test
    fun `grooming sends the elapsed time since first contact`() = runTest {
        val stub = Stub(groomingResponse)
        stub.client().detectGrooming(
            DetectGroomingInput(
                messages = listOf(GroomingMessage(MessageRole.ADULT, "hi")),
                firstContact = FirstContact.ElapsedSeconds(86_400.0),
            )
        )
        val context = stub.lastJson.obj("context")
        assertEquals(86_400.0, context["first_contact_elapsed_seconds"]?.jsonPrimitive?.double)
        assertFalse(context.containsKey("first_contact_at"), context.toString())
    }

    @Test
    fun `grooming omits the age sources and times when not set`() = runTest {
        val stub = Stub(groomingResponse)
        stub.client().detectGrooming(
            DetectGroomingInput(messages = listOf(GroomingMessage(MessageRole.ADULT, "hi")), childAge = 12)
        )
        val context = stub.lastJson.obj("context")
        listOf("child_age_source", "participant_age", "participant_age_source", "first_contact_at", "first_contact_elapsed_seconds")
            .forEach { assertFalse(context.containsKey(it), it) }
        assertEquals(setOf("sender_role", "text"), stub.lastJson.firstMessage().keys)
    }

    @Test
    fun `a batch grooming item sends the age sources and the first contact`() = runTest {
        val stub = Stub("""{"results":[],"summary":{"total":0,"successful":0,"failed":0}}""")
        stub.client().batchAnalyze(
            BatchAnalyzeInput(
                listOf(
                    BatchItem.Grooming(
                        "a",
                        listOf(
                            GroomingMessage(
                                MessageRole.ADULT, "hi",
                                senderAge = 34, senderAgeSource = AgeSource.VERIFIED, timestamp = "2026-12-22T10:00:00Z",
                            ),
                        ),
                        childAge = 12, childAgeSource = AgeSource.ESTIMATED,
                        participantAge = 34, participantAgeSource = AgeSource.UNKNOWN,
                        firstContact = FirstContact.ElapsedSeconds(60.0),
                    ),
                    BatchItem.Grooming("b", listOf(GroomingMessage(MessageRole.ADULT, "hi"))),
                )
            )
        )
        val items = stub.lastJson["items"]!!.jsonArray
        val data = items[0].jsonObject.obj("data")
        val context = data.obj("context")
        assertEquals("12", context.text("child_age"))
        assertEquals("estimated", context.text("child_age_source"))
        assertEquals("34", context.text("participant_age"))
        assertEquals("unknown", context.text("participant_age_source"))
        assertEquals(60.0, context["first_contact_elapsed_seconds"]?.jsonPrimitive?.double)
        val message = data.firstMessage()
        assertEquals("34", message.text("sender_age"))
        assertEquals("verified", message.text("sender_age_source"))
        assertEquals("2026-12-22T10:00:00Z", message.text("timestamp"))

        val plain = items[1].jsonObject.obj("data")
        listOf("child_age", "child_age_source", "participant_age", "participant_age_source", "first_contact_at", "first_contact_elapsed_seconds")
            .forEach { assertFalse(plain.obj("context").containsKey(it), it) }
        assertEquals(setOf("sender_role", "text"), plain.firstMessage().keys)
    }

    @Test
    fun `AgeSource wire values`() {
        assertEquals(listOf("verified", "estimated", "self_declared", "unknown"), AgeSource.entries.map { it.value })
        assertEquals("\"self_declared\"", Json.encodeToString(AgeSource.serializer(), AgeSource.SELF_DECLARED))
    }

    @Test
    fun `ID_CARD wire value decodes to NATIONAL_ID`() {
        val decoded = Json.decodeFromString<DocumentType>("\"national_id\"")
        assertEquals(DocumentType.NATIONAL_ID, decoded)
    }
}
