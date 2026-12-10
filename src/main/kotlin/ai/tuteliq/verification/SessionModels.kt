package ai.tuteliq.verification

import ai.tuteliq.ChipPolicy
import ai.tuteliq.DocumentType
import ai.tuteliq.VerificationCheck
import ai.tuteliq.WireEnumSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder

// =============================================================================
// Mode and challenges
// =============================================================================

/**
 * Session configuration resolved for this end user, from `GET /verify/session/{id}/mode`.
 *
 * @property verificationMode Which checks the session runs.
 * @property lang UI language the server suggests (BCP-47).
 * @property chipPolicy How a chip read counts for this session. Null when the server doesn't say,
 * which means [ChipPolicy.OPTIONAL].
 * @property autoCapture Whether the capture UI should take the document photo itself once the
 * document is framed, steady and sharp. Null when the server doesn't say; read [capturesAutomatically].
 * @property documentType The document the session was created for, or null when the user chooses.
 */
@Serializable
data class SessionModeInfo(
    @SerialName("verification_mode") val verificationMode: VerificationCheck,
    val lang: String? = null,
    val country: String? = null,
    val region: String? = null,
    val market: String? = null,
    @SerialName("age_threshold") val ageThreshold: Int? = null,
    @SerialName("recommended_image_width") val recommendedImageWidth: Int? = null,
    @SerialName("chip_policy") val chipPolicy: ChipPolicy? = null,
    @Serializable(with = LenientBooleanSerializer::class)
    @SerialName("auto_capture") val autoCapture: Boolean? = null,
    @Serializable(with = LenientDocumentTypeSerializer::class)
    @SerialName("document_type") val documentType: DocumentType? = null
) {
    /** Whether to take the document photo automatically: on unless the session turned it off. */
    val capturesAutomatically: Boolean get() = autoCapture != false
}

/**
 * A server-signed liveness challenge, from `GET /verify/age/challenge`. Run the prompts
 * in the order returned: the signature covers it.
 *
 * @property expiresAt When the challenge expires, in epoch milliseconds.
 * @property challenges Ordered prompts, such as `center`, `left`, `right`, `blink`, `smile`.
 */
@Serializable
data class LivenessChallenge(
    val nonce: String,
    val signature: String,
    @SerialName("expires_at") val expiresAt: Long,
    val challenges: List<String>
)

/**
 * A challenge for the document's chip to sign (Active Authentication), from
 * `GET /verify/session/{id}/chip-challenge`. Single use and short-lived: fetch it just before reading the chip.
 *
 * @property challenge The bytes to send to the chip, exactly as they are.
 * @property expiresAt Epoch milliseconds.
 */
class ChipChallenge(val challenge: ByteArray, val expiresAt: Long) {
    override fun equals(other: Any?): Boolean =
        other is ChipChallenge && challenge.contentEquals(other.challenge) && expiresAt == other.expiresAt

    override fun hashCode(): Int = 31 * challenge.contentHashCode() + expiresAt.hashCode()

    override fun toString(): String = "ChipChallenge(bytes=${challenge.size}, expiresAt=$expiresAt)"
}

/**
 * The commands for a chip's Chip Authentication, from [VerificationSessionClient.startChipAuthentication].
 * The server keeps the session keys; the app only relays these to the chip.
 *
 * @property commands Sent in order under the chip session the app already has; each must answer 9000.
 * @property protectedCommand Sent as is, after [commands], outside that session. The chip's complete
 * response to it goes to `validateChip` as the chip authentication response.
 * @property expiresAt Epoch milliseconds.
 */
class ChipAuthenticationCommands(
    val commands: List<ByteArray>,
    val protectedCommand: ByteArray,
    val expiresAt: Long
) {
    override fun equals(other: Any?): Boolean =
        other is ChipAuthenticationCommands &&
            commands.size == other.commands.size &&
            commands.zip(other.commands).all { (a, b) -> a.contentEquals(b) } &&
            protectedCommand.contentEquals(other.protectedCommand) &&
            expiresAt == other.expiresAt

    override fun hashCode(): Int =
        31 * (31 * commands.fold(1) { h, c -> 31 * h + c.contentHashCode() } + protectedCommand.contentHashCode()) +
            expiresAt.hashCode()

    override fun toString(): String =
        "ChipAuthenticationCommands(commands=${commands.size}, expiresAt=$expiresAt)"
}

// =============================================================================
// Request values
// =============================================================================

/** Side of an identity document. */
enum class DocumentSide(val value: String) {
    FRONT("front"),
    BACK("back"),
    /** A passport's photo page (one side). */
    PASSPORT("passport")
}

/** How a document image was obtained. Camera captures get extra server checks (tilt frames). */
enum class DocumentCaptureSource(val value: String) {
    CAMERA("camera"),
    FILE("file")
}

/**
 * Steps reported to `POST /verify/session/{id}/progress`, which drive the integrator's live
 * status (`stepProgress` on the session).
 */
enum class VerificationProgressStep(val value: String) {
    CONNECTED("connected"),
    DOCUMENT_FRONT("document_front"),
    DOCUMENT_BACK("document_back"),
    DOCUMENT_FRONT_VALIDATED("document_front_validated"),
    DOCUMENT_BACK_VALIDATED("document_back_validated"),
    DOCUMENT_CHIP("document_chip"),
    /** No chip was found where the session requires one: the user stopped here. */
    CHIP_NOT_FOUND("chip_not_found"),
    /** The chip check could not complete on the device's side (offline, a dropped connection). */
    CHIP_CHECK_FAILED("chip_check_failed"),
    LIVENESS("liveness"),
    LIVENESS_DONE("liveness_done"),
    SELFIE("selfie"),
    SELFIE_VALIDATED("selfie_validated"),
    SUBMITTING("submitting")
}

/**
 * Files read from an ICAO 9303 chip, keyed by their `validate-chip` field name.
 * Upload them exactly as read, without re-encoding.
 */
enum class ChipFile(val value: String) {
    /** EF.COM (tag `60`). Required. */
    COM("ef_com"),
    /** DG1, the MRZ (tag `61`). Required. */
    DG1("dg1"),
    /** DG2, the face image (tag `75`). */
    DG2("dg2"),
    /** DG11, additional personal details. */
    DG11("dg11"),
    /** DG12, additional document details. */
    DG12("dg12"),
    /** DG14, Chip Authentication public key info. */
    DG14("dg14"),
    /** DG15, Active Authentication public key. */
    DG15("dg15"),
    /** EF.SOD, the Document Security Object (tag `77`). Required. */
    SOD("ef_sod")
}

/** What a liveness frame shows: the moment of the challenge it was kept for. */
enum class LivenessFrameKind(val value: String) {
    /** Looking at the camera. */
    CENTER("center"),
    /** Turned to the user's left. */
    TURN_LEFT("turn_left"),
    /** Turned to the user's right. */
    TURN_RIGHT("turn_right"),
    /** Eyes closed during the blink. */
    BLINK_CLOSED("blink_closed"),
    /** Eyes open again after the blink. */
    BLINK_OPEN("blink_open"),
    SMILE("smile"),
    /** Back to facing the camera between prompts. */
    NEUTRAL("neutral")
}

/**
 * A finished liveness sequence, ready to send. The client only transports it: nothing
 * here is logged, and [toString] shows neither the token nor the additional field values.
 *
 * @property token JSON liveness token (stringified), bound to the server's challenge. See [LivenessTokenBuilder].
 * @property frames JPEG frames in capture order, unmirrored.
 * @property nonce Nonce of the challenge this capture answers.
 * @property frameKinds What each frame in [frames] shows, in the same order. Empty when unknown,
 * or when the count does not match [frames].
 * @property additionalFields Further form fields, forwarded as they are with `validateSelfie` and
 * `submit`, such as a platform attestation. A name the request already uses (`liveness_token`,
 * `selfie`, ..., in any letter case) is never sent from here.
 * @property depth What the depth sensor measured during the challenge, when the device has one.
 * Carried with the capture, not sent from here: send it as [CaptureContext.FaceCaptureInfo.depth].
 * [toString] shows only its verdict.
 */
class LivenessCapture(
    val token: String,
    val frames: List<ByteArray>,
    val nonce: String,
    frameKinds: List<LivenessFrameKind> = emptyList(),
    val additionalFields: Map<String, String> = emptyMap(),
    val depth: LivenessDepthEvidence? = null
) {
    val frameKinds: List<LivenessFrameKind> = if (frameKinds.size == frames.size) frameKinds else emptyList()

    /** The frames with what each one shows (null when unknown). */
    val labeledFrames: List<Pair<LivenessFrameKind?, ByteArray>>
        get() = frames.mapIndexed { index, frame -> frameKinds.getOrNull(index) to frame }

    override fun toString(): String =
        "LivenessCapture(nonce=$nonce, frames=${frames.size}, frameKinds=${frameKinds.map { it.value }}, " +
            "depth=${depth?.verdict?.name?.lowercase() ?: "none"}, additionalFields=${additionalFields.keys.sorted()}, token=<redacted>)"
}

/**
 * What to send with `submit`. Leave out anything the server already holds (a document side
 * `retained` by validate-document, or a selfie `assessed` by validate-selfie).
 *
 * @property tiltFrames Two frames of the document tilted, for the server's document check
 * (camera captures only). Only the first two are sent.
 */
class SessionSubmission(
    val documentType: DocumentType? = null,
    val documentFront: ByteArray? = null,
    val documentBack: ByteArray? = null,
    val documentCaptureSource: DocumentCaptureSource? = null,
    val tiltFrames: List<ByteArray> = emptyList(),
    val selfie: ByteArray? = null,
    val liveness: LivenessCapture? = null,
    val context: CaptureContext? = null
)

// =============================================================================
// Results
// =============================================================================

/** Image quality from `validate-document`. */
@Serializable(with = DocumentQualitySerializer::class)
enum class DocumentQuality(val value: String) {
    GOOD("good"),
    /** Usable, with a warning to show the user. */
    POOR("poor"),
    INVALID("invalid"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object DocumentQualitySerializer : WireEnumSerializer<DocumentQuality>(
    "ai.tuteliq.verification.DocumentQuality", DocumentQuality.entries, { it.value }, DocumentQuality.UNKNOWN
)

/**
 * Result of `validate-document`.
 *
 * @property retained The server processed and kept the document, so submit doesn't need the image.
 */
@Serializable
data class DocumentValidationResult(
    val valid: Boolean,
    val quality: DocumentQuality,
    val issues: List<String> = emptyList(),
    val retained: Boolean = false
)

/** Why `validate-selfie` refused a selfie, when it is something specific. */
@Serializable(with = SelfieRefusalReasonSerializer::class)
enum class SelfieRefusalReason(val value: String) {
    /** Someone else is in the frame. */
    MULTIPLE_FACES("multiple_faces"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object SelfieRefusalReasonSerializer : WireEnumSerializer<SelfieRefusalReason>(
    "ai.tuteliq.verification.SelfieRefusalReason", SelfieRefusalReason.entries, { it.value }, SelfieRefusalReason.UNKNOWN
)

/**
 * Result of `validate-selfie`.
 *
 * @property assessed The server assessed liveness and the face match already, so submit needs no selfie.
 */
@Serializable
data class SelfieValidationResult(
    val valid: Boolean,
    @SerialName("face_detected") val faceDetected: Boolean,
    val message: String? = null,
    val reason: SelfieRefusalReason? = null,
    val assessed: Boolean = false
)

/**
 * Result of `validate-chip`.
 *
 * @property retained The server verified and kept the chip data for this session.
 * @property usableAsDocument The chip read can stand in for the photographed document: it proved
 * itself genuine and original. Null from a server that doesn't say.
 */
@Serializable
data class ChipValidationResult(
    val valid: Boolean,
    val issues: List<String> = emptyList(),
    val retained: Boolean = false,
    @SerialName("usable_as_document") val usableAsDocument: Boolean? = null
)

/** Session state after submit. */
@Serializable(with = SessionSubmitStatusSerializer::class)
enum class SessionSubmitStatus(val value: String) {
    COMPLETED("completed"),
    FAILED("failed"),
    /** The session needs more document evidence: the user must add it and resubmit. See [SessionSubmitResult.reason]. */
    DOCUMENT_REQUIRED("document_required"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object SessionSubmitStatusSerializer : WireEnumSerializer<SessionSubmitStatus>(
    "ai.tuteliq.verification.SessionSubmitStatus", SessionSubmitStatus.entries, { it.value }, SessionSubmitStatus.UNKNOWN
)

/** Why submit answered [SessionSubmitStatus.DOCUMENT_REQUIRED], when the chip policy caused it. */
@Serializable(with = SessionSubmitReasonSerializer::class)
enum class SessionSubmitReason(val value: String) {
    /** The chip read can't stand in for the document: add a document photo. */
    CHIP_NOT_USABLE("chip_not_usable"),
    /** The session requires a chip read that proves itself genuine, and there is none yet. */
    CHIP_REQUIRED("chip_required"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object SessionSubmitReasonSerializer : WireEnumSerializer<SessionSubmitReason>(
    "ai.tuteliq.verification.SessionSubmitReason", SessionSubmitReason.entries, { it.value }, SessionSubmitReason.UNKNOWN
)

/**
 * Result of `submit`.
 *
 * @property reason With [SessionSubmitStatus.DOCUMENT_REQUIRED]: why, when the chip policy caused it.
 * Null otherwise, including when liveness alone couldn't decide.
 */
@Serializable
data class SessionSubmitResult(
    val ok: Boolean,
    val status: SessionSubmitStatus,
    val reason: SessionSubmitReason? = null
)

// =============================================================================
// Lenient decoding
// =============================================================================

/**
 * Decodes [inner], or null when the value is missing or this version can't read it, so a
 * value the API adds later does not break the flow for an app already in users' hands.
 */
internal open class OrNullSerializer<T : Any>(private val inner: KSerializer<T>) : KSerializer<T?> {
    override val descriptor: SerialDescriptor = inner.nullable.descriptor

    override fun serialize(encoder: Encoder, value: T?) = inner.nullable.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): T? {
        val json = decoder as? JsonDecoder ?: return inner.nullable.deserialize(decoder)
        val element = json.decodeJsonElement()
        return try {
            json.json.decodeFromJsonElement(inner.nullable, element)
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

internal object LenientBooleanSerializer : OrNullSerializer<Boolean>(Boolean.serializer())

internal object LenientDocumentTypeSerializer : OrNullSerializer<DocumentType>(DocumentType.serializer())
