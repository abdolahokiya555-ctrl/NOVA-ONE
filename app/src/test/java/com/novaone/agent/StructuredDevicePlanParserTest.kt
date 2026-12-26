package com.novaone.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuredDevicePlanParserTest {
    @Test fun mapsStructuredYouTubeSearchToReviewedActions() {
        val parsed = StructuredDevicePlanParser.parse(
            """{"understood":true,"clarification":"","actions":[{"kind":"search_youtube","value":"Kotlin basics"}]}"""
        )
        assertEquals(
            listOf(
                "app:youtube",
                "a11y:click:Search|بحث",
                "a11y:type:Kotlin basics",
                "a11y:ime_enter"
            ),
            parsed.actions
        )
        assertTrue(parsed.clarification == null)
    }

    @Test fun refusesUnknownActionsInsteadOfExecutingPartialPlan() {
        val parsed = StructuredDevicePlanParser.parse(
            """{"understood":true,"clarification":"","actions":[{"kind":"open_app","value":"YouTube"},{"kind":"run_shell","value":"anything"}]}"""
        )
        assertTrue(parsed.actions.isEmpty())
        assertFalse(parsed.clarification.isNullOrBlank())
    }

    @Test fun returnsClarificationWhenModelCannotResolveTheRequest() {
        val parsed = StructuredDevicePlanParser.parse(
            """{"understood":false,"clarification":"شنو هو التطبيق المقصود؟","actions":[]}"""
        )
        assertTrue(parsed.actions.isEmpty())
        assertEquals("شنو هو التطبيق المقصود؟", parsed.clarification)
    }

    @Test fun sensitiveClicksRemainConfirmationGatedAfterModelPlanning() {
        val parsed = StructuredDevicePlanParser.parse(
            """{"understood":true,"clarification":"","actions":[{"kind":"click","value":"Send"}]}"""
        )
        val plan = DeviceTaskPlanFactory.create(
            planId = "model_sensitive",
            request = "Send the message",
            actions = parsed.actions
        ) ?: throw AssertionError("Expected a validated plan")
        assertTrue(plan.steps.single().requiresConfirmation)
    }

    @Test fun rejectsMalformedJsonAndEmptyPlans() {
        assertTrue(StructuredDevicePlanParser.parse("not json").actions.isEmpty())
        assertTrue(
            StructuredDevicePlanParser.parse(
                """{"understood":true,"clarification":"","actions":[]}"""
            ).actions.isEmpty()
        )
    }
}
