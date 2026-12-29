package ai.tuteliq

import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The combined action of analyze(): the strongest of the results (#1994). All values are invented. */
class AnalyzeActionTest {

    private suspend fun analyzeWith(bullying: String, unsafe: String): String {
        val engine = MockEngine { request ->
            val action = if (request.url.encodedPath.endsWith("/bullying")) bullying else unsafe
            respond(
                """{"is_bullying":true,"bullying_type":[],"unsafe":true,"categories":[],"confidence":0.8,""" +
                    """"severity":"medium","rationale":"Invented.","recommended_action":"$action","risk_score":0.6}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = Tuteliq("test-api-key-12345", 5_000L, 1, 1L, "https://api.test", engine)
        return client.analyze("An invented message.").recommendedAction
    }

    private val cases = listOf(
        Triple("flag_for_review", "none", "flag_for_review"),
        Triple("none", "block", "block"),
        Triple("monitor", "flag_for_review", "flag_for_review"),
        Triple("supportive_outreach", "none", "supportive_outreach"),
        Triple("block", "immediate_intervention", "immediate_intervention"),
        Triple("flag_for_review", "block", "block"),
        Triple("monitor", "none", "monitor"),
        Triple("none", "none", "none"),
        // Another result asking for review is never routed to the support lane.
        Triple("supportive_outreach", "flag_for_review", "flag_for_review"),
        Triple("flag_for_review", "supportive_outreach", "flag_for_review"),
        // Spellings of older API versions.
        Triple("flag_for_moderator", "monitor", "flag_for_review"),
        Triple("no_action", "monitor", "monitor"),
        // An action this SDK does not know reaches a person.
        Triple("a_future_action", "monitor", "flag_for_review"),
    )

    @Test
    fun `analyze answers the strongest action of the results`() = runTest {
        val wrong = cases.mapNotNull { (bullying, unsafe, expected) ->
            val got = analyzeWith(bullying, unsafe)
            if (got == expected) null else "$bullying + $unsafe: expected $expected, got $got"
        }
        assertEquals(emptyList(), wrong)
    }
}
