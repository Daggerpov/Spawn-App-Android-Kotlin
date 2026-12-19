package com.danielagapov.spawn.core.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeepLinkPushTest {
    private val id = "7607e342-d26e-486c-99fe-51ed6e003597"
    private fun push(vararg data: Pair<String, String>) = DeepLink.fromPush(data.toMap()::get)

    @Test fun activityPushesOpenTheActivity() {
        for (type in listOf("activity_invite", "activity_update", "activity_participation", "activity_participation_revoked")) {
            assertEquals(type, DeepLink.PushActivity(id, chat = false), push("type" to type, "activityId" to id))
        }
    }

    @Test fun newCommentOpensTheChatroom() {
        assertEquals(DeepLink.PushActivity(id, chat = true), push("type" to "new_comment", "activityId" to id, "senderId" to "x"))
    }

    @Test fun friendPushesOpenTheFriendsTab() {
        assertEquals(DeepLink.PushFriends, push("type" to "friend-request", "senderId" to id))
        assertEquals(DeepLink.PushFriends, push("type" to "friend-accepted", "receiverId" to id))
    }

    @Test fun feedbackResolvedOpensYourFeedback() {
        assertEquals(DeepLink.PushFeedback, push("type" to "feedback_resolved", "feedbackId" to id))
        assertEquals(DeepLink.PushFeedback, push("type" to "Feedback_Resolved"))
    }

    @Test fun incompletePushesOpenNothing() {
        assertNull(push())
        assertNull(push("type" to "activity_invite"))
        assertNull(push("type" to "activity_invite", "activityId" to "not-a-uuid"))
        assertNull(push("type" to "push_registration"))
        assertNull(push("type" to "welcome", "activityId" to id))
    }
}
