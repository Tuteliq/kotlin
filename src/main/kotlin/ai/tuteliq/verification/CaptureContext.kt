package ai.tuteliq.verification

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * What captured a verification upload and which on-device checks ran, sent with each
 * session request as the `capture_context` field.
 *
 * It is untrusted metadata asserted by the device: it says what evidence to expect and
 * helps diagnose a failed capture. The server never decides a verification on it; every
 * verdict is made server-side from the uploads.
 *
 * What it sends: the SDK's name and version, the platform, OS version and hardware model
 * (for diagnosing capture problems on specific devices), which camera and on-device engines
 * ran, and their derived results (verdicts, pass rates, counts). It sends no image and no
 * facial measurement.
 *
 * @property pipeline The capture pipeline, e.g. `native-android`.
 */
@Serializable
data class CaptureContext(
    val sdk: SdkInfo,
    val pipeline: String,
    @SerialName("pipeline_version") val pipelineVersion: Int,
    val face: FaceCaptureInfo? = null,
    val document: DocumentCaptureInfo? = null,
    val chip: ChipReadInfo? = null
) {
    /**
     * @property deviceModel Hardware identifier, e.g. the device's model name.
     */
    @Serializable
    data class SdkInfo(
        val name: String,
        val version: String,
        val platform: String,
        @SerialName("os_version") val osVersion: String,
        @SerialName("device_model") val deviceModel: String
    )

    /**
     * The liveness capture and selfie.
     *
     * @property camera The camera used, e.g. `front_wide`.
     * @property livenessEngine The on-device liveness engine.
     * @property depth Depth evidence, when the camera has a depth sensor.
     */
    @Serializable
    data class FaceCaptureInfo(
        val camera: String,
        @SerialName("liveness_engine") val livenessEngine: String,
        @SerialName("liveness_engine_version") val livenessEngineVersion: Int,
        val depth: LivenessDepthEvidence? = null
    )

    /**
     * The document photos.
     *
     * @property camera `back_wide`, or `file` for an uploaded image.
     * @property autoCaptured Taken automatically once the document was steady and sharp.
     * @property liveness On-device document liveness checks.
     */
    @Serializable
    data class DocumentCaptureInfo(
        val camera: String,
        @SerialName("auto_captured") val autoCaptured: Boolean,
        val liveness: DocumentLivenessEvidence? = null
    )

    /**
     * The NFC chip read.
     *
     * @property accessProtocol `pace` or `bac`.
     * @property accessKey `mrz` or `can`.
     * @property accessKeyFromPhoto The access key came from the MRZ read off the photo, not typed.
     * @property chipAuthentication `passed`, `failed` or `not_performed`.
     * @property activeAuthentication `passed`, `failed` or `not_performed`.
     */
    @Serializable
    data class ChipReadInfo(
        @SerialName("access_protocol") val accessProtocol: String,
        @SerialName("access_key") val accessKey: String,
        @SerialName("access_key_from_photo") val accessKeyFromPhoto: Boolean,
        @SerialName("chip_authentication") val chipAuthentication: String = "not_performed",
        @SerialName("active_authentication") val activeAuthentication: String = "not_performed",
        @SerialName("data_groups") val dataGroups: List<Int>
    )

    /** The `capture_context` form field: compact JSON, snake_case keys in sorted order, no nulls. */
    fun encodedJson(): String = sorted(json.encodeToJsonElement(serializer(), this)).toString()

    private companion object {
        val json = Json {
            encodeDefaults = true
            explicitNulls = false
        }

        fun sorted(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to sorted(it.value) })
            is JsonArray -> JsonArray(element.map(::sorted))
            else -> element
        }
    }
}

/**
 * The result of an on-device depth check during liveness: derived verdicts and rates only.
 *
 * @property sensor The depth sensor used.
 * @property framesAnalyzed Frames with a face that were measured.
 * @property framesWithDepth Of those, frames with usable depth.
 * @property reliefPassRate Share of usable frames that passed the relief check, 0-1.
 * @property sizePassRate Share of usable frames that passed the size check, 0-1.
 * @property coverage Share of the face covered by usable depth, 0-1.
 */
@Serializable
data class LivenessDepthEvidence(
    val sensor: String,
    val verdict: Verdict,
    @SerialName("frames_analyzed") val framesAnalyzed: Int,
    @SerialName("frames_with_depth") val framesWithDepth: Int,
    @SerialName("relief_pass_rate") val reliefPassRate: Double,
    @SerialName("size_pass_rate") val sizePassRate: Double,
    val coverage: Double? = null
) {
    @Serializable
    enum class Verdict {
        /** Consistent with a live face. */
        @SerialName("live") LIVE,
        /** Not consistent with a live face. */
        @SerialName("flat") FLAT,
        /** Not enough usable depth to decide. */
        @SerialName("inconclusive") INCONCLUSIVE
    }
}

/**
 * The result of the on-device document liveness check.
 *
 * @property tiltRangeDegrees Tilt range covered while capturing, in degrees.
 * @property tiltFrames Tilt frames captured and aligned to the document.
 * @property opticalVariability Score from the optical variability check, 0-1.
 * @property screenScore Score from the screen check, 0-1.
 * @property printScore Score from the print check, 0-1.
 */
@Serializable
data class DocumentLivenessEvidence(
    val verdict: Verdict,
    @SerialName("tilt_range_degrees") val tiltRangeDegrees: Double,
    @SerialName("tilt_frames") val tiltFrames: Int,
    @SerialName("optical_variability") val opticalVariability: Double,
    @SerialName("screen_score") val screenScore: Double,
    @SerialName("print_score") val printScore: Double,
    val reasons: List<String>
) {
    @Serializable
    enum class Verdict {
        @SerialName("genuine") GENUINE,
        @SerialName("suspicious") SUSPICIOUS,
        @SerialName("inconclusive") INCONCLUSIVE
    }
}
