package com.danielagapov.spawn.ui.navigation

import com.danielagapov.spawn.core.network.ApiException
import com.danielagapov.spawn.core.session.DeepLink
import java.io.IOException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Test

class LinkFailureMessageTest {
    private val id = "0a0e8d3c-4a4b-4a4e-9b0a-2f6d5d0f6a11"
    private val push = DeepLink.PushActivity(id, chat = false)

    @Test fun deletedActivityPushSaysDeletedOrEnded() {
        assertEquals("This activity was deleted or has ended", linkFailureMessage(push, ApiException(404, "Not found")))
        assertEquals("This activity was deleted or has ended", linkFailureMessage(DeepLink.Activity(id), ApiException(410, "Gone")))
    }

    @Test fun olderBackendEmptyListReplyReadsAsDeleted() {
        assertEquals("This activity was deleted or has ended", linkFailureMessage(push, SerializationException("Expected start of the object '{', but had '[' instead")))
    }

    @Test fun deletedProfileKeepsItsOwnWording() {
        assertEquals("This profile is no longer available", linkFailureMessage(DeepLink.Profile(id), ApiException(404, "Not found")))
    }

    @Test fun activityTheServerCantLoadReadsAsDeletedOrEnded() {
        val message = "Couldn't load this activity. It may have been deleted or has ended."
        assertEquals(message, linkFailureMessage(push, ApiException(500, "boom")))
        assertEquals(message, linkFailureMessage(DeepLink.Activity(id), ApiException(503, "down")))
    }

    @Test fun offlineAndProfileServerErrorsStayRetryable() {
        assertEquals("Couldn't open that link. Check your connection and try again.", linkFailureMessage(push, IOException("timeout")))
        assertEquals("Couldn't open that link. Try again in a bit.", linkFailureMessage(DeepLink.Profile(id), ApiException(500, "boom")))
        assertEquals("Couldn't open that link. Try again in a bit.", linkFailureMessage(push, ApiException(429, "slow down")))
    }
}
