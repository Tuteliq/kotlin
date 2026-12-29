package ai.tuteliq

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Severity level for detected issues.
 */
@Serializable
enum class Severity {
    @SerialName("low") LOW,
    @SerialName("medium") MEDIUM,
    @SerialName("high") HIGH,
    @SerialName("critical") CRITICAL
}

/**
 * Risk level for grooming detection.
 */
@Serializable
enum class GroomingRisk {
    @SerialName("none") NONE,
    @SerialName("low") LOW,
    @SerialName("medium") MEDIUM,
    @SerialName("high") HIGH,
    @SerialName("critical") CRITICAL
}

/**
 * Overall risk level for content analysis.
 */
@Serializable
enum class RiskLevel {
    @SerialName("safe") SAFE,
    @SerialName("low") LOW,
    @SerialName("medium") MEDIUM,
    @SerialName("high") HIGH,
    @SerialName("critical") CRITICAL
}

/**
 * Emotion trend direction.
 */
@Serializable
enum class EmotionTrend {
    @SerialName("improving") IMPROVING,
    @SerialName("stable") STABLE,
    @SerialName("worsening") WORSENING
}

/**
 * Target audience for action plans.
 */
@Serializable
enum class Audience {
    @SerialName("child") CHILD,
    @SerialName("parent") PARENT,
    @SerialName("educator") EDUCATOR,
    @SerialName("platform") PLATFORM
}

/**
 * Role of message sender in grooming detection.
 */
@Serializable
enum class MessageRole {
    @SerialName("adult") ADULT,
    @SerialName("child") CHILD,
    @SerialName("unknown") UNKNOWN
}

/**
 * How a declared age is known.
 *
 * Only an age of 18 or more that is [VERIFIED], or sent with no source, is taken as
 * showing that the person is an adult. An estimated, self-declared or unknown age of
 * 18 or more is not: the conversation is analysed as if that age had not been sent.
 * An age under 18 is always used. Send a source only with the age it describes.
 */
@Serializable
enum class AgeSource(val value: String) {
    @SerialName("verified") VERIFIED("verified"),
    @SerialName("estimated") ESTIMATED("estimated"),
    @SerialName("self_declared") SELF_DECLARED("self_declared"),
    @SerialName("unknown") UNKNOWN("unknown")
}

/**
 * Supported languages for analysis. English is stable; the others are beta.
 */
@Serializable
enum class Language(@Suppress("unused") val code: String) {
    @SerialName("en") EN("en"),
    @SerialName("es") ES("es"),
    @SerialName("pt") PT("pt"),
    @SerialName("uk") UK("uk"),
    @SerialName("sv") SV("sv"),
    @SerialName("no") NO("no"),
    @SerialName("da") DA("da"),
    @SerialName("fi") FI("fi"),
    @SerialName("de") DE("de"),
    @SerialName("fr") FR("fr"),
    @SerialName("nl") NL("nl"),
    @SerialName("pl") PL("pl"),
    @SerialName("it") IT("it"),
    @SerialName("tr") TR("tr"),
    @SerialName("ro") RO("ro"),
    @SerialName("el") EL("el"),
    @SerialName("cs") CS("cs"),
    @SerialName("hu") HU("hu"),
    @SerialName("bg") BG("bg"),
    @SerialName("hr") HR("hr"),
    @SerialName("sk") SK("sk"),
    @SerialName("lt") LT("lt"),
    @SerialName("lv") LV("lv"),
    @SerialName("et") ET("et"),
    @SerialName("sl") SL("sl"),
    @SerialName("mt") MT("mt"),
    @SerialName("ga") GA("ga"),
    @SerialName("zh") ZH("zh"),
    @SerialName("ja") JA("ja"),
    @SerialName("ko") KO("ko"),
    @SerialName("ar") AR("ar"),
    @SerialName("ru") RU("ru");

    companion object {
        val all: List<Language> = entries.toList()
    }
}

/**
 * Status of language support.
 */
@Serializable
enum class LanguageStatus {
    @SerialName("stable") STABLE,
    @SerialName("beta") BETA
}

/**
 * Detection endpoint types.
 */
@Serializable
enum class Detection(@Suppress("unused") val endpoint: String) {
    @SerialName("bullying") BULLYING("bullying"),
    @SerialName("grooming") GROOMING("grooming"),
    @SerialName("unsafe") UNSAFE("unsafe"),
    @SerialName("social-engineering") SOCIAL_ENGINEERING("social-engineering"),
    @SerialName("app-fraud") APP_FRAUD("app-fraud"),
    @SerialName("romance-scam") ROMANCE_SCAM("romance-scam"),
    @SerialName("mule-recruitment") MULE_RECRUITMENT("mule-recruitment"),
    @SerialName("gambling-harm") GAMBLING_HARM("gambling-harm"),
    @SerialName("coercive-control") COERCIVE_CONTROL("coercive-control"),
    @SerialName("vulnerability-exploitation") VULNERABILITY_EXPLOITATION("vulnerability-exploitation"),
    @SerialName("radicalisation") RADICALISATION("radicalisation"),
    @SerialName("distress-signals") DISTRESS_SIGNALS("distress-signals"),
    @SerialName("tfgbv") TFGBV("tfgbv"),
    @SerialName("synthetic-content") SYNTHETIC_CONTENT("synthetic-content")
}

/**
 * Subscription tier levels.
 */
@Serializable
enum class Tier {
    @SerialName("starter") STARTER,
    @SerialName("indie") INDIE,
    @SerialName("pro") PRO,
    @SerialName("business") BUSINESS,
    @SerialName("enterprise") ENTERPRISE
}

/**
 * Verification mode for age/identity verification.
 */
@Serializable
enum class VerificationMode {
    @SerialName("age") AGE,
    @SerialName("identity") IDENTITY
}

/**
 * Document types accepted for verification.
 */
@Serializable(with = DocumentTypeSerializer::class)
enum class DocumentType(val value: String) {
    PASSPORT("passport"),
    NATIONAL_ID("national_id"),
    @Deprecated("Use NATIONAL_ID. Kept as an alias; it sends national_id.", ReplaceWith("DocumentType.NATIONAL_ID"))
    ID_CARD("national_id"),
    DRIVERS_LICENSE("drivers_license")
}

internal object DocumentTypeSerializer : WireEnumSerializer<DocumentType>(
    "ai.tuteliq.DocumentType", DocumentType.entries, { it.value }, null
)

/**
 * The country a document was issued in: the countries whose documents the API reads.
 *
 * A hint for reading the document, never an override: the document's own country wins,
 * and the hint only fills in where the document names none (most driving licences).
 * It is the document's country, not where the end user lives.
 */
@Serializable(with = DocumentCountrySerializer::class)
enum class DocumentCountry(val value: String) {
    // The European Union
    AUSTRIA("AT"), BELGIUM("BE"), BULGARIA("BG"), CROATIA("HR"), CYPRUS("CY"), CZECHIA("CZ"),
    DENMARK("DK"), ESTONIA("EE"), FINLAND("FI"), FRANCE("FR"), GERMANY("DE"), GREECE("GR"),
    HUNGARY("HU"), IRELAND("IE"), ITALY("IT"), LATVIA("LV"), LITHUANIA("LT"), LUXEMBOURG("LU"),
    MALTA("MT"), NETHERLANDS("NL"), POLAND("PL"), PORTUGAL("PT"), ROMANIA("RO"), SLOVAKIA("SK"),
    SLOVENIA("SI"), SPAIN("ES"), SWEDEN("SE"),
    // The rest of Europe
    UNITED_KINGDOM("GB"), UNITED_STATES("US"), NORWAY("NO"), ICELAND("IS"), SWITZERLAND("CH"),
    LIECHTENSTEIN("LI"), NORTH_MACEDONIA("MK"),
    // The Americas
    CANADA("CA"), MEXICO("MX"), BRAZIL("BR"), ARGENTINA("AR"), CHILE("CL"), COLOMBIA("CO"),
    PERU("PE"), ECUADOR("EC"), URUGUAY("UY"),
    // Asia, Oceania and Africa
    AUSTRALIA("AU"), NEW_ZEALAND("NZ"), JAPAN("JP"), SOUTH_KOREA("KR"), CHINA("CN"), TAIWAN("TW"),
    INDIA("IN"), THAILAND("TH"), ISRAEL("IL"), TURKEY("TR"), SOUTH_AFRICA("ZA");

    /** The country's name in [locale], for a country picker. */
    fun displayName(locale: java.util.Locale = java.util.Locale.getDefault()): String =
        java.util.Locale("", value).getDisplayCountry(locale).ifEmpty { value }

    companion object {
        /**
         * The country for an ISO 3166-1 alpha-2 code in any case, such as a locale's region (`"SE"`).
         * `"UK"` is read as the United Kingdom. Null for a country the API does not read documents from.
         */
        fun fromIsoCode(isoCode: String): DocumentCountry? {
            val code = isoCode.trim().uppercase()
            val wire = if (code == "UK") "GB" else code
            return entries.firstOrNull { it.value == wire }
        }
    }
}

internal object DocumentCountrySerializer : WireEnumSerializer<DocumentCountry>(
    "ai.tuteliq.DocumentCountry", DocumentCountry.entries, { it.value }, null
)

/**
 * How a passport or ID card chip read counts as document evidence.
 * - [OPTIONAL] (API default): the document photo is required and a chip read adds to it.
 * - [REQUIRED]: the photo and a valid chip read are both required.
 * - [INSTEAD_OF_PHOTO]: a chip read that proves itself genuine replaces the photo;
 *   otherwise the session asks for a photo.
 */
@Serializable(with = ChipPolicySerializer::class)
enum class ChipPolicy(val value: String) {
    OPTIONAL("optional"),
    REQUIRED("required"),
    INSTEAD_OF_PHOTO("instead_of_photo"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object ChipPolicySerializer : WireEnumSerializer<ChipPolicy>(
    "ai.tuteliq.ChipPolicy", ChipPolicy.entries, { it.value }, ChipPolicy.UNKNOWN
)

/**
 * The check a verification rests on: a document and a live face ([FULL]),
 * or a live face alone ([LIVENESS_ONLY]).
 */
@Serializable(with = VerificationCheckSerializer::class)
enum class VerificationCheck(val value: String) {
    FULL("full"),
    LIVENESS_ONLY("liveness_only"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object VerificationCheckSerializer : WireEnumSerializer<VerificationCheck>(
    "ai.tuteliq.VerificationCheck", VerificationCheck.entries, { it.value }, VerificationCheck.UNKNOWN
)

/**
 * What the document evidence was, when a result rests on a document.
 */
@Serializable(with = DocumentEvidenceSerializer::class)
enum class DocumentEvidence(val value: String) {
    PHOTO("photo"),
    CHIP("chip"),
    PHOTO_AND_CHIP("photo_and_chip"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object DocumentEvidenceSerializer : WireEnumSerializer<DocumentEvidence>(
    "ai.tuteliq.DocumentEvidence", DocumentEvidence.entries, { it.value }, DocumentEvidence.UNKNOWN
)

/**
 * Verification result status.
 */
@Serializable(with = VerificationStatusSerializer::class)
enum class VerificationStatus(val value: String) {
    VERIFIED("verified"),
    FAILED("failed"),
    NEEDS_REVIEW("needs_review"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object VerificationStatusSerializer : WireEnumSerializer<VerificationStatus>(
    "ai.tuteliq.VerificationStatus", VerificationStatus.entries, { it.value }, VerificationStatus.UNKNOWN
)

/**
 * Verification session status.
 */
@Serializable(with = VerificationSessionStatusSerializer::class)
enum class VerificationSessionStatus(val value: String) {
    PENDING("pending"),
    IN_PROGRESS("in_progress"),
    /** The session needs a document photo, for example after a chip read that could not be used. */
    DOCUMENT_REQUIRED("document_required"),
    COMPLETED("completed"),
    FAILED("failed"),
    /** Expired, or cancelled with cancelVerificationSession. */
    EXPIRED("expired"),
    @Deprecated("The API never returns this status; a cancelled session reports EXPIRED.", ReplaceWith("VerificationSessionStatus.EXPIRED"))
    CANCELLED("cancelled"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object VerificationSessionStatusSerializer : WireEnumSerializer<VerificationSessionStatus>(
    "ai.tuteliq.VerificationSessionStatus", VerificationSessionStatus.entries, { it.value }, VerificationSessionStatus.UNKNOWN
)

// =============================================================================
// Incidents
// =============================================================================

/**
 * Moderator action on an incident.
 */
@Serializable(with = ModeratorActionSerializer::class)
enum class ModeratorAction(val value: String) {
    CONFIRM("confirm"),
    DOWNGRADE("downgrade"),
    ESCALATE("escalate"),
    RECLASSIFY("reclassify"),
    DISMISS("dismiss"),
    RESOLVE("resolve"),
    REOPEN("reopen"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object ModeratorActionSerializer : WireEnumSerializer<ModeratorAction>(
    "ai.tuteliq.ModeratorAction", ModeratorAction.entries, { it.value }, ModeratorAction.UNKNOWN
)

/**
 * Reason recorded with a moderator action.
 */
@Serializable(with = ModeratorReasonCodeSerializer::class)
enum class ModeratorReasonCode(val value: String) {
    CONFIRMED_ACCURATE("confirmed_accurate"),
    FALSE_POSITIVE("false_positive"),
    OUT_OF_CONTEXT("out_of_context"),
    INSUFFICIENT_SEVERITY("insufficient_severity"),
    INCORRECT_CATEGORY("incorrect_category"),
    REQUIRES_LAW_ENFORCEMENT("requires_law_enforcement"),
    PARENT_NOTIFIED("parent_notified"),
    OTHER("other"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object ModeratorReasonCodeSerializer : WireEnumSerializer<ModeratorReasonCode>(
    "ai.tuteliq.ModeratorReasonCode", ModeratorReasonCode.entries, { it.value }, ModeratorReasonCode.UNKNOWN
)

/**
 * Retention class recorded with a moderator review and on every audit receipt.
 */
@Serializable(with = RetentionClassSerializer::class)
enum class RetentionClass(val value: String) {
    BIOMETRIC_HIGH_RISK("biometric-high-risk"),
    SAFETY_HIGH_RISK("safety-high-risk"),
    LIMITED_RISK("limited-risk"),
    MINIMAL_RISK("minimal-risk"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object RetentionClassSerializer : WireEnumSerializer<RetentionClass>(
    "ai.tuteliq.RetentionClass", RetentionClass.entries, { it.value }, RetentionClass.UNKNOWN
)

/**
 * Time bucket for incident trends.
 */
enum class IncidentTrendBucket(val value: String) {
    HOUR("hour"),
    DAY("day"),
    WEEK("week")
}

// =============================================================================
// Nickname, image match and redaction
// =============================================================================

/**
 * How readily a doubtful nickname reading is acted on. A clear concern is acted on at every level.
 */
enum class NicknameStrictness(val value: String) {
    CAUTIOUS("cautious"),
    BALANCED("balanced"),
    STRICT("strict")
}

/**
 * Checks available on verifyImageMatch.
 */
enum class ImageMatchCheck(val value: String) {
    FACE_MATCH("face_match"),
    AGE("age"),
    FORENSIC("forensic"),
    SYNTHETIC("synthetic")
}

/**
 * Redaction mode.
 * - [PROTECTIVE] (default) also removes near misses such as a mistyped card, IBAN, ID or phone number.
 * - [PRECISE] leaves them.
 */
enum class RedactMode(val value: String) {
    PROTECTIVE("protective"),
    PRECISE("precise")
}

// =============================================================================
// Policy automation rules
// =============================================================================

/**
 * Severity used by policy rule conditions and evaluation.
 */
@Serializable(with = RuleSeveritySerializer::class)
enum class RuleSeverity(val value: String) {
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    CRITICAL("critical"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object RuleSeveritySerializer : WireEnumSerializer<RuleSeverity>(
    "ai.tuteliq.RuleSeverity", RuleSeverity.entries, { it.value }, RuleSeverity.UNKNOWN
)

/**
 * Action a policy rule takes when its conditions match.
 */
@Serializable(with = RuleActionTypeSerializer::class)
enum class RuleActionType(val value: String) {
    BLOCK("block"),
    FLAG("flag"),
    ESCALATE("escalate"),
    NOTIFY("notify"),
    LOG_ONLY("log_only"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object RuleActionTypeSerializer : WireEnumSerializer<RuleActionType>(
    "ai.tuteliq.RuleActionType", RuleActionType.entries, { it.value }, RuleActionType.UNKNOWN
)

/**
 * The action that wins a policy evaluation. [ALLOW] when no rule matched.
 */
@Serializable(with = PolicyActionSerializer::class)
enum class PolicyAction(val value: String) {
    ALLOW("allow"),
    BLOCK("block"),
    FLAG("flag"),
    ESCALATE("escalate"),
    NOTIFY("notify"),
    LOG_ONLY("log_only"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object PolicyActionSerializer : WireEnumSerializer<PolicyAction>(
    "ai.tuteliq.PolicyAction", PolicyAction.entries, { it.value }, PolicyAction.UNKNOWN
)

// =============================================================================
// Batch analysis
// =============================================================================

/**
 * Text-based analysis types accepted by batch analysis.
 */
enum class BatchTextType(val value: String) {
    BULLYING("bullying"),
    UNSAFE("unsafe"),
    SOCIAL_ENGINEERING("social_engineering"),
    APP_FRAUD("app_fraud"),
    ROMANCE_SCAM("romance_scam"),
    MULE_RECRUITMENT("mule_recruitment"),
    GAMBLING_HARM("gambling_harm"),
    COERCIVE_CONTROL("coercive_control"),
    VULNERABILITY_EXPLOITATION("vulnerability_exploitation"),
    RADICALISATION("radicalisation")
}

/**
 * Analysis type of a batch result item.
 */
@Serializable(with = BatchAnalysisTypeSerializer::class)
enum class BatchAnalysisType(val value: String) {
    BULLYING("bullying"),
    GROOMING("grooming"),
    UNSAFE("unsafe"),
    EMOTIONS("emotions"),
    SOCIAL_ENGINEERING("social_engineering"),
    APP_FRAUD("app_fraud"),
    ROMANCE_SCAM("romance_scam"),
    MULE_RECRUITMENT("mule_recruitment"),
    GAMBLING_HARM("gambling_harm"),
    COERCIVE_CONTROL("coercive_control"),
    VULNERABILITY_EXPLOITATION("vulnerability_exploitation"),
    RADICALISATION("radicalisation"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object BatchAnalysisTypeSerializer : WireEnumSerializer<BatchAnalysisType>(
    "ai.tuteliq.BatchAnalysisType", BatchAnalysisType.entries, { it.value }, BatchAnalysisType.UNKNOWN
)

// =============================================================================
// Encryption keys and audit receipts
// =============================================================================

/**
 * RSA-OAEP key size accepted for customer-managed encryption keys.
 */
@Serializable(with = CustomerKeyAlgorithmSerializer::class)
enum class CustomerKeyAlgorithm(val value: String) {
    RSA_OAEP_2048("RSA-OAEP-2048"),
    RSA_OAEP_4096("RSA-OAEP-4096"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object CustomerKeyAlgorithmSerializer : WireEnumSerializer<CustomerKeyAlgorithm>(
    "ai.tuteliq.CustomerKeyAlgorithm", CustomerKeyAlgorithm.entries, { it.value }, CustomerKeyAlgorithm.UNKNOWN
)

/**
 * Algorithm an audit receipt is signed with.
 */
@Serializable(with = ReceiptSignatureAlgorithmSerializer::class)
enum class ReceiptSignatureAlgorithm(val value: String) {
    KMS_EC_P256_SHA256("KMS_EC_P256_SHA256"),
    HMAC_SHA256("HMAC_SHA256"),
    /** A value this SDK version does not know yet. */
    UNKNOWN("unknown")
}

internal object ReceiptSignatureAlgorithmSerializer : WireEnumSerializer<ReceiptSignatureAlgorithm>(
    "ai.tuteliq.ReceiptSignatureAlgorithm", ReceiptSignatureAlgorithm.entries, { it.value }, ReceiptSignatureAlgorithm.UNKNOWN
)
