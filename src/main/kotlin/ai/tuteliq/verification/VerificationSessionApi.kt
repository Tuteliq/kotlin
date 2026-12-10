package ai.tuteliq.verification

import ai.tuteliq.DocumentType

/**
 * The verification session endpoints, as used by a capture UI.
 *
 * [VerificationSessionClient] implements it against the API. Build your own capture UI on
 * it, or pass a fake to tests. The same operations as the Swift SDK's `VerificationSessionAPI`.
 */
interface VerificationSessionApi {
    /** The verification mode and UI language for this end user. */
    suspend fun fetchMode(): SessionModeInfo

    /** Reports the step the user is on. Best effort: failures are ignored. */
    suspend fun reportProgress(step: VerificationProgressStep)

    /** A server-signed liveness challenge, valid about five minutes, single use. */
    suspend fun fetchLivenessChallenge(): LivenessChallenge

    /**
     * Fetches a liveness challenge and returns a builder for its token. Start the first
     * prompt after this returns.
     *
     * [VerificationSessionClient] builds it on the server's clock. This default, for other
     * implementations, builds it on the device's clock.
     */
    suspend fun startLiveness(): LivenessTokenBuilder =
        LivenessTokenBuilder(fetchLivenessChallenge(), System.currentTimeMillis())

    /**
     * Uploads one document side for quality checks and server-side processing.
     *
     * @param jpeg The document image, JPEG.
     * @param context Describes the capture (see [CaptureContext]); null when unknown.
     */
    suspend fun validateDocument(
        jpeg: ByteArray,
        side: DocumentSide,
        documentType: DocumentType,
        captureSource: DocumentCaptureSource,
        context: CaptureContext? = null
    ): DocumentValidationResult

    /** A fresh challenge for the document's chip to sign (Active Authentication). */
    suspend fun fetchChipChallenge(): ChipChallenge

    /** Starts Chip Authentication with the chip's DG14: the commands to relay to the chip. */
    suspend fun startChipAuthentication(dg14: ByteArray): ChipAuthenticationCommands

    /**
     * Uploads the raw, signed files read from a document's chip, with the chip's signature
     * over the session's challenge, or its Chip Authentication response, when there is one.
     * Null when the API doesn't offer chip validation.
     */
    suspend fun validateChip(
        files: Map<ChipFile, ByteArray>,
        documentType: DocumentType,
        activeAuthenticationSignature: ByteArray? = null,
        chipAuthenticationResponse: ByteArray? = null,
        context: CaptureContext? = null
    ): ChipValidationResult?

    /** Uploads the selfie, with the liveness capture when there is one. */
    suspend fun validateSelfie(
        jpeg: ByteArray,
        liveness: LivenessCapture?,
        context: CaptureContext? = null
    ): SelfieValidationResult

    /** Submits the session. */
    suspend fun submit(submission: SessionSubmission): SessionSubmitResult
}
