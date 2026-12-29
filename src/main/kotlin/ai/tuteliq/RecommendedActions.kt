package ai.tuteliq

/** Combining recommended actions: the strongest of several results, as the API orders them. */
object RecommendedActions {
    /** Weakest to strongest. */
    private val rank = mapOf(
        "none" to 0,
        "monitor" to 1,
        "flag_for_review" to 2,
        "block" to 3,
        "immediate_intervention" to 4,
        // Returned in place of flag_for_review for a disclosure of a harm happening now, only to a caller that
        // asked for supportive outreach: a person should still respond, with support rather than enforcement.
        "supportive_outreach" to 2,
    )

    /**
     * Spellings older API versions used for the same rungs. The SDK and the API are released separately, so a
     * current SDK can talk to an older deployment; mapping these keeps a review from being silently downgraded.
     */
    private val legacy = mapOf(
        "no_action" to "none",
        "flag_for_moderator" to "flag_for_review",
    )

    /**
     * The strongest of the given actions. Absent values are skipped and older spellings mapped; an action this
     * SDK does not know counts as `flag_for_review`, so a verdict from a newer API reaches a person.
     */
    fun strongest(actions: Iterable<String?>): String {
        var best = "none"
        for (raw in actions) {
            if (raw == null) continue
            val action = if (raw in rank) raw else legacy[raw] ?: "flag_for_review"
            val a = rank.getValue(action)
            val b = rank.getValue(best)
            // On a tie with supportive_outreach, flag_for_review wins: another result asking for review must not
            // be routed to the support lane.
            if (a > b || (a == b && action == "flag_for_review")) best = action
        }
        return best
    }
}
