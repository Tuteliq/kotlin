package ai.tuteliq.verification

import ai.tuteliq.TuteliqException
import kotlin.math.min

/**
 * Errors from a device-side verification session.
 *
 * [code] is the API error code when the error came from the API.
 */
sealed class VerificationException(
    message: String,
    val code: String? = null
) : TuteliqException(message) {

    /** The session link is not one this client accepts. The message never repeats the link. */
    class InvalidSessionUrl(val detail: String) : VerificationException("Invalid verification link: $detail")

    /** The session does not exist (`VERIFY_11006`). */
    class SessionNotFound : VerificationException("This verification session doesn't exist.", "VERIFY_11006")

    /** The session expired or was cancelled (`VERIFY_11007`). */
    class SessionExpired : VerificationException("This verification session has expired or was cancelled.", "VERIFY_11007")

    /** The session token was rejected (`VERIFY_11008`). */
    class InvalidSessionToken : VerificationException("This verification link is not valid.", "VERIFY_11008")

    /** The session was already submitted (`VERIFY_11009`). */
    class SessionAlreadyCompleted : VerificationException("This verification has already been submitted.", "VERIFY_11009")

    /** The session cannot accept this request in its current state (`VERIFY_11010`). */
    class SessionWrongState : VerificationException("This verification can't continue from its current state.", "VERIFY_11010")

    /** Too many attempts. [retryAfterSeconds] is the server's `Retry-After`, capped at a day, when it sent one. */
    class RateLimited(val retryAfterSeconds: Long?) : VerificationException(
        if (retryAfterSeconds == null || retryAfterSeconds < 0) "Too many attempts. Try again shortly."
        else "Too many attempts. Try again in ${min(retryAfterSeconds, MAX_RETRY_AFTER_SECONDS)} seconds."
    )

    /** Any other API error. */
    class Server(
        message: String,
        code: String?,
        val statusCode: Int
    ) : VerificationException(message, code)

    /** The request did not reach the API, or its answer did not arrive. */
    class Network(detail: String) : VerificationException("Network error: $detail")

    /** The request timed out. */
    class Timeout : VerificationException("The request timed out.")

    /** The response could not be decoded. */
    class InvalidResponse(val detail: String) : VerificationException("Unexpected response: $detail")

    /** The camera is not available. For capture UIs built on this client. */
    class CameraUnavailable : VerificationException("The camera is not available.")

    /** Camera access was refused. For capture UIs built on this client. */
    class CameraPermissionDenied : VerificationException("Camera access is needed to verify your identity. Enable it in Settings.")

    /** The flow requires the document's chip, and this device can't read it (no NFC). */
    class ChipReadingUnavailable : VerificationException("This device can't read the document's chip.")

    /** Liveness could not be completed (out of order, too fast, incomplete or expired). */
    class LivenessFailed(reason: String) : VerificationException(reason)

    /** The user cancelled the flow. For capture UIs built on this client. */
    class Cancelled : VerificationException("Verification was cancelled.")

    internal companion object {
        const val MAX_RETRY_AFTER_SECONDS = 86_400L
    }
}
