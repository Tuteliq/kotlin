package ai.tuteliq.verification

import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.UUID

/**
 * Builds the `liveness_token` the server validates against its signed challenge.
 *
 * The server checks that the token answers the challenge it issued, in its order and
 * timing. The builder keeps a token within those rules: it records completions in order,
 * paced, never in the future, and refuses an expired token. Timestamps are sent on the
 * server's clock when [clockOffsetMillis] is known, which [VerificationSessionClient.startLiveness]
 * sets; creating the builder after the challenge was fetched keeps [createdAt] after its issue time.
 *
 * All times are epoch milliseconds. Not thread-safe: drive it from one coroutine.
 *
 * @param createdAtMillis When the liveness capture started, on the device's clock.
 * @property clockOffsetMillis Server clock minus device clock. Added to every timestamp sent.
 */
class LivenessTokenBuilder(
    val challenge: LivenessChallenge,
    createdAtMillis: Long,
    val clockOffsetMillis: Long = 0,
    id: UUID = UUID.randomUUID()
) {
    /** One recorded step, on the server's clock. */
    data class Completion(val type: String, val completedAt: Long)

    val id: String = id.toString().lowercase()

    /** When the capture started, on the server's clock. */
    val createdAt: Long = createdAtMillis + clockOffsetMillis

    private val recorded = mutableListOf<Completion>()

    /** The steps recorded so far, in order. */
    val completions: List<Completion> get() = recorded.toList()

    /** The challenge to run next, or null when all are done. */
    val nextChallenge: String? get() = challenge.challenges.getOrNull(recorded.size)

    val isComplete: Boolean get() = nextChallenge == null

    /**
     * The earliest moment, on the device's clock, the next completion may be recorded. Wait
     * until then before accepting the next prompt: recording a completion later than it
     * happened works against the server's checks.
     */
    val earliestNextCompletion: Long
        get() = (recorded.lastOrNull()?.completedAt ?: createdAt) + MINIMUM_STEP_INTERVAL_MILLIS - clockOffsetMillis

    /**
     * Records that the next challenge passed at [atMillis] (device clock). A time in the
     * future is refused: it would put a timestamp after the server's "now".
     *
     * @throws VerificationException.LivenessFailed when out of order, in the future or too soon.
     */
    fun complete(type: String, atMillis: Long, nowMillis: Long = System.currentTimeMillis()) {
        if (type != nextChallenge) {
            throw VerificationException.LivenessFailed("Challenge $type completed out of order")
        }
        if (atMillis > nowMillis + FUTURE_TOLERANCE_MILLIS) {
            throw VerificationException.LivenessFailed("Challenge $type completed in the future")
        }
        if (atMillis < earliestNextCompletion) {
            throw VerificationException.LivenessFailed("Challenge $type completed too soon after the previous step")
        }
        recorded += Completion(type, atMillis + clockOffsetMillis)
    }

    /** Whether the token (or its challenge) is too old to be accepted at [atMillis] (device clock). */
    fun isExpired(atMillis: Long = System.currentTimeMillis()): Boolean {
        val now = atMillis + clockOffsetMillis
        return now - createdAt > MAXIMUM_AGE_MILLIS || now > challenge.expiresAt
    }

    /**
     * The JSON string sent as `liveness_token`.
     *
     * @throws VerificationException.LivenessFailed when incomplete, or once the token or its challenge has expired.
     */
    fun encoded(atMillis: Long = System.currentTimeMillis()): String {
        if (!isComplete) throw VerificationException.LivenessFailed("Liveness sequence incomplete")
        if (isExpired(atMillis)) throw VerificationException.LivenessFailed("The liveness challenge expired. Start again.")
        // Keys in sorted order, as every Tuteliq SDK sends them.
        return buildJsonObject {
            putJsonArray("challenges") {
                recorded.forEach {
                    addJsonObject {
                        put("completedAt", it.completedAt)
                        put("passed", true)
                        put("type", it.type)
                    }
                }
            }
            put("createdAt", createdAt)
            put("id", id)
            put("nonce", challenge.nonce)
            put("nonceExpiresAt", challenge.expiresAt)
            put("signature", challenge.signature)
        }.toString()
    }

    override fun toString(): String =
        "LivenessTokenBuilder(id=$id, steps=${recorded.size}/${challenge.challenges.size}, signature=<redacted>)"

    companion object {
        /** Gap enforced between steps. */
        const val MINIMUM_STEP_INTERVAL_MILLIS = 550L

        /** Age after which the token is no longer sent. */
        const val MAXIMUM_AGE_MILLIS = 280_000L

        /** Clock rounding allowed when checking that a completion is not in the future. */
        internal const val FUTURE_TOLERANCE_MILLIS = 250L
    }
}
