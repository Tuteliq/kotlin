## [Unreleased]

### Added
- `AgeSource` (`verified`, `estimated`, `self_declared`, `unknown`): how a declared age is known, as `DetectGroomingInput.childAgeSource` and `participantAgeSource` and `GroomingMessage.senderAgeSource`.
- `DetectGroomingInput.participantAge` and `GroomingMessage.senderAge`.
- `FirstContact`: when the participants first made contact, as a date and time (`first_contact_at`) or the seconds since (`first_contact_elapsed_seconds`), with `GroomingMessage.timestamp`.
- `BatchItem.Grooming` takes the same fields.

## [3.1.1] - 2026-12-29

### Fixed
- `analyze()` now answers the strongest action of its results, as the API orders them: `none`, `monitor`, `flag_for_review`, `block`, `immediate_intervention`. Before, a result at `flag_for_review` or `block` was answered as `none` or `monitor`. `supportive_outreach` ranks with `flag_for_review`, and `flag_for_review` wins a tie. An action this version does not know counts as `flag_for_review`, and the older spelling `flag_for_moderator` is answered as `flag_for_review`.

## [3.1.0] - 2026-12-15

### Added
- `GetActionPlanInput.country`: the family's country as an ISO 3166-1 alpha-2 code, so the plan names that country's helplines and emergency number.
- `ActionPlanResult.generalGuidance`: true when the plan is general guidance for any harm, given because a plan tailored to the situation could not be written.
- A device-side verification session client in `ai.tuteliq.verification`, with the same operations and wire format as the Swift SDK's: `VerificationSessionClient` (behind the `VerificationSessionApi` interface) fetches the session mode and the liveness and chip challenges, starts Chip Authentication, uploads document sides, chip files, the selfie with its liveness frames, reports progress and submits. It authenticates with the session's device credentials only (`VerificationSessionCredentials.fromSessionUrl`, or `Tuteliq.createVerificationCredentials`), never an API key, and never retries an upload.
- `LivenessTokenBuilder` builds the liveness token on the server's clock; `CaptureContext` describes the capture; `LivenessCapture.additionalFields` forwards further form fields, never one the request already uses.
- `LivenessCapture.depth` carries the on-device depth result with the capture, as in the Swift SDK; printing a capture shows only its verdict. Send it as `CaptureContext.FaceCaptureInfo.depth`.
- `VerificationSessionApi.startLiveness()`, so a capture flow written against the interface gets a `LivenessTokenBuilder` on the server's clock from `VerificationSessionClient`. Other implementations get one on the device's clock unless they override it.
- Typed `VerificationException`s for the session's failure cases, including `RateLimited` with the server's `Retry-After`.
- `DocumentCountry`: the countries whose documents the API reads, with `fromIsoCode`.
- `batchAnalyze` for up to 50 items in one request, with `BatchItem` types and `BatchResultItem.decodeResult` for typed results.
- Policy: `getPolicy`, `setPolicy`.
- Policy automation rules: `listPolicyRules`, `createPolicyRule`, `getPolicyRule`, `updatePolicyRule`, `deletePolicyRule`, `evaluatePolicyRules`.
- Detection settings: `getDetectionSettings`, `updateDetectionSettings`, `resetDetectionSettings`, including `defaultConversationType` and `mergeIncidentsByExternalId`.
- Threat intelligence: `getIntelligenceTrends`, `getEmergingThreats`, `getWeeklyDigest`, `getRiskTrends`.
- Customer-managed encryption keys: `registerEncryptionKey`, `getEncryptionKey`, `revokeEncryptionKey`.
- `getAuditReceipt` for the signed audit receipt of a past request.
- `getUsageQuota`, the name the other SDKs use for the quota call.
- Enums `RuleSeverity`, `RuleActionType`, `PolicyAction`, `BatchTextType`, `BatchAnalysisType`, `CustomerKeyAlgorithm` and `ReceiptSignatureAlgorithm`. Those the API returns decode a value this version does not know to `UNKNOWN`.
- `VerificationProgressStep.CHIP_CHECK_FAILED` (`chip_check_failed`): the chip check could not complete on the device's side, so your backend sees where the user stopped.
- `CreateVerificationSessionInput.documentCountry`: the country the document is from, sent as `document_country`, for documents that name no country.

### Changed
- `ModeratorAction`, `ModeratorReasonCode` and `RetentionClass` gain `UNKNOWN`, so audit receipts decode values a later API adds. An exhaustive `when` over them needs an `else` branch.

### Deprecated
- `getQuota`: use `getUsageQuota`.

### Fixed
- The jar ships consumer R8 rules, so an Android app that minifies no longer fails on JVM-only classes the networking stack references (`java.lang.management`, `org.slf4j.impl.StaticLoggerBinder`).
- `getBreach` and `updateBreachStatus` URL-encode the breach id in the request path, like the other methods.

## [3.0.0] - 2026-11-17

Versions 2.3.0, 2.4.0 and 2.5.0 were never published to Maven Central; this release includes their changes. It is a major version because a few public types changed (see Breaking changes).

### Breaking changes
- `VerificationSession.expiresAt` and `VerificationSessionResult.createdAt`/`expiresAt` are `Long` (epoch ms), no longer strings.
- `VerificationSessionResult.result` is a typed `VerificationResult`, no longer a `JsonObject`.
- Webhook result models are flat, as the API returns them.
- New enum entries (including `UNKNOWN`) may require an `else` branch in exhaustive `when`.

### Fixed
- IDs in request paths (verification sessions, age/identity lookups, webhooks) are URL-encoded, and upload filenames are escaped in the part header.
- File uploads (`analyzeImage`, `analyzeVoice`, `analyzeVideo`) now send the file's MIME type, taken from the filename or the new `contentType` parameter. The API rejected uploads without one.
- `VerificationSessionStatus` decodes `document_required`; unknown verification statuses decode to `UNKNOWN` instead of throwing. `CANCELLED` is deprecated: a cancelled session reports `EXPIRED`.
- `cancelVerificationSession` accepts the API's `{ "ok": true }` response.
- Webhooks: `Webhook.active` reads `is_active`; `createWebhook` sends the required `name`; `updateWebhook` uses PUT and sends `is_active`; `testWebhook` calls `POST /api/v1/webhooks/test`; result models match the API.
- `DocumentType.ID_CARD` sent a value the API rejects. Use `DocumentType.NATIONAL_ID`; `ID_CARD` is a deprecated alias that sends `national_id`.
- `getAgeVerification` and `getIdentityVerification` decode `face_matched`, `face_confidence`, `liveness_valid` and `failure_reasons`; fields the API never returned are deprecated.
- `createVerificationSession` is no longer retried, so a lost response cannot create a second session.

### Added
- `createVerificationSession`: `chipPolicy` and `autoCapture`; the response has `chipPolicy`, `autoCapture` and `recommendedImageWidth`. `getVerificationSession` returns a typed `result` and `verificationMode`, `documentEvidence`, `stepProgress`, `chipPolicy`.
- `FaceMatchResult.matchScore` (0.0 to 1.0, 0.5 at the match decision).
- `getVerification`, `getVerificationConfig`, `verifyImageMatch`.
- `analyzeDocument` for PDFs and images.
- `detectSyntheticText`, `detectSyntheticImage`, `detectSyntheticAudio`, `detectSyntheticVideo`.
- `detectDistressSignals`, `detectTfgbv`, `detectNickname`.
- Incidents: `listIncidents`, `getIncident`, `getIncidentsOverview`, `getIncidentTrends`, `reviewIncident`, `batchReviewIncidents`.
- `redact` for privacy redaction.
- `getUsageSummary`, `getQuota`.
- `Language` lists all 32 supported languages; `Detection` adds `DISTRESS_SIGNALS`, `TFGBV`, `SYNTHETIC_CONTENT`.

### Changed
- `CreateWebhookInput` takes a `name`. The old constructor is deprecated and uses the URL's host as the name.

## [1.2.0] - 2026-02-16

### Added
- Voice streaming support via WebSocket (`voiceStream()`)
- `creditsUsed` field on all result types
