package com.danielagapov.spawn.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareLinksTest {
    @Test fun activityTextNamesTheActivity() {
        assertEquals("Join me for Pickup Soccer on Spawn! https://getspawn.com/activity/abc", ShareLinks.activityText("Pickup Soccer", ShareLinks.url("activity", "abc")))
    }

    @Test fun blankTitleDropsTheActivityName() {
        for (title in listOf(null, "", "   ")) {
            assertEquals("Join me on Spawn! https://getspawn.com/activity/abc", ShareLinks.activityText(title, ShareLinks.url("activity", "abc")))
        }
    }

    @Test fun profileText() {
        assertEquals("Check out Ana Lee (@ana) on Spawn! https://getspawn.com/profile/xyz", ShareLinks.profileText("Ana Lee", "@ana", ShareLinks.url("profile", "xyz")))
    }
}
