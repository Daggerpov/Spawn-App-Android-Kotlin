package com.danielagapov.spawn.ui.create

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.danielagapov.spawn.core.model.*
import com.danielagapov.spawn.core.network.bodyOrThrow
import com.danielagapov.spawn.core.network.friendlyMessage
import com.danielagapov.spawn.core.session.Spawn
import com.danielagapov.spawn.core.util.Dates
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

enum class CreateStep { Type, Time, Location, Confirm, Success }

/** How far in the past an activity may start. */
const val PAST_START_MINUTES = 60L

enum class Duration(val label: String, val minutes: Long?) {
    Indefinite("Indefinite", null), TwoHours("2 hours", 120), OneHour("1 hour", 60), ThirtyMinutes("30 mins", 30),
    /** Any length the user picks; the minutes live in [CreateActivityViewModel.customMinutes]. */
    Custom("Custom", null),
}

/** "45 min", "3 hrs", "1 hr 30 min". */
fun formatMinutes(total: Int): String {
    val h = total / 60
    val m = total % 60
    val hours = if (h == 1) "1 hr" else "$h hrs"
    return when {
        h == 0 -> "$m min"
        m == 0 -> hours
        else -> "$hours $m min"
    }
}

/** Activity creation + activity type management (iOS ActivityCreationViewModel + ActivityTypeViewModel). */
class CreateActivityViewModel : ViewModel() {
    var step by mutableStateOf(CreateStep.Type)
    var types by mutableStateOf<List<ActivityTypeDTO>>(emptyList())
        private set
    var friends by mutableStateOf<List<MinimalFriendDTO>>(emptyList())
        private set
    var selectedType by mutableStateOf<ActivityTypeDTO?>(null)
        private set

    // Time step
    var dayOffset by mutableStateOf(0)   // 0 = today, 1 = tomorrow
    var hour12 by mutableStateOf(7)
    var minute by mutableStateOf(0)
    var pm by mutableStateOf(true)
    var title by mutableStateOf("")
    var duration by mutableStateOf(Duration.Indefinite)
    var customMinutes by mutableStateOf(180)
    private var hasOpenedTimeStep = false

    /** Length in minutes, or null for an activity with no end time. */
    val durationMinutes: Long?
        get() = if (duration == Duration.Custom) customMinutes.toLong() else duration.minutes

    // Location step
    var location by mutableStateOf<LocationDTO?>(null)

    // Confirm step
    var participantLimit by mutableStateOf<Int?>(null)
    /** Who gets invited: the type's friends unless changed on the confirm step. Sent as-is, never cut down to [friends]. */
    var invited by mutableStateOf<Set<String>>(emptySet())
        private set
    /** Set once invites are changed by hand; until then they follow the (freshly loaded) type. */
    private var invitesEdited = false
    var note by mutableStateOf("")

    var submitting by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var created by mutableStateOf<FullFeedActivityDTO?>(null)
        private set

    init {
        load()
    }

    private var loadJob: Job? = null

    /**
     * Types and friends, fresh on every visit to the flow: a friend added (or added to a type) a minute ago has
     * to be invited. If a type is already picked, its invites follow the fresh copy.
     */
    fun load() {
        val uid = Spawn.userId.ifEmpty { return }
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            val freshTypes = async { runCatching { Spawn.api.activityTypes(uid).bodyOrThrow() }.getOrNull() }
            val freshFriends = async { runCatching { Spawn.api.minimalFriends(uid).bodyOrThrow() }.getOrNull() }
            freshTypes.await()?.let { list ->
                types = list.sortedWith(compareBy({ !it.isPinned }, { it.orderNum }))
                selectedType = selectedType?.let { picked -> list.firstOrNull { it.id == picked.id } ?: picked }
            }
            freshFriends.await()?.let { friends = it }
            if (hasOpenedTimeStep && !invitesEdited) invited = defaultInvites()
        }
    }

    /** The type's friends, or all friends when the type has none. */
    private fun defaultInvites(): Set<String> {
        val ids = selectedType?.associatedFriends?.map { it.id }.orEmpty()
        return if (ids.isNotEmpty()) ids.toSet() else friends.map { it.id }.toSet()
    }

    /** Everyone the invite list can show: friends plus the type's friends (in case the friends list is a step behind). */
    val invitable: List<MinimalFriendDTO>
        get() = (friends + selectedType?.associatedFriends.orEmpty()).distinctBy { it.id }

    fun toggleInvite(id: String) {
        invitesEdited = true
        invited = if (id in invited) invited - id else invited + id
    }

    fun setInvites(ids: Set<String>) {
        invitesEdited = true
        invited = ids
    }

    private fun resetTime() {
        // Next quarter hour, like iOS's default picker position.
        val now = LocalDateTime.now()
        val next = now.plusMinutes(15)
        val rounded = next.withMinute((next.minute / 15) * 15)
        dayOffset = if (rounded.toLocalDate().isAfter(now.toLocalDate())) 1 else 0
        val h = rounded.hour
        pm = h >= 12
        hour12 = if (h % 12 == 0) 12 else h % 12
        minute = rounded.minute
    }

    fun reset() {
        step = CreateStep.Type
        selectedType = null
        title = ""; note = ""
        duration = Duration.Indefinite
        location = null
        participantLimit = null
        invited = emptySet()
        invitesEdited = false
        created = null
        error = null
        hasOpenedTimeStep = false
        load()
    }

    /** Pick a type (from the grid or the home quick-create buttons) and go to the time step. */
    fun pickType(t: ActivityTypeDTO?) {
        if (!hasOpenedTimeStep) {
            resetTime()
            hasOpenedTimeStep = true
        }
        selectedType = t
        if (title.isBlank() && t != null) title = ""
        invitesEdited = false
        invited = defaultInvites()
        // Friends or types may still be loading (or be a visit old); load() refreshes the invites when they land.
        load()
        step = CreateStep.Time
    }

    val startLocal: LocalDateTime
        get() {
            val h24 = (hour12 % 12) + if (pm) 12 else 0
            return LocalDate.now().plusDays(dayOffset.toLong()).atTime(LocalTime.of(h24, minute))
        }

    val effectiveTitle: String get() = title.trim().ifEmpty { selectedType?.title ?: "Hangout" }

    fun durationIsValid(): Boolean = duration != Duration.Custom || customMinutes > 0

    /** Starting up to an hour ago is fine ("we're already here"); the backend takes the same window. */
    fun timeIsValid(): Boolean = !startLocal.isBefore(LocalDateTime.now().minusMinutes(PAST_START_MINUTES))

    /** A start in the last hour plus a short duration can end before it's even posted. */
    fun endIsValid(): Boolean = durationMinutes?.takeIf { it > 0 }?.let { startLocal.plusMinutes(it).isAfter(LocalDateTime.now()) } ?: true

    /** What's wrong with the picked time and length, if anything. */
    fun timeError(): String? = when {
        !timeIsValid() -> "Pick a start time within the last hour or later."
        !endIsValid() -> "That would already be over. Pick a later time or a longer duration."
        !durationIsValid() -> "Pick a length longer than 0 min."
        else -> null
    }

    fun submit() {
        if (submitting) return
        val loc = location ?: run { error = "Pick a location first."; return }
        // The clock kept going while they picked a place.
        timeError()?.let { error = it; return }
        submitting = true
        error = null
        viewModelScope.launch {
            try {
                val zone = ZoneId.systemDefault()
                val start = startLocal.atZone(zone).toInstant()
                val end = durationMinutes?.let { start.plusSeconds(it * 60) }
                val body = ActivityDTO(
                    id = UUID.randomUUID().toString(),
                    title = effectiveTitle,
                    startTime = Dates.iso(start),
                    endTime = end?.let { Dates.iso(it) },
                    location = loc.copy(id = null),
                    activityTypeId = selectedType?.id,
                    note = note.trim().ifEmpty { null },
                    icon = selectedType?.icon ?: "⭐️",
                    participantLimit = participantLimit,
                    creatorUserId = Spawn.userId,
                    invitedUserIds = invited.toList(),
                    clientTimezone = zone.id,
                )
                created = Spawn.api.createActivity(body).bodyOrThrow().activity
                Spawn.feedChanged()
                step = CreateStep.Success
            } catch (e: Exception) {
                error = e.friendlyMessage()
            } finally { submitting = false }
        }
    }

    // region Activity type management (pin / delete / create), all through PUT /users/{id}/activity-types
    private fun batch(updated: List<ActivityTypeDTO>, deleted: List<String>) {
        viewModelScope.launch {
            try {
                types = Spawn.api.updateActivityTypes(Spawn.userId, BatchActivityTypeUpdateDTO(updated, deleted)).bodyOrThrow()
                    .sortedWith(compareBy({ !it.isPinned }, { it.orderNum }))
                Spawn.feedChanged()
            } catch (e: Exception) {
                error = e.friendlyMessage()
                load()
            }
        }
    }

    fun togglePin(t: ActivityTypeDTO) {
        val u = t.copy(isPinned = !t.isPinned)
        types = types.map { if (it.id == t.id) u else it }.sortedWith(compareBy({ !it.isPinned }, { it.orderNum }))
        batch(listOf(u), emptyList())
    }

    fun deleteType(t: ActivityTypeDTO) {
        types = types.filterNot { it.id == t.id }
        batch(emptyList(), listOf(t.id))
    }

    suspend fun loadTypeEditorFriends(): List<MinimalFriendDTO> =
        Spawn.api.minimalFriends(Spawn.userId).bodyOrThrow()

    fun createType(title: String, icon: String, selectedFriends: List<MinimalFriendDTO>) {
        val t = ActivityTypeDTO(
            id = UUID.randomUUID().toString(),
            title = title.trim(),
            icon = icon.ifBlank { "⭐️" },
            orderNum = (types.maxOfOrNull { it.orderNum } ?: -1) + 1,
            ownerUserId = Spawn.userId,
            associatedFriends = selectedFriends,
            isPinned = false,
        )
        types = types + t
        batch(listOf(t), emptyList())
    }

    fun updateType(t: ActivityTypeDTO, title: String, icon: String, selectedFriends: List<MinimalFriendDTO>) {
        val u = t.copy(title = title.trim(), icon = icon.ifBlank { t.icon }, associatedFriends = selectedFriends)
        types = types.map { if (it.id == t.id) u else it }
        batch(listOf(u), emptyList())
    }
    // endregion
}
