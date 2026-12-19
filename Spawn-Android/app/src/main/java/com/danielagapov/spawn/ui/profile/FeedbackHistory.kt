package com.danielagapov.spawn.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.danielagapov.spawn.core.model.FeedbackStatus
import com.danielagapov.spawn.core.model.FeedbackType
import com.danielagapov.spawn.core.model.MyFeedbackDTO
import com.danielagapov.spawn.core.network.bodyOrThrow
import com.danielagapov.spawn.core.network.friendlyMessage
import com.danielagapov.spawn.core.session.Spawn
import com.danielagapov.spawn.core.util.Dates
import com.danielagapov.spawn.ui.components.EmptyState
import com.danielagapov.spawn.ui.components.ErrorBanner
import com.danielagapov.spawn.ui.components.LoadingBox
import com.danielagapov.spawn.ui.components.PrimaryButton
import com.danielagapov.spawn.ui.theme.Palette
import com.danielagapov.spawn.ui.theme.SpawnTheme
import com.danielagapov.spawn.ui.theme.onest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// region Pure helpers (unit tested)

internal fun FeedbackType.label(): String = when (this) {
    FeedbackType.BUG -> "Bug"
    FeedbackType.FEATURE_REQUEST -> "Feature request"
    FeedbackType.GENERAL_FEEDBACK -> "Feedback"
}

internal fun FeedbackStatus.label(): String = when (this) {
    FeedbackStatus.PENDING -> "Received"
    FeedbackStatus.IN_PROGRESS -> "In progress"
    FeedbackStatus.RESOLVED -> "Resolved"
}

private val parenthesisedUrl = Regex("""\s*\(https?://[^)]*\)""")
private val bareUrl = Regex("""https?://\S+""")
private val emptyParens = Regex("""\(\s*\)""")
private val whitespace = Regex("""\s+""")

/**
 * A resolution note as shown to the user: the backend already strips PR links, but notes also come from
 * older rows and other clients, so remove parenthesised URLs, then any bare URL, tidy what they leave behind,
 * and return null when nothing readable is left.
 */
internal fun cleanResolutionNote(note: String?): String? {
    if (note == null) return null
    val text = bareUrl.replace(parenthesisedUrl.replace(note, ""), "")
    val tidy = emptyParens.replace(text, "").replace(whitespace, " ").trim().trimEnd(':', ',', ';', '-', ' ')
    return tidy.ifEmpty { null }
}

/** "Dec 19, 2026", or with the time of day for the detail page; blank when the server sent no usable date. */
internal fun feedbackDate(iso: String?, withTime: Boolean = false, zone: ZoneId = ZoneId.systemDefault(), locale: java.util.Locale = java.util.Locale.getDefault()): String {
    val instant = Dates.parse(iso) ?: return ""
    val formatter = if (withTime) DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    return formatter.withLocale(locale).format(instant.atZone(zone))
}

// endregion

/** The signed-in user's own feedback (GET feedback/mine); the screen refreshes it each time it opens. */
class FeedbackHistoryViewModel(
    private val fetch: suspend () -> List<MyFeedbackDTO> = { Spawn.api.myFeedback().bodyOrThrow() },
) : ViewModel() {
    /** Null until the first load succeeds. */
    var items by mutableStateOf<List<MyFeedbackDTO>?>(null); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    fun load() {
        if (loading) return
        loading = true
        error = null
        viewModelScope.launch {
            try {
                items = fetch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.friendlyMessage()
            } finally {
                loading = false
            }
        }
    }
}

/** Settings > Your feedback: every submission with its status, the resolution note, and a detail view per item. */
@Composable
internal fun FeedbackHistoryPage(
    bottomPadding: Dp,
    onBack: () -> Unit,
    onSendFeedback: () -> Unit,
    vm: FeedbackHistoryViewModel = viewModel(),
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.load() }
    val selected = vm.items?.firstOrNull { it.id == selectedId }
    BackHandler(selected != null) { selectedId = null }
    if (selected != null) {
        FeedbackDetail(selected, bottomPadding, onBack = { selectedId = null })
        return
    }
    FeedbackHistoryContent(vm.items, vm.loading, vm.error, bottomPadding, onBack, onRefresh = vm::load, onSendFeedback, onOpen = { selectedId = it.id })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedbackHistoryContent(
    items: List<MyFeedbackDTO>?,
    loading: Boolean,
    error: String?,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSendFeedback: () -> Unit,
    onOpen: (MyFeedbackDTO) -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SubPageHeader("Your Feedback", onBack)
        PullToRefreshBox(isRefreshing = loading && items != null, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            when {
                items == null && loading -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { LoadingBox(Modifier.padding(top = 48.dp)) }
                items == null || (items.isEmpty() && error != null) -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 48.dp)) {
                    EmptyState("😕", "Couldn't load your feedback", error ?: "Check your connection and try again.") {
                        PrimaryButton("Try Again", onRefresh)
                    }
                }
                items.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 48.dp)) {
                    EmptyState("💬", "No feedback yet", "Bugs, ideas and thoughts you send us show up here, along with what we did about them.") {
                        PrimaryButton("Send Feedback", onSendFeedback)
                    }
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = bottomPadding + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error != null) item { ErrorBanner(error, onRetry = onRefresh) }
                    items(items, key = { it.id }) { FeedbackRow(it, onClick = { onOpen(it) }) }
                }
            }
        }
    }
}

@Composable
private fun FeedbackRow(f: MyFeedbackDTO, onClick: () -> Unit) {
    val c = SpawnTheme.colors
    val note = if (f.status == FeedbackStatus.RESOLVED) cleanResolutionNote(f.resolutionComment) else null
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surfaceMuted).clickable(onClick = onClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.type.label(), style = onest(13.sp, FontWeight.Medium), color = c.textSecondary, modifier = Modifier.weight(1f))
            StatusChip(f.status)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Top) {
            Text(
                f.message, style = onest(15.sp), color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!f.imageUrl.isNullOrBlank()) {
                Spacer(Modifier.width(10.dp))
                AsyncImage(
                    f.imageUrl, "Screenshot", contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(c.divider),
                )
            }
        }
        if (note != null) {
            Spacer(Modifier.height(10.dp))
            ResolutionNote(note)
        }
        val sent = feedbackDate(f.submittedAt)
        if (sent.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("Sent $sent", style = onest(12.sp), color = c.textSecondary)
        }
    }
}

@Composable
private fun StatusChip(status: FeedbackStatus) {
    val c = SpawnTheme.colors
    val accent = when (status) {
        FeedbackStatus.PENDING -> c.textSecondary
        FeedbackStatus.IN_PROGRESS -> if (c.isDark) Palette.Indigo400 else Palette.Indigo600
        FeedbackStatus.RESOLVED -> if (c.isDark) Palette.Green400 else Palette.Green600
    }
    Text(
        status.label(), style = onest(12.sp, FontWeight.SemiBold), color = accent,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(accent.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun ResolutionNote(note: String, maxLines: Int = 3) {
    val c = SpawnTheme.colors
    val green = if (c.isDark) Palette.Green400 else Palette.Green600
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(green.copy(alpha = 0.12f)).padding(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Filled.CheckCircle, null, tint = green, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(note, style = onest(14.sp), color = c.text, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FeedbackDetail(f: MyFeedbackDTO, bottomPadding: Dp, onBack: () -> Unit) {
    val c = SpawnTheme.colors
    val note = if (f.status == FeedbackStatus.RESOLVED) cleanResolutionNote(f.resolutionComment) else null
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SubPageHeader(f.type.label(), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = bottomPadding + 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusChip(f.status)
            }
            Spacer(Modifier.height(16.dp))
            Text(f.message, style = onest(16.sp), color = c.text)
            if (!f.imageUrl.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                AsyncImage(
                    f.imageUrl, "Screenshot you attached", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceMuted),
                )
            }
            if (note != null) {
                Spacer(Modifier.height(20.dp))
                Text("What we did", style = onest(13.sp, FontWeight.Medium), color = c.textSecondary)
                Spacer(Modifier.height(6.dp))
                ResolutionNote(note, maxLines = Int.MAX_VALUE)
            }
            Spacer(Modifier.height(20.dp))
            DetailDate("Sent", f.submittedAt)
            if (f.status == FeedbackStatus.RESOLVED) DetailDate("Resolved", f.resolvedAt)
        }
    }
}

@Composable
private fun DetailDate(label: String, iso: String?) {
    val text = feedbackDate(iso, withTime = true)
    if (text.isEmpty()) return
    val c = SpawnTheme.colors
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(label, style = onest(13.sp, FontWeight.Medium), color = c.textSecondary, modifier = Modifier.width(80.dp))
        Text(text, style = onest(13.sp), color = c.text)
    }
}

/** Shown after a submission: thanks, with a way straight to the list. */
@Composable
internal fun FeedbackSentPanel(onSee: () -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyState("🙌", "Feedback sent", "Thank you! We'll notify you when it's resolved.") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PrimaryButton("See your feedback", onSee)
                TextButton(onClick = onDone) { Text("Done", style = onest(15.sp, FontWeight.Medium), color = SpawnTheme.colors.textSecondary) }
            }
        }
    }
}
