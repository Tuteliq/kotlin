<p align="center">
  <img src="./assets/logo.png" alt="Tuteliq" width="200" />
</p>

<h1 align="center">Tuteliq Kotlin SDK</h1>

<p align="center">
  <strong>Official Kotlin SDK for the Tuteliq API</strong><br>
  AI-powered child safety analysis
</p>

<p align="center">
  <a href="https://search.maven.org/artifact/ai.tuteliq/tuteliq"><img src="https://img.shields.io/maven-central/v/ai.tuteliq/tuteliq.svg" alt="Maven Central"></a>
  <a href="https://github.com/Tuteliq/kotlin/actions"><img src="https://img.shields.io/github/actions/workflow/status/Tuteliq/kotlin/ci.yml" alt="build status"></a>
  <a href="https://github.com/Tuteliq/kotlin/blob/main/LICENSE"><img src="https://img.shields.io/github/license/Tuteliq/kotlin.svg" alt="license"></a>
</p>

<p align="center">
  <a href="https://docs.tuteliq.ai">API Docs</a> •
  <a href="https://tuteliq.ai">Dashboard</a> •
  <a href="https://trust.tuteliq.ai">Trust</a> •
  <a href="https://discord.gg/7kbTeRYRXD">Discord</a>
</p>

---

## Installation

### Gradle (Kotlin DSL)

```kotlin
dependencies {
    implementation("ai.tuteliq:tuteliq:3.1.0")
}
```

### Gradle (Groovy)

```groovy
dependencies {
    implementation 'ai.tuteliq:tuteliq:3.1.0'
}
```

### Maven

```xml
<dependency>
    <groupId>ai.tuteliq</groupId>
    <artifactId>tuteliq</artifactId>
    <version>3.1.0</version>
</dependency>
```

### Requirements

- Kotlin 1.9+
- Java 17+

### R8 / ProGuard

The jar ships its consumer rules (`META-INF/proguard/tuteliq.pro`), which R8 applies on its own: an Android app that minifies needs no extra rules for this SDK.

---

## Quick Start

```kotlin
import ai.tuteliq.*
import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val client = Tuteliq(apiKey = "your-api-key")

    // Quick safety analysis
    val result = client.analyze("Message to check")

    if (result.riskLevel != RiskLevel.SAFE) {
        println("Risk: ${result.riskLevel}")
        println("Summary: ${result.summary}")
    }

    client.close()
}
```

---

## API Reference

### Initialization

```kotlin
import ai.tuteliq.Tuteliq

// Simple
val client = Tuteliq(apiKey = "your-api-key")

// With options
val client = Tuteliq(
    apiKey = "your-api-key",
    timeout = 30_000L,     // Request timeout in milliseconds
    maxRetries = 3,        // Retry attempts
    retryDelay = 1_000L,   // Initial retry delay in milliseconds
)
```

### Bullying Detection

```kotlin
val result = client.detectBullying("Nobody likes you, just leave")

if (result.isBullying) {
    println("Severity: ${result.severity}")       // Severity.MEDIUM
    println("Types: ${result.bullyingType}")      // ["exclusion", "verbal_abuse"]
    println("Confidence: ${result.confidence}")   // 0.92
    println("Rationale: ${result.rationale}")
}
```

### Grooming Detection

```kotlin
import ai.tuteliq.*

val result = client.detectGrooming(
    DetectGroomingInput(
        messages = listOf(
            GroomingMessage(role = MessageRole.ADULT, content = "This is our secret"),
            GroomingMessage(role = MessageRole.CHILD, content = "Ok I won't tell"),
        ),
        childAge = 12,
    )
)

if (result.groomingRisk == GroomingRisk.HIGH) {
    println("Flags: ${result.flags}")  // ["secrecy", "isolation"]
}

// Per-message breakdown (optional, returned on conversation-aware endpoints)
result.messageAnalysis?.forEach { m ->
    println("Message ${m.messageIndex}: risk=${m.riskScore}, flags=${m.flags}, summary=${m.summary}")
}
```

**How each age is known.** `childAgeSource`, `participantAgeSource` and, per message, `senderAgeSource` say whether that age is `VERIFIED`, `ESTIMATED`, `SELF_DECLARED` or `UNKNOWN`. Send a source only with its age. Only a verified adult age, or one sent with no source, is taken as showing that the person is an adult.

**First contact.** `firstContact = FirstContact.At("2026-12-22T10:00:00Z")` or `FirstContact.ElapsedSeconds(seconds)` says when the participants first made contact. Message `timestamp`s, in the same format, are read with it. It never lowers an alert; leave it out and nothing changes.

`BatchItem.Grooming` takes the same fields.

### Unsafe Content Detection

```kotlin
val result = client.detectUnsafe("I don't want to be here anymore")

if (result.unsafe) {
    println("Categories: ${result.categories}")  // ["self_harm", "crisis"]
    println("Severity: ${result.severity}")      // Severity.CRITICAL
}
```

### Quick Analysis

Runs bullying and unsafe detection:

```kotlin
val result = client.analyze("Message to check")

println("Risk Level: ${result.riskLevel}")   // RiskLevel.SAFE/LOW/MEDIUM/HIGH/CRITICAL
println("Risk Score: ${result.riskScore}")   // 0.0 - 1.0
println("Summary: ${result.summary}")
println("Action: ${result.recommendedAction}")
```

### Emotion Analysis

```kotlin
val result = client.analyzeEmotions("I'm so stressed about everything")

println("Emotions: ${result.dominantEmotions}")  // ["anxiety", "sadness"]
println("Trend: ${result.trend}")                 // EmotionTrend.WORSENING
println("Followup: ${result.recommendedFollowup}")
```

### Action Plan

```kotlin
import ai.tuteliq.*

val plan = client.getActionPlan(
    GetActionPlanInput(
        situation = "Someone is spreading rumors about me",
        childAge = 12,
        audience = Audience.CHILD,
        severity = Severity.MEDIUM,
        country = "SE",
    )
)

println("Steps: ${plan.steps}")
println("Tone: ${plan.tone}")
println("General guidance: ${plan.generalGuidance}")
```

`country` is the family's country as an ISO 3166-1 alpha-2 code (for example `"SE"`), so the plan names that country's helplines and emergency number. It defaults to the account's country; with neither, the plan names the kind of service to contact.

`generalGuidance` is `true` when the plan is general guidance for any harm, given because a plan tailored to the situation could not be written.

### Incident Report

```kotlin
import ai.tuteliq.*

val report = client.generateReport(
    GenerateReportInput(
        messages = listOf(
            ReportMessage(sender = "user1", content = "Threatening message"),
            ReportMessage(sender = "child", content = "Please stop"),
        ),
        childAge = 14,
    )
)

println("Summary: ${report.summary}")
println("Risk: ${report.riskLevel}")
println("Next Steps: ${report.recommendedNextSteps}")
```

### Verification Sessions

Age and identity verification run as a session: create it on your server, send the user to the returned URL (on any device), then poll for the outcome or receive it by webhook. Verification needs a paid plan; see the [docs](https://docs.tuteliq.ai) for plans.

```kotlin
val session = client.createVerificationSession(
    CreateVerificationSessionInput(
        mode = VerificationMode.AGE,              // or IDENTITY
        documentType = DocumentType.PASSPORT,     // optional: PASSPORT, NATIONAL_ID, DRIVERS_LICENSE
        chipPolicy = ChipPolicy.OPTIONAL,         // optional: OPTIONAL, REQUIRED, INSTEAD_OF_PHOTO
        autoCapture = true                        // optional: the page takes the document photo itself
    )
)
println(session.url)        // send the user here
println(session.expiresAt)  // epoch milliseconds

val status = client.getVerificationSession(session.sessionId)
when (status.status) {
    VerificationSessionStatus.COMPLETED, VerificationSessionStatus.FAILED -> {
        println(status.result?.status)               // VerificationStatus.VERIFIED, FAILED or NEEDS_REVIEW
        println(status.result?.isMinor)
        println(status.result?.faceMatch?.matchScore) // 0.0 to 1.0, 0.5 at the match decision
    }
    VerificationSessionStatus.DOCUMENT_REQUIRED -> println("Waiting for a document photo")
    else -> println("Still in progress: ${status.status}")
}

client.cancelVerificationSession(session.sessionId)  // the session then reports EXPIRED
```

Past results: `getVerification(id)`, `getAgeVerification(id)` and `getIdentityVerification(id)` return the decision and its signals, never extracted document data. `getVerificationConfig(country = "DE")` returns the check that applies in a market.

A status this SDK version does not know decodes to `UNKNOWN` instead of failing.

### Device-side Verification Sessions

To capture on the device yourself (for example in an Android app) instead of the hosted page, drive the session with `VerificationSessionClient` from `ai.tuteliq.verification`. It authenticates with the session's own device credentials, never your API key, and it only uploads what the device captured: every decision is made server-side. It is the same client as the Swift SDK's [`VerificationSessionClient`](https://github.com/Tuteliq/swift).

Create the session on your backend and pass `session.url` to the app (or call `createVerificationCredentials` where the API key lives):

```kotlin
import ai.tuteliq.*
import ai.tuteliq.verification.*

val credentials = VerificationSessionCredentials.fromSessionUrl(sessionUrl)  // https links on verify.tuteliq.ai only
val session = VerificationSessionClient(credentials, documentCountry = DocumentCountry.fromIsoCode("SE"))

val mode = session.fetchMode()            // VerificationCheck.FULL or LIVENESS_ONLY, lang, chipPolicy, autoCapture
session.reportProgress(VerificationProgressStep.CONNECTED)   // best effort, never throws

// Document: one call per side. When `retained` is true, submit needn't carry the image.
val front = session.validateDocument(jpeg, DocumentSide.FRONT, DocumentType.NATIONAL_ID, DocumentCaptureSource.CAMERA)

// Chip (optional): files exactly as read, keyed by ChipFile (EF.COM, DG1, DG2, DG11, DG12, DG14, DG15, EF.SOD).
val chipChallenge = session.fetchChipChallenge()               // for Active Authentication, with DG15
val commands = session.startChipAuthentication(dg14)           // for Chip Authentication, with DG14
val chip = session.validateChip(files, DocumentType.PASSPORT, activeAuthenticationSignature = signature)
// null when the API does not offer chip validation: continue with the photo
// Where the user stops at a required chip, say why, so your backend sees it in step_progress:
// session.reportProgress(VerificationProgressStep.CHIP_NOT_FOUND)      // no chip found on the document
// session.reportProgress(VerificationProgressStep.CHIP_CHECK_FAILED)   // the check could not complete (offline, a dropped connection)

// Liveness: run the challenge prompts in order, on the server's clock.
val token = session.startLiveness()
while (!token.isComplete) {
    val prompt = token.nextChallenge!!   // "center", "left", "right", "blink", "smile"
    // ... wait until token.earliestNextCompletion, show the prompt, detect it ...
    token.complete(prompt, atMillis = System.currentTimeMillis())
}
val liveness = LivenessCapture(token.encoded(), frames, token.challenge.nonce, frameKinds, depth = depthEvidence)
val selfie = session.validateSelfie(selfieJpeg, liveness)   // assessed = true: submit needs no selfie

val result = session.submit(SessionSubmission(documentType = DocumentType.NATIONAL_ID))
when (result.status) {
    SessionSubmitStatus.DOCUMENT_REQUIRED -> println("Add a document photo: ${result.reason}")
    else -> println(result.status)
}
session.close()
```

Every upload accepts an optional `CaptureContext`: which SDK, pipeline, camera and on-device checks produced it, sent as the `capture_context` field. It is self-reported, never decides a result, and carries no image and no facial measurement. `startLiveness()` is part of `VerificationSessionApi`, so a capture flow written against the interface still gets a token builder on the server's clock. `LivenessCapture.depth` carries the on-device depth result (null without a depth sensor); send it as `CaptureContext.FaceCaptureInfo.depth`. `LivenessCapture.additionalFields` forwards further form fields (such as a platform attestation) with `validateSelfie` and `submit`; a name the request already uses is never sent from there, in any letter case.

No request is retried, because each upload changes the session. Failures are typed `VerificationException`s: `SessionNotFound`, `SessionExpired`, `InvalidSessionToken`, `SessionAlreadyCompleted`, `SessionWrongState`, `RateLimited` (with `retryAfterSeconds`), `Server` (with the API `code` and `statusCode`), `Network`, `Timeout` and `InvalidResponse`. Printing the credentials, the client or a capture never shows the session token.

### Document Analysis

Analyze a PDF, or a single png, jpeg or webp image, page by page:

```kotlin
val result = client.analyzeDocument(
    AnalyzeDocumentInput(
        file = File("chat-export.pdf").readBytes(),
        filename = "chat-export.pdf",
        endpoints = listOf("unsafe", "grooming", "bullying")
    )
)
println(result.overallSeverity)
result.flaggedPages.forEach { println("Page ${it.pageNumber}: ${it.detectedEndpoints}") }
```

### Synthetic Content

```kotlin
val text = client.detectSyntheticText(DetectSyntheticTextInput(content = "Text to check"))
println(text.classification)  // confirmed_synthetic, suspected_synthetic, unknown, confirmed_authentic

val image = client.detectSyntheticImage(DetectSyntheticMediaInput(file = bytes, filename = "photo.jpg"))
// Also detectSyntheticAudio() and detectSyntheticVideo()
```

### More Detection

```kotlin
client.detectDistressSignals("Message to check")
client.detectTfgbv("Message to check")

val name = client.detectNickname(DetectNicknameInput(name = "PlayerName"))
println(name.recommendation)  // allow, allow_and_watch, ask_to_rename, hold_for_review

val match = client.verifyImageMatch(
    VerifyImageMatchInput(image = photoBytes, referenceImage = profileBytes, checks = listOf(ImageMatchCheck.FACE_MATCH, ImageMatchCheck.AGE))
)
```

### Incidents

```kotlin
val page = client.listIncidents(ListIncidentsInput(status = "new", limit = 50))
page.incidents.forEach { println("${it.id}: ${it.riskCategory} (${it.riskLevel})") }
val next = page.nextCursor?.let { client.listIncidents(ListIncidentsInput(cursor = it)) }

val incident = client.getIncident("inc_123")
val overview = client.getIncidentsOverview()
val trends = client.getIncidentTrends(IncidentTrendBucket.DAY)

client.reviewIncident(
    "inc_123",
    ReviewIncidentInput(
        action = ModeratorAction.DISMISS,
        reasonCode = ModeratorReasonCode.FALSE_POSITIVE,
        moderatorExternalId = "moderator_42"
    )
)
// batchReviewIncidents() applies one review to up to 100 incidents.
```

### Batch Analysis

Analyze up to 50 items in one request. A failed item does not fail the batch.

```kotlin
val batch = client.batchAnalyze(
    BatchAnalyzeInput(
        listOf(
            BatchItem.Bullying("msg-1", "Message to check"),
            BatchItem.Grooming("conv-1", messages, childAge = 12),
            BatchItem.Text("msg-2", BatchTextType.ROMANCE_SCAM, "Message to check")
        )
    )
)
batch.results.forEach { item ->
    if (item.success && item.type == BatchAnalysisType.BULLYING) {
        val result = item.decodeResult(BullyingResult.serializer())
    }
}
println("${batch.summary.successful}/${batch.summary.total} succeeded")
```

### Policy and Automation Rules

```kotlin
val policy = client.getPolicy()
client.setPolicy(mapOf("bullying" to mapOf("enabled" to true, "minRiskScoreToFlag" to 0.5)))

val rule = client.createPolicyRule(
    CreatePolicyRuleInput(
        name = "Escalate critical grooming",
        endpoints = listOf("grooming"),
        conditions = PolicyRuleConditions(minSeverity = RuleSeverity.CRITICAL),
        action = PolicyRuleAction(RuleActionType.ESCALATE, escalateTo = "safety-team")
    )
).rule

// Test your rules against a hypothetical detection, without running one.
val evaluation = client.evaluatePolicyRules(
    EvaluatePolicyRulesInput(endpoint = "grooming", riskScore = 0.9, severity = RuleSeverity.CRITICAL)
).evaluation
println(evaluation.policyAction)  // ALLOW when no rule matched

client.updatePolicyRule(rule.id, UpdatePolicyRuleInput(enabled = false))
client.listPolicyRules()
client.getPolicyRule(rule.id)
client.deletePolicyRule(rule.id)
```

### Detection Settings

Choose which detection endpoints run for your account and the defaults applied when a request does not set them.

```kotlin
val settings = client.getDetectionSettings()
println(settings.availableEndpoints)

client.updateDetectionSettings(
    UpdateDetectionSettingsInput(
        disabledEndpoints = listOf("gambling-harm"),
        defaultContext = DetectionDefaultContext(ageGroup = "13-17", country = "SE")
    )
)
client.resetDetectionSettings()  // every endpoint enabled again
```

`enabledEndpoints` and `disabledEndpoints` cannot both be set.

### Threat Intelligence

Anonymised trends across the Tuteliq network, on plans that include threat intelligence.

```kotlin
val trends = client.getIntelligenceTrends(days = 30, endpoint = "grooming")
val emerging = client.getEmergingThreats(days = 7)
val digest = client.getWeeklyDigest()
println(digest.summary)
val risk = client.getRiskTrends(days = 30)
```

### Encryption Keys and Audit Receipts

Register an RSA public key so new incident records are encrypted for your private key only, and fetch the signed audit receipt of a past request.

```kotlin
client.registerEncryptionKey(RegisterEncryptionKeyInput(CustomerKeyAlgorithm.RSA_OAEP_4096, publicKeyPem))
val key = client.getEncryptionKey()  // null when none is registered
client.revokeEncryptionKey()

val receipt = client.getAuditReceipt(client.lastRequestId!!)
println(receipt.payload.decision)
println(receipt.signature.algorithm)
```

### Privacy Redaction

Remove personal data from a text, or from a whole conversation with consistent placeholders. Nothing is stored.

```kotlin
val redacted = client.redact(RedactInput(messages = listOf("Hi, I'm Alex", "Bye Alex")))
println(redacted.messages)  // the same name gets the same placeholder in both messages
println(redacted.counts)
```

### Webhooks

```kotlin
val created = client.createWebhook(
    CreateWebhookInput(name = "Moderation", url = "https://example.com/hooks/tuteliq", events = listOf("incident.created"))
)
println(created.secret)  // returned only here; store it to verify deliveries

client.updateWebhook(created.id, UpdateWebhookInput(active = false))
client.testWebhook(created.id)
client.regenerateWebhookSecret(created.id)
client.listWebhooks()
client.deleteWebhook(created.id)
```

### Uploads

`analyzeImage()`, `analyzeVoice()`, `analyzeVideo()`, `analyzeDocument()` and the synthetic media methods send the file with a MIME type taken from the filename's extension. Pass `contentType` when the filename has no usual extension.

### Voice Streaming

Real-time voice analysis over WebSocket:

```kotlin
val session = client.voiceStream(
    config = VoiceStreamConfig(
        intervalSeconds = 10,
        analysisTypes = listOf("bullying", "unsafe"),
    ),
    handlers = VoiceStreamHandlers(
        onReady = { println("Session ready: ${it.sessionId}") },
        onTranscription = { println("Text: ${it.text}") },
        onAlert = { println("Alert: ${it.category} (${it.severity})") },
        onSessionSummary = { println("Summary: risk ${it.overallRisk}") },
    ),
)

session.connect()

// Send audio data
session.sendAudio(audioBytes)

// End session and get summary
val summary = session.end()

// Cleanup
session.close()
```

### Credits Used

All analysis result types include a `creditsUsed` field that indicates how many API credits were consumed:

```kotlin
val result = client.detectBullying("text to analyze")
println("Credits used: ${result.creditsUsed}")
```

Current credit costs per endpoint are in the [docs](https://docs.tuteliq.ai), or call `getPricingDetails()`.

---

## Tracking Fields

All methods support `externalId` and `metadata` for correlating requests:

```kotlin
val result = client.detectBullying(
    content = "Test message",
    externalId = "msg_12345",
    metadata = mapOf("user_id" to "usr_abc", "session" to "sess_xyz"),
)

// Echoed back in response
println(result.externalId)  // "msg_12345"
println(result.metadata)    // {"user_id": "usr_abc", ...}
```

---

## Usage Tracking

`getUsageSummary()` returns today's request counts and quota, `getUsageQuota()` the rate limit state, and `getUsageHistory()`, `getUsageByTool()` and `getUsageMonthly()` longer views.

```kotlin
val result = client.detectBullying("test")

// Access usage stats after any request
client.usage?.let { usage ->
    println("Limit: ${usage.limit}")
    println("Used: ${usage.used}")
    println("Remaining: ${usage.remaining}")
}

// Request metadata
println("Request ID: ${client.lastRequestId}")
```

---

## Error Handling

```kotlin
import ai.tuteliq.*

try {
    val result = client.detectBullying("test")
} catch (e: AuthenticationException) {
    println("Auth error: ${e.message}")
} catch (e: RateLimitException) {
    println("Rate limited: ${e.message}")
} catch (e: ValidationException) {
    println("Invalid input: ${e.message}, details: ${e.details}")
} catch (e: ServerException) {
    println("Server error ${e.statusCode}: ${e.message}")
} catch (e: TimeoutException) {
    println("Timeout: ${e.message}")
} catch (e: NetworkException) {
    println("Network error: ${e.message}")
} catch (e: TuteliqException) {
    println("Error: ${e.message}")
}
```

---

## Android Example

```kotlin
import ai.tuteliq.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SafetyChecker(private val apiKey: String) {
    private val client = Tuteliq(apiKey = apiKey)

    suspend fun checkMessage(message: String): AnalyzeResult {
        return withContext(Dispatchers.IO) {
            client.analyze(message)
        }
    }

    fun close() {
        client.close()
    }
}
```

---

## Best Practices

### Message Batching

The **bullying** and **unsafe content** methods analyze a single `text` field per request. If your app receives messages one at a time, concatenate a **sliding window of recent messages** into one string before calling the API. Single words or short fragments lack context for accurate detection and can be exploited to bypass safety filters.

```kotlin
// Bad — each message analyzed in isolation, easily evaded
messages.forEach { msg ->
    client.detectBullying(text = msg)
}

// Good — recent messages analyzed together
val window = recentMessages.takeLast(10).joinToString(" ")
client.detectBullying(text = window)
```

The **grooming** method already accepts a `messages` list and analyzes the full conversation in context.

### PII Redaction

To remove personal data from text you store or share, call `redact()` (see [Privacy Redaction](#privacy-redaction)).

---

## Supported Languages

Tuteliq supports **32 languages** with automatic detection, no configuration required.

**English** (stable) and **31 beta languages**: Spanish, Portuguese, Ukrainian, Swedish, Norwegian, Danish, Finnish, German, French, Dutch, Polish, Italian, Turkish, Romanian, Greek, Czech, Hungarian, Bulgarian, Croatian, Slovak, Lithuanian, Latvian, Estonian, Slovenian, Maltese, Irish, Chinese, Japanese, Korean, Arabic and Russian.

The `Language` enum lists the codes for an explicit language hint.

See the [Language Support docs](https://docs.tuteliq.ai/languages) for details.

---

## Support

- **API Docs**: [docs.tuteliq.ai](https://docs.tuteliq.ai)
- **Discord**: [discord.gg/7kbTeRYRXD](https://discord.gg/7kbTeRYRXD)
- **Email**: support@tuteliq.ai
- **Issues**: [GitHub Issues](https://github.com/Tuteliq/kotlin/issues)

---

## License

MIT License - see [LICENSE](LICENSE) for details.

---

## Get Certified — Free

Tuteliq offers a **free certification program** for anyone who wants to deepen their understanding of online child safety. Complete a track, pass the quiz, and earn your official Tuteliq certificate — verified and shareable.

**Three tracks available:**

| Track | Who it's for | Duration |
|-------|-------------|----------|
| **Parents & Caregivers** | Parents, guardians, grandparents, teachers, coaches | ~90 min |
| **Young People (10–16)** | Young people who want to learn to spot manipulation | ~60 min |
| **Companies & Platforms** | Product managers, trust & safety teams, CTOs, compliance officers | ~120 min |

**Start here →** [tuteliq.ai/certify](https://tuteliq.ai/certify)

- 100% Free — no login required
- Verifiable certificate on completion
- Covers grooming recognition, sextortion, cyberbullying, regulatory obligations (KOSA, EU DSA), and more

---

## The Mission: Why This Matters

Before you decide to contribute or sponsor, read these numbers. They are not projections. They are not estimates from a pitch deck. They are verified statistics from the University of Edinburgh, UNICEF, NCMEC, and Interpol.

- **302 million** children are victims of online sexual exploitation and abuse every year. That is **10 children every second**. *(Childlight / University of Edinburgh, 2024)*
- **1 in 8** children globally have been victims of non-consensual sexual imagery in the past year. *(Childlight, 2024)*
- **370 million** girls and women alive today experienced rape or sexual assault in childhood. An estimated **240–310 million** boys and men experienced the same. *(UNICEF, 2024)*
- **29.2 million** incidents of suspected child sexual exploitation were reported to NCMEC's CyberTipline in 2024 alone — containing **62.9 million files** (images, videos). *(NCMEC, 2025)*
- **546,000** reports of online enticement (adults grooming children) in 2024 — a **192% increase** from the year before. *(NCMEC, 2025)*
- **1,325% increase** in AI-generated child sexual abuse material reports between 2023 and 2024. The technology that should protect children is being weaponized against them. *(NCMEC, 2025)*
- **100 sextortion reports per day** to NCMEC. Since 2021, at least **36 teenage boys** have taken their own lives because they were victimized by sextortion. *(NCMEC, 2025)*
- **84%** of reports resolve outside the United States. This is not an American problem. This is a **global emergency**. *(NCMEC, 2025)*

End-to-end encryption is making platforms blind. In 2024, platforms reported **7 million fewer incidents** than the year before — not because abuse stopped, but because they can no longer see it. The tools that catch known images are failing. The systems that rely on human moderators are overwhelmed. The technology to detect behavior — grooming patterns, escalation, manipulation — in real-time text conversations **exists right now**. It is running at [api.tuteliq.ai](https://api.tuteliq.ai).

The question is not whether this technology is possible. The question is whether we build the company to put it everywhere it needs to be.

**Every second we wait, another child is harmed.**

We have the technology. We need the support.

If this mission matters to you, consider [sponsoring our open-source work](https://github.com/sponsors/Tuteliq) so we can keep building the tools that protect children — and keep them free and accessible for everyone.

---

<p align="center">
  <sub>Built with care for child safety by the <a href="https://tuteliq.ai">Tuteliq</a> team</sub>
</p>
