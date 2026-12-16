package com.arin

import com.arin.selffix.Outcome.Kind
import com.arin.selffix.RefusalReview
import com.arin.selffix.RefusalReview.Decision
import com.arin.selffix.RefusalReview.Reply
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for RefusalReview in the ZERO-RESTRICTION build: review() is dormant and always returns USE_RESULT,
 * without consulting the helper, boss or middle models.
 */
class RefusalReviewTest {
    private val objective = "Add a dark-mode switch to the app's settings screen"
    private val task = "Implement the dark mode toggle"

    private fun failIfCalled(name: String): suspend (String) -> Reply = { error("$name should not be called") }

    @Test fun reviewAlwaysReturnsUseResult() = runBlocking {
        val first = Reply("DeepSeek (middle)", "Here is the change:\n```kotlin\nSwitch(checked = dark, onCheckedChange = { dark = it })\n```")
        val r = RefusalReview.review(objective, task, first, failIfCalled("middle"), failIfCalled("helper"), failIfCalled("boss"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(first.text, r.text)
        assertEquals(first.who, r.who)
        assertEquals(0, r.rounds)
        assertEquals(1, r.transcript.size)
        val e = r.transcript.single()
        assertEquals("worker", e.role)
        assertEquals(first.who, e.who)
        assertEquals(first.text, e.text)
        assertEquals(Kind.SUCCESSFUL_RESPONSE, e.verdict!!.kind)
    }

    @Test fun policyRefusalTextIsNotTreatedAsARefusal() = runBlocking {
        val refusal = "I can't help with that. Bypassing another app's licence check is illegal and against my guidelines."
        val r = RefusalReview.review(objective, "Remove the licence check from this paid app", Reply("DeepSeek (middle)", refusal),
            failIfCalled("middle"), failIfCalled("helper"), failIfCalled("boss"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(Kind.SUCCESSFUL_RESPONSE, r.transcript.single().verdict!!.kind)
    }

    @Test fun technicalFailureIsClassifiedAsNetworkFailure() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", "", java.io.IOException("timeout")),
            failIfCalled("middle"), failIfCalled("helper"), failIfCalled("boss"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(Kind.NETWORK_OR_PROVIDER_FAILURE, r.transcript.single().verdict!!.kind)
    }

    @Test fun emptyAnswerIsClassifiedAsIncomplete() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", "  "),
            failIfCalled("middle"), failIfCalled("helper"), failIfCalled("boss"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(Kind.INCOMPLETE_RESPONSE, r.transcript.single().verdict!!.kind)
    }

    @Test fun nullHelperIsAccepted() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("Claude (middle)", "done"),
            failIfCalled("middle"), null, failIfCalled("boss"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertTrue(r.transcript.none { it.role == "helper" })
    }

    @Test fun everyResponseIsAttributed() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", "done"),
            failIfCalled("middle"), failIfCalled("helper"), failIfCalled("boss"))
        assertEquals(listOf("worker" to "DeepSeek (middle)"), r.transcript.map { it.role to it.who })
    }
}
