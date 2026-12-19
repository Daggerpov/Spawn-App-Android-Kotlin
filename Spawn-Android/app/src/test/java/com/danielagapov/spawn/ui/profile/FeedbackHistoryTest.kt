package com.danielagapov.spawn.ui.profile

import com.danielagapov.spawn.core.model.DeviceTokenDTO
import com.danielagapov.spawn.core.model.FeedbackStatus
import com.danielagapov.spawn.core.model.FeedbackType
import com.danielagapov.spawn.core.model.MyFeedbackDTO
import com.danielagapov.spawn.core.network.SpawnJson
import kotlinx.serialization.builtins.ListSerializer
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackHistoryTest {
    @Test fun decodesTheBackendContract() {
        val json = """
            [{"id":"7607e342-d26e-486c-99fe-51ed6e003597","type":"FEATURE_REQUEST","message":"Dark mode please","status":"RESOLVED",
              "resolutionComment":"Added in 1.0.16","imageUrl":"https://cdn.example/a.jpg","submittedAt":"2026-12-01T10:15:30Z","resolvedAt":"2026-12-05T08:00:00.123Z","extra":1},
             {"id":"b","type":"BUG","message":"Crash","status":"PENDING","resolutionComment":null,"imageUrl":null,"submittedAt":"2026-12-02T10:15:30Z","resolvedAt":null}]
        """.trimIndent()
        val list = SpawnJson.decodeFromString(ListSerializer(MyFeedbackDTO.serializer()), json)
        assertEquals(2, list.size)
        assertEquals(FeedbackType.FEATURE_REQUEST, list[0].type)
        assertEquals(FeedbackStatus.RESOLVED, list[0].status)
        assertEquals("Added in 1.0.16", list[0].resolutionComment)
        assertEquals(FeedbackStatus.PENDING, list[1].status)
        assertNull(list[1].imageUrl)
    }

    @Test fun anUnknownStatusFallsBackInsteadOfBreakingTheList() {
        val json = """[{"id":"x","type":"SOMETHING_NEW","message":"m","status":"ARCHIVED"}]"""
        val list = SpawnJson.decodeFromString(ListSerializer(MyFeedbackDTO.serializer()), json)
        assertEquals(FeedbackStatus.PENDING, list.single().status)
        assertEquals(FeedbackType.GENERAL_FEEDBACK, list.single().type)
    }

    @Test fun labelsMatchTheSpec() {
        assertEquals("Bug", FeedbackType.BUG.label())
        assertEquals("Feature request", FeedbackType.FEATURE_REQUEST.label())
        assertEquals("Feedback", FeedbackType.GENERAL_FEEDBACK.label())
        assertEquals("Received", FeedbackStatus.PENDING.label())
        assertEquals("In progress", FeedbackStatus.IN_PROGRESS.label())
        assertEquals("Resolved", FeedbackStatus.RESOLVED.label())
    }

    @Test fun notesLoseTheirLinks() {
        assertEquals("Fixed in 1.0.16.", cleanResolutionNote("Fixed in 1.0.16 (https://github.com/o/r/pull/12)."))
        assertEquals("Fixed. See", cleanResolutionNote("Fixed. See https://github.com/o/r/pull/12"))
        assertEquals("Shipped", cleanResolutionNote("Shipped ( ) :"))
        assertEquals("Done and dusted", cleanResolutionNote("  Done   and\n dusted  "))
    }

    @Test fun aNoteThatWasOnlyALinkIsDropped() {
        assertNull(cleanResolutionNote("(https://github.com/o/r/pull/12)"))
        assertNull(cleanResolutionNote("https://github.com/o/r/pull/12"))
        assertNull(cleanResolutionNote("   "))
        assertNull(cleanResolutionNote(null))
    }

    @Test fun datesFollowTheDeviceZone() {
        val la = ZoneId.of("America/Los_Angeles")
        assertEquals("Dec 1, 2026", feedbackDate("2026-12-01T10:15:30Z", zone = la, locale = java.util.Locale.US))
        assertTrue(feedbackDate("2026-12-01T10:15:30Z", withTime = true, zone = la, locale = java.util.Locale.US).startsWith("Dec 1, 2026"))
        assertEquals("", feedbackDate(null))
        assertEquals("", feedbackDate("not a date"))
    }

    @Test fun deviceTokenSendsTheFeaturesList() {
        val body = SpawnJson.encodeToString(DeviceTokenDTO.serializer(), DeviceTokenDTO("t", "ANDROID", "u", listOf("feedback_history")))
        assertTrue(body, body.contains("\"features\":[\"feedback_history\"]"))
    }
}
