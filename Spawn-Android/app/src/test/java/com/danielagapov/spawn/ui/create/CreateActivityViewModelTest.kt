package com.danielagapov.spawn.ui.create

import com.danielagapov.spawn.core.model.ActivityTypeDTO
import com.danielagapov.spawn.core.model.MinimalFriendDTO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CreateActivityViewModelTest {
    private fun CreateActivityViewModel.startAt(t: LocalDateTime) {
        dayOffset = if (t.toLocalDate() == LocalDate.now()) 0 else 1
        pm = t.hour >= 12
        hour12 = if (t.hour % 12 == 0) 12 else t.hour % 12
        minute = t.minute
    }

    /** Skips a case whose time would fall on yesterday (the picker only offers today and tomorrow). */
    private fun minutesAgo(m: Long): LocalDateTime {
        val t = LocalDateTime.now().minusMinutes(m)
        assumeTrue(t.toLocalDate() == LocalDate.now())
        return t
    }

    @Test
    fun startingNowOrWithinTheLastHourIsFine() {
        val vm = CreateActivityViewModel()
        for (m in listOf(0L, 1L, 15L, 45L, 58L)) {
            vm.startAt(minutesAgo(m))
            assertTrue("$m min ago", vm.timeIsValid())
            assertNull("$m min ago", vm.timeError())
        }
    }

    @Test
    fun startingMoreThanAnHourAgoIsBlocked() {
        val vm = CreateActivityViewModel()
        vm.startAt(minutesAgo(62))
        assertFalse(vm.timeIsValid())
        assertEquals("Pick a start time within the last hour or later.", vm.timeError())
    }

    @Test
    fun anActivityThatWouldAlreadyBeOverIsBlocked() {
        val vm = CreateActivityViewModel()
        vm.startAt(minutesAgo(45))
        vm.duration = Duration.ThirtyMinutes
        assertTrue(vm.timeIsValid())
        assertFalse(vm.endIsValid())
        vm.duration = Duration.OneHour
        assertNull(vm.timeError())
    }

    @Test
    fun invitesAreTheTypesFriendsEvenIfTheFriendsListHasNotCaughtUp() {
        // The friends list here is empty (not loaded yet / stale); a friend added to the type must still be invited.
        val sam = MinimalFriendDTO("sam-id", "sam", "Sam Rivera")
        val ava = MinimalFriendDTO("ava-id", "ava", "Ava Chen")
        val vm = CreateActivityViewModel()
        vm.pickType(ActivityTypeDTO(id = "chill", title = "Chill", associatedFriends = listOf(ava, sam)))
        assertEquals(setOf("ava-id", "sam-id"), vm.invited)
        assertEquals(listOf("ava-id", "sam-id"), vm.invitable.map { it.id })

        vm.toggleInvite("ava-id")
        assertEquals(setOf("sam-id"), vm.invited)
    }
}
