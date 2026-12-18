package com.danielagapov.spawn.ui.create

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danielagapov.spawn.R
import com.danielagapov.spawn.core.model.ActivityTypeDTO
import com.danielagapov.spawn.core.model.MinimalFriendDTO
import com.danielagapov.spawn.core.network.friendlyMessage
import com.danielagapov.spawn.core.util.Dates
import com.danielagapov.spawn.core.util.Distance
import com.danielagapov.spawn.core.util.UserLocation
import com.danielagapov.spawn.ui.activity.shareActivity
import com.danielagapov.spawn.ui.components.*
import com.danielagapov.spawn.ui.theme.Palette
import com.danielagapov.spawn.ui.theme.SpawnTheme
import com.danielagapov.spawn.ui.theme.onest
import com.mapbox.geojson.Point
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.maps.extension.compose.animation.viewport.rememberMapViewportState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The Activities tab: type → time → location → confirm → success (Figma "Create Activity Flow"). */
@Composable
fun CreateActivityFlow(vm: CreateActivityViewModel, onDone: () -> Unit, bottomPadding: Dp) {
    LaunchedEffect(Unit) { vm.load() }
    BackHandler(enabled = vm.step != CreateStep.Type && vm.step != CreateStep.Success) { vm.step = CreateStep.entries[vm.step.ordinal - 1] }
    var size by remember { mutableStateOf(IntSize.Zero) }
    // Where the tapped type card sits, so the time step grows out of it (like opening an app on iOS).
    var zoomFrom by remember { mutableStateOf(TransformOrigin.Center) }
    Box(Modifier.fillMaxSize().background(SpawnTheme.colors.background).onSizeChanged { size = it }) {
        AnimatedContent(
            targetState = vm.step,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val fromCard = initialState == CreateStep.Type && targetState == CreateStep.Time
                val spec = tween<Float>(if (fromCard) 380 else 300, easing = FastOutSlowInEasing)
                if (forward) {
                    (scaleIn(spec, initialScale = if (fromCard) 0.3f else 0.92f, transformOrigin = if (fromCard) zoomFrom else TransformOrigin.Center) + fadeIn(tween(220))) togetherWith
                        (scaleOut(spec, targetScale = 1.05f) + fadeOut(tween(180)))
                } else {
                    (scaleIn(spec, initialScale = 1.05f) + fadeIn(tween(220))) togetherWith
                        (scaleOut(spec, targetScale = if (fromCard || targetState == CreateStep.Type) 0.3f else 0.92f, transformOrigin = if (targetState == CreateStep.Type) zoomFrom else TransformOrigin.Center) + fadeOut(tween(220)))
                }
            },
            label = "createStep",
        ) { step ->
            when (step) {
                CreateStep.Type -> TypeStep(vm, bottomPadding, onCardTapped = { center ->
                    if (size.width > 0 && size.height > 0) zoomFrom = TransformOrigin(center.x / size.width, center.y / size.height)
                })
                CreateStep.Time -> TimeStep(vm, bottomPadding)
                CreateStep.Location -> LocationStep(vm, bottomPadding)
                CreateStep.Confirm -> ConfirmStep(vm, bottomPadding)
                CreateStep.Success -> SuccessStep(vm, bottomPadding, onDone = { vm.reset(); onDone() })
            }
        }
    }
}

/** The tab bar and the keyboard overlap, so a step pads for whichever is taller, never both. */
@Composable
private fun tabBarOrKeyboard(bottomPadding: Dp): Dp =
    maxOf(bottomPadding, WindowInsets.ime.asPaddingValues().calculateBottomPadding())

@Composable
private fun StepIndicator(current: Int, total: Int = 3) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        repeat(total) { i ->
            Box(Modifier.size(width = 32.dp, height = 6.dp).clip(CircleShape).background(if (i <= current) Palette.Green500 else SpawnTheme.colors.divider))
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun StepHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp)) {
            if (onBack != null) {
                IconButton(onBack, Modifier.align(Alignment.CenterStart)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = SpawnTheme.colors.heading) }
            }
            Text(title, style = onest(20.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading, modifier = Modifier.align(Alignment.Center))
        }
        if (subtitle != null) {
            Text(subtitle, style = onest(14.sp), color = SpawnTheme.colors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

// region Step 1: type grid
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TypeStep(vm: CreateActivityViewModel, bottomPadding: Dp, onCardTapped: (Offset) -> Unit) {
    var menuFor by remember { mutableStateOf<ActivityTypeDTO?>(null) }
    var editing by remember { mutableStateOf<ActivityTypeDTO?>(null) }
    var creating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<ActivityTypeDTO?>(null) }
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxSize().padding(bottom = bottomPadding)) {
        StepHeader("What are you up to?", onBack = null)
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            items(vm.types, key = { it.id }) { t ->
                val press = remember { MutableInteractionSource() }
                val pressed by press.collectIsPressedAsState()
                val scale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(120), label = "typePress")
                var center by remember { mutableStateOf(Offset.Zero) }
                Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.onGloballyPositioned { center = it.boundsInRoot().center }) {
                    Column(
                        Modifier
                            .aspectRatio(0.95f)
                            .shadow(3.dp, RoundedCornerShape(14.dp), spotColor = Color.Black.copy(alpha = 0.15f))
                            .clip(RoundedCornerShape(14.dp))
                            .background(SpawnTheme.colors.typeButton)
                            .alpha(if (menuFor != null && menuFor?.id != t.id) 0.4f else 1f)
                            .combinedClickable(press, LocalIndication.current, onClick = { onCardTapped(center); vm.pickType(t) }, onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menuFor = t }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(t.icon, fontSize = 30.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(t.title, style = onest(15.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
                        val count = t.associatedFriends.size
                        Text(pluralStringResource(R.plurals.activity_people_count, count, count), style = onest(12.sp), color = SpawnTheme.colors.textSecondary)
                    }
                    if (t.isPinned) {
                        Box(Modifier.padding(6.dp).size(20.dp).clip(CircleShape).background(Palette.Red600), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PushPin, null, tint = Color.White, modifier = Modifier.size(12.dp))
                        }
                    }
                    DropdownMenu(menuFor?.id == t.id, { menuFor = null }) {
                        DropdownMenuItem({ Text(if (t.isPinned) "Unpin Type" else "Pin Type") }, trailingIcon = { Icon(Icons.Outlined.PushPin, null) }, onClick = { menuFor = null; vm.togglePin(t) })
                        DropdownMenuItem({ Text("Manage Type") }, trailingIcon = { Icon(Icons.Outlined.Tune, null) }, onClick = { menuFor = null; editing = t })
                        DropdownMenuItem({ Text("Delete Type", color = Palette.Red600) }, trailingIcon = { Icon(Icons.Outlined.Delete, null, tint = Palette.Red600) }, onClick = { menuFor = null; confirmDelete = t })
                    }
                }
            }
            item(key = "new") {
                Column(
                    Modifier
                        .aspectRatio(0.95f)
                        .clip(RoundedCornerShape(14.dp))
                        .drawBehind {
                            drawRoundRect(
                                Palette.Gray300, style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))),
                                cornerRadius = CornerRadius(14.dp.toPx()),
                            )
                        }
                        .clickable { creating = true },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Palette.Green500), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Create New\nActivity", style = onest(13.sp, FontWeight.Medium), color = SpawnTheme.colors.text, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Press & hold to edit", style = onest(13.sp), color = SpawnTheme.colors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
    if (creating) ActivityTypeEditor(null, vm::loadTypeEditorFriends, onSave = vm::createType, onDismiss = { creating = false })
    editing?.let { t ->
        ActivityTypeEditor(t, vm::loadTypeEditorFriends, onSave = { title, icon, friends -> vm.updateType(t, title, icon, friends) }, onDismiss = { editing = null })
    }
    confirmDelete?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete “${t.title}”?") },
            text = { Text("This removes the activity type for you. Activities you already made stay.") },
            confirmButton = { TextButton({ vm.deleteType(t); confirmDelete = null }) { Text("Delete", color = Palette.Red600) } },
            dismissButton = { TextButton({ confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

/**
 * Create or manage an activity type: emoji, name and the friends it invites by default.
 * Also opened from "Add to Activity Type" after accepting a friend request.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityTypeEditor(
    existing: ActivityTypeDTO?,
    loadFriends: suspend () -> List<MinimalFriendDTO>,
    onSave: (title: String, icon: String, friends: List<MinimalFriendDTO>) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var icon by remember { mutableStateOf(existing?.icon ?: "⭐️") }
    var people by remember { mutableStateOf(emptySet<String>()) }
    var availableFriends by remember { mutableStateOf<List<MinimalFriendDTO>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(loadAttempt) {
        loadError = null
        try {
            val friends = loadFriends()
            val savedIds = existing?.associatedFriends?.map { it.id }?.toSet()
            people = friends.mapNotNull { friend ->
                friend.id.takeIf { savedIds == null || it in savedIds }
            }.toSet()
            availableFriends = friends
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.friendlyMessage()
        }
    }
    val emojis = listOf("⭐️", "🍽️", "☕️", "🏀", "🎮", "📚", "🎬", "🍻", "🏃", "🧗", "🎤", "🛍️", "🏖️", "🎲", "🍕", "🚗")
    // Fully expanded: a half-open sheet hides its lower part (the name field) behind the keyboard.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = SpawnTheme.colors.background) {
        Column(Modifier.imePadding().padding(horizontal = 20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(if (existing == null) "Create Activity Type" else "Manage Type", style = onest(20.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading, modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(16.dp))
            Box(Modifier.align(Alignment.CenterHorizontally).size(84.dp).clip(RoundedCornerShape(18.dp)).background(SpawnTheme.colors.typeButton), contentAlignment = Alignment.Center) {
                Text(icon, fontSize = 40.sp)
            }
            Spacer(Modifier.height(12.dp))
            LazyRowEmojis(emojis, icon) { icon = it }
            Spacer(Modifier.height(16.dp))
            SpawnTextField(title, { title = it.take(30) }, "e.g. Basketball", label = "Name")
            Spacer(Modifier.height(16.dp))
            Text("Invite by default (${people.size})", style = onest(14.sp, FontWeight.Medium), color = SpawnTheme.colors.text)
            Spacer(Modifier.height(6.dp))
            val friends = availableFriends
            val error = loadError
            when {
                error != null -> {
                    Text(error, style = onest(14.sp), color = Palette.Red600)
                    TextButton(onClick = { loadAttempt++ }) { Text("Retry") }
                }
                friends == null -> Text("Loading friends…", style = onest(14.sp), color = SpawnTheme.colors.textSecondary)
                friends.isEmpty() -> Text("Add friends to invite them by default.", style = onest(14.sp), color = SpawnTheme.colors.textSecondary)
            }
            friends.orEmpty().forEach { f ->
                Row(Modifier.fillMaxWidth().clickable { people = if (f.id in people) people - f.id else people + f.id }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(f.profilePicture, f.name ?: f.username, 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name ?: f.username ?: "", style = onest(15.sp, FontWeight.Medium), color = SpawnTheme.colors.text)
                        Text("@${f.username}", style = onest(12.sp), color = SpawnTheme.colors.textSecondary)
                    }
                    Checkbox(f.id in people, { people = if (it) people + f.id else people - f.id }, colors = CheckboxDefaults.colors(checkedColor = Palette.Indigo500))
                }
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(if (existing == null) "Create Type" else "Save", {
                onSave(title, icon, friends.orEmpty().filter { it.id in people })
                onDismiss()
            }, enabled = title.isNotBlank() && friends != null)
        }
    }
}

@Composable
private fun LazyRowEmojis(emojis: List<String>, selected: String, onPick: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(emojis) { e ->
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (e == selected) Palette.Indigo100 else SpawnTheme.colors.input)
                    .border(if (e == selected) 1.5.dp else 0.dp, if (e == selected) Palette.Indigo500 else Color.Transparent, RoundedCornerShape(12.dp))
                    .clickable { onPick(e) },
                contentAlignment = Alignment.Center,
            ) { Text(e, fontSize = 22.sp) }
        }
    }
}
// endregion

// region Step 2: time
@Composable
private fun TimeStep(vm: CreateActivityViewModel, bottomPadding: Dp) {
    val scroll = rememberScrollState()
    val isCustom = vm.duration == Duration.Custom
    // Bring the custom length wheel into view when it opens below the chips.
    LaunchedEffect(isCustom) { if (isCustom) { delay(60); scroll.animateScrollTo(scroll.maxValue) } }
    Column(Modifier.fillMaxSize().padding(bottom = tabBarOrKeyboard(bottomPadding))) {
        StepHeader("What time?", "Set a time for your “${vm.selectedType?.title ?: "new"}” Activity", onBack = { vm.step = CreateStep.Type })
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(SpawnTheme.colors.surfaceMuted))
                Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    WheelPicker(listOf("Today", "Tomorrow"), vm.dayOffset, { vm.dayOffset = it }, Modifier.width(120.dp))
                    WheelPicker((1..12).map { "$it" }, vm.hour12 - 1, { vm.hour12 = it + 1 }, Modifier.width(56.dp))
                    WheelPicker(listOf("00", "15", "30", "45"), vm.minute / 15, { vm.minute = it * 15 }, Modifier.width(56.dp))
                    WheelPicker(listOf("AM", "PM"), if (vm.pm) 1 else 0, { vm.pm = it == 1 }, Modifier.width(64.dp))
                }
            }
            val timeProblem = vm.timeError().takeIf { !vm.timeIsValid() || !vm.endIsValid() }
            if (timeProblem != null) {
                Text(timeProblem, style = onest(13.sp), color = Palette.Red600, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(20.dp))
            SpawnTextField(vm.title, { vm.title = it.take(60) }, "Enter Activity Title", label = "Title")
            Spacer(Modifier.height(18.dp))
            Text("Activity Duration", style = onest(14.sp, FontWeight.Medium), color = SpawnTheme.colors.text)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Duration.entries.filter { it != Duration.Custom }.forEach { d -> Chip(d.label, vm.duration == d, Modifier.weight(1f)) { vm.duration = d } }
            }
            Spacer(Modifier.height(8.dp))
            // Like Figma's participant "Custom" chip on the confirm step: same chip, reads "Custom: 3 hrs" once set.
            Chip(if (isCustom) "Custom: ${formatMinutes(vm.customMinutes)}" else "Custom", isCustom) { vm.duration = Duration.Custom }
            if (isCustom) {
                Spacer(Modifier.height(4.dp))
                CustomDurationWheel(vm.customMinutes) { vm.customMinutes = it }
                if (!vm.durationIsValid()) {
                    Text("Pick a length longer than 0 min.", style = onest(13.sp), color = Palette.Red600)
                }
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            PrimaryButton("Next Step (Location)", { vm.step = CreateStep.Location }, enabled = vm.timeError() == null)
            Spacer(Modifier.height(12.dp))
            StepIndicator(0)
        }
    }
}

/** Hours (0–23) and quarter hours, styled like the start-time wheel above it. */
@Composable
private fun CustomDurationWheel(minutes: Int, onChange: (Int) -> Unit) {
    val hours = (minutes / 60).coerceIn(0, 23)
    val quarter = (minutes % 60) / 15
    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(SpawnTheme.colors.surfaceMuted))
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            WheelPicker((0..23).map { "$it" }, hours, { onChange(it * 60 + quarter * 15) }, Modifier.width(56.dp))
            Text("hr", style = onest(17.sp), color = SpawnTheme.colors.text)
            Spacer(Modifier.width(16.dp))
            WheelPicker(listOf("00", "15", "30", "45"), quarter, { onChange(hours * 60 + it * 15) }, Modifier.width(56.dp))
            Text("min", style = onest(17.sp), color = SpawnTheme.colors.text)
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.2.dp, if (selected) Palette.Indigo500 else SpawnTheme.colors.divider, RoundedCornerShape(10.dp))
            .background(if (selected) Palette.Indigo100.copy(alpha = if (SpawnTheme.colors.isDark) 0.15f else 1f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = onest(13.sp, if (selected) FontWeight.SemiBold else FontWeight.Medium), color = if (selected) Palette.Indigo500 else SpawnTheme.colors.text, maxLines = 1)
    }
}

/** iOS-style wheel: snaps, the centered row is the selection. */
@Composable
fun WheelPicker(items: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val rowH = 40.dp
    val state = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val fling = rememberSnapFlingBehavior(state)
    val scope = rememberCoroutineScope()
    val center by remember { derivedStateOf { state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > 60) 1 else 0 } }
    LaunchedEffect(state.isScrollInProgress) {
        if (!state.isScrollInProgress) {
            // Let the list lay out first, so `center` reflects the scroll that just ended.
            withFrameNanos { }
            val idx = center.coerceIn(0, items.lastIndex)
            if (idx != selected) onSelect(idx)
            // Only snap when off-center. Snapping an already-centered row still counts as a scroll, which
            // restarted this effect in an endless loop and made taps on the wheel get eaten as "stop scrolling".
            if (state.firstVisibleItemIndex != idx || state.firstVisibleItemScrollOffset != 0) state.animateScrollToItem(idx)
        }
    }
    LaunchedEffect(selected) { if (!state.isScrollInProgress && state.firstVisibleItemIndex != selected) state.scrollToItem(selected) }
    LazyColumn(
        state = state, flingBehavior = fling, modifier = modifier.height(rowH * 5),
        contentPadding = PaddingValues(vertical = rowH * 2), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(items) { i, s ->
            val dist = kotlin.math.abs(i - center)
            // Tapping a row scrolls it to the middle, and the settle effect above selects it.
            Box(Modifier.height(rowH).fillMaxWidth().clickable { scope.launch { state.animateScrollToItem(i) } }, contentAlignment = Alignment.Center) {
                Text(
                    s, style = onest(if (dist == 0) 22.sp else 17.sp, if (dist == 0) FontWeight.Medium else FontWeight.Normal),
                    color = SpawnTheme.colors.text.copy(alpha = when (dist) { 0 -> 1f; 1 -> 0.55f; else -> 0.25f }),
                )
            }
        }
    }
}
// endregion

// region Step 3: location
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocationStep(vm: CreateActivityViewModel, bottomPadding: Dp) {
    ActivityLocationPicker(
        bottomPadding = bottomPadding,
        onBack = { vm.step = CreateStep.Time },
        // Coming back to change something: open on the place already picked, like iOS.
        initialLocation = vm.location,
        startOnMap = vm.location != null,
        showProgress = true,
        onSelect = { location ->
            vm.location = location
            vm.step = CreateStep.Confirm
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityLocationPicker(
    bottomPadding: Dp,
    onBack: () -> Unit,
    initialLocation: com.danielagapov.spawn.core.model.LocationDTO? = null,
    startOnMap: Boolean = false,
    showProgress: Boolean = false,
    onSelect: (com.danielagapov.spawn.core.model.LocationDTO) -> Unit,
) {
    val context = LocalContext.current
    val me by UserLocation.location.collectAsState()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    // Places picked before, newest first; shown when nothing is typed (empty until the first pick).
    val recents = remember { RecentLocations.load(context) }
    // Every way of picking a place goes through here so it lands in the recents.
    val pick: (com.danielagapov.spawn.core.model.LocationDTO) -> Unit = { location ->
        RecentLocations.record(context, location)
        onSelect(location)
    }
    var pinMode by remember { mutableStateOf(startOnMap && initialLocation != null) }
    val scope = rememberCoroutineScope()
    val start = initialLocation?.let { Point.fromLngLat(it.longitude, it.latitude) }
        ?: me?.let { Point.fromLngLat(it.longitude, it.latitude) }
        ?: Point.fromLngLat(-123.2460, 49.2606)
    val viewport = rememberMapViewportState { setCameraOptions { center(start); zoom(14.5) } }

    LaunchedEffect(Unit) { UserLocation.refresh(context) }
    LaunchedEffect(me) {
        if (initialLocation == null) {
            me?.let { viewport.setCameraOptions { center(Point.fromLngLat(it.longitude, it.latitude)); zoom(14.5) } }
        }
    }
    LaunchedEffect(query, me) {
        delay(300)
        results = if (query.isBlank()) emptyList() else PlaceSearch.search(context, query, me)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Like iOS and Figma: the list panel follows a downward drag, and a long or fast pull opens
        // "Set Location" on the map (drag map to move pin). A short pull springs back.
        val density = LocalDensity.current
        val panelHeight = maxHeight * 0.72f
        val switchAt = with(density) { 100.dp.toPx() }
        var panelOffset by remember { mutableFloatStateOf(0f) }
        suspend fun settle(velocity: Float) {
            if (panelOffset > switchAt || velocity > 1500f) {
                pinMode = true
                panelOffset = 0f
            } else {
                animate(panelOffset, 0f, velocity, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> panelOffset = v }
            }
        }
        val dragState = rememberDraggableState { d -> panelOffset = (panelOffset + d).coerceAtLeast(0f) }
        val listScroll = remember {
            object : NestedScrollConnection {
                // Pulling down at the top of the list drags the panel; scrolling back up first undoes that.
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y >= 0f || panelOffset <= 0f) return Offset.Zero
                    val next = (panelOffset + available.y).coerceAtLeast(0f)
                    val used = next - panelOffset
                    panelOffset = next
                    return Offset(0f, used)
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                    panelOffset += available.y
                    return Offset(0f, available.y)
                }
                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (panelOffset <= 0f) return Velocity.Zero
                    settle(available.y)
                    return available
                }
            }
        }
        MapboxMap(Modifier.fillMaxSize(), mapViewportState = viewport, scaleBar = {}, compass = {})
        if (pinMode) {
            Icon(Icons.Filled.Place, null, tint = Palette.Indigo600, modifier = Modifier.align(Alignment.Center).offset(y = (-20).dp).size(44.dp))
            IconButton({ pinMode = false }, Modifier.statusBarsPadding().padding(12.dp).clip(CircleShape).background(Color.White)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Palette.FigmaNavy)
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(SpawnTheme.colors.background)
                    .padding(bottom = bottomPadding).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Set Location", style = onest(18.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading)
                Text("Drag map to move pin", style = onest(13.sp), color = SpawnTheme.colors.textSecondary)
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Confirm Location", {
                    val c = viewport.cameraState?.center ?: start
                    // Pin not moved off the place picked before: keep it (and its name) as is.
                    val unmoved = initialLocation?.takeIf {
                        kotlin.math.abs(it.latitude - c.latitude()) < 1e-5 && kotlin.math.abs(it.longitude - c.longitude()) < 1e-5
                    }
                    scope.launch {
                        pick(unmoved ?: PlaceSearch.reverse(context, c.latitude(), c.longitude()).toLocation())
                    }
                })
                if (showProgress) {
                    Spacer(Modifier.height(10.dp))
                    StepIndicator(1)
                }
            }
        } else {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panelHeight)
                    .graphicsLayer { translationY = panelOffset }
                    .shadow(16.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(SpawnTheme.colors.background)
                    .padding(bottom = tabBarOrKeyboard(bottomPadding)),
            ) {
                Column(
                    Modifier.fillMaxWidth().draggable(
                        dragState, Orientation.Vertical,
                        onDragStopped = { v -> settle(v) },
                    ),
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(40.dp, 5.dp).clip(CircleShape).background(SpawnTheme.colors.divider))
                    }
                    Box(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 8.dp)) {
                        IconButton(onBack, Modifier.align(Alignment.CenterStart)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = SpawnTheme.colors.heading) }
                        Text("Choose Location", style = onest(18.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading, modifier = Modifier.align(Alignment.Center))
                    }
                }
                SpawnTextField(query, { query = it }, "Where at?", Modifier.padding(horizontal = 16.dp))
                LazyColumn(Modifier.weight(1f).nestedScroll(listScroll).padding(horizontal = 16.dp)) {
                    item {
                        PlaceRow(Icons.Outlined.NearMe, "Current Location", if (me != null) "Use where you are now" else "Location is off", null) {
                            me?.let { l ->
                                scope.launch {
                                    val here = PlaceSearch.reverse(context, l.latitude, l.longitude).toLocation()
                                    // The activity keeps the "Current Location" name; the recents keep the address.
                                    RecentLocations.record(context, here)
                                    onSelect(here.copy(name = "Current Location"))
                                }
                            }
                        }
                    }
                    if (query.isBlank()) {
                        items(recents) { l ->
                            val dist = Distance.between(me, l)?.removeSuffix(" away")
                            PlaceRow(Icons.Outlined.History, l.name.substringBefore(", "), l.name.substringAfter(", ", ""), dist) { pick(l) }
                        }
                    }
                    items(results) { p ->
                        val dist = Distance.between(me, p.toLocation())?.removeSuffix(" away")
                        PlaceRow(Icons.Outlined.Place, p.name, p.address, dist) { pick(p.toLocation()) }
                    }
                    item { PlaceRow(Icons.Outlined.PushPin, "Set Location on Map", null, null) { pinMode = true } }
                }
                if (showProgress) Box(Modifier.padding(12.dp)) { StepIndicator(1) }
            }
        }
    }
}

@Composable
private fun PlaceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, distance: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, tint = SpawnTheme.colors.text, modifier = Modifier.size(20.dp))
                if (distance != null) Text(distance, style = onest(10.sp), color = SpawnTheme.colors.textSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text(title, style = onest(15.sp, FontWeight.Medium), color = SpawnTheme.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = onest(12.sp), color = SpawnTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = SpawnTheme.colors.divider)
    }
}
// endregion

// region Step 4: confirm
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmStep(vm: CreateActivityViewModel, bottomPadding: Dp) {
    var customOpen by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf("") }
    var inviteOpen by remember { mutableStateOf(false) }
    val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    Column(Modifier.fillMaxSize().padding(bottom = tabBarOrKeyboard(bottomPadding))) {
        StepHeader("Confirm", onBack = { vm.step = CreateStep.Location })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            Column(
                Modifier.size(110.dp).shadow(3.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(SpawnTheme.colors.typeButton),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(vm.selectedType?.icon ?: "⭐️", fontSize = 34.sp)
                Text(vm.selectedType?.title ?: "Activity", style = onest(15.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading)
                val count = vm.invited.size
                Text(pluralStringResource(R.plurals.activity_people_count, count, count), style = onest(12.sp), color = SpawnTheme.colors.textSecondary)
            }
            Spacer(Modifier.height(18.dp))
            Text(vm.effectiveTitle, style = onest(26.sp, FontWeight.Bold), color = SpawnTheme.colors.heading, textAlign = TextAlign.Center)
            // Tap the place or the time to go back and change it.
            val editLink = TextLinkStyles(SpanStyle(color = SpawnTheme.colors.textSecondary))
            Text(
                buildAnnotatedString {
                    withLink(LinkAnnotation.Clickable("location", editLink) { vm.step = CreateStep.Location }) {
                        append(Distance.shortLocation(vm.location?.name))
                    }
                    append(" @ ")
                    withLink(LinkAnnotation.Clickable("time", editLink) { vm.step = CreateStep.Time }) {
                        append("${timeFmt.format(vm.startLocal)}${if (vm.dayOffset == 1) " tomorrow" else ""}")
                    }
                },
                style = onest(15.sp), color = SpawnTheme.colors.textSecondary, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(26.dp))
            Text("How many people can join?", style = onest(14.sp, FontWeight.Medium), color = SpawnTheme.colors.text)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Any amount!", vm.participantLimit == null) { vm.participantLimit = null }
                Chip("10", vm.participantLimit == 10) { vm.participantLimit = 10 }
                Chip("50", vm.participantLimit == 50) { vm.participantLimit = 50 }
                val isCustom = vm.participantLimit != null && vm.participantLimit !in listOf(10, 50)
                Chip(if (isCustom) "Custom: ${vm.participantLimit}" else "Custom", isCustom) { customOpen = true }
            }
            Spacer(Modifier.height(22.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SpawnTheme.colors.input).clickable { inviteOpen = true }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.GroupAdd, null, tint = Palette.Indigo500)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Who’s invited", style = onest(15.sp, FontWeight.SemiBold), color = SpawnTheme.colors.text)
                    val names = vm.invitable.filter { it.id in vm.invited }.map { it.name?.split(" ")?.first() ?: it.username ?: "" }
                    Text(
                        if (names.isEmpty()) "Nobody yet — tap to pick friends" else names.take(4).joinToString(", ") + if (names.size > 4) " +${names.size - 4}" else "",
                        style = onest(13.sp), color = SpawnTheme.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Filled.ChevronRight, null, tint = SpawnTheme.colors.textSecondary)
            }
            Spacer(Modifier.height(12.dp))
            SpawnTextField(vm.note, { vm.note = it.take(200) }, "Add a note (optional)", singleLine = false, minLines = 2)
            vm.error?.let { Spacer(Modifier.height(10.dp)); Text(it, style = onest(14.sp), color = Palette.Red600) }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            PrimaryButton("Looks good to me!", vm::submit, loading = vm.submitting)
            Spacer(Modifier.height(12.dp))
            StepIndicator(2)
        }
    }
    if (customOpen) {
        AlertDialog(
            onDismissRequest = { customOpen = false },
            title = { Text("Max participants") },
            text = { OutlinedTextField(custom, { custom = it.filter(Char::isDigit).take(4) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) },
            confirmButton = { TextButton({ custom.toIntOrNull()?.takeIf { it > 0 }?.let { vm.participantLimit = it }; customOpen = false }) { Text("Done") } },
            dismissButton = { TextButton({ customOpen = false }) { Text("Cancel") } },
        )
    }
    if (inviteOpen) {
        ModalBottomSheet(onDismissRequest = { inviteOpen = false }, containerColor = SpawnTheme.colors.background) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Invite friends", style = onest(20.sp, FontWeight.SemiBold), color = SpawnTheme.colors.heading, modifier = Modifier.weight(1f))
                    val everyone = vm.invitable
                    val allPicked = everyone.isNotEmpty() && everyone.all { it.id in vm.invited }
                    TextButton({ vm.setInvites(if (allPicked) emptySet() else everyone.map { it.id }.toSet()) }) {
                        Text(if (allPicked) "Clear" else "Select all", color = Palette.Indigo500)
                    }
                }
                if (vm.invitable.isEmpty()) Text("Add friends from the Friends tab to invite them.", style = onest(14.sp), color = SpawnTheme.colors.textSecondary)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(vm.invitable, key = { it.id }) { f ->
                        Row(Modifier.fillMaxWidth().clickable { vm.toggleInvite(f.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(f.profilePicture, f.name ?: f.username, 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name ?: f.username ?: "", style = onest(15.sp, FontWeight.Medium), color = SpawnTheme.colors.text)
                                Text("@${f.username}", style = onest(12.sp), color = SpawnTheme.colors.textSecondary)
                            }
                            Checkbox(f.id in vm.invited, null, colors = CheckboxDefaults.colors(checkedColor = Palette.Indigo500))
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Done", { inviteOpen = false })
            }
        }
    }
}
// endregion

// region Step 5: success
@Composable
private fun SuccessStep(vm: CreateActivityViewModel, bottomPadding: Dp, onDone: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(bottom = bottomPadding).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(130.dp).border(10.dp, Palette.Green500, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, tint = Palette.Green500, modifier = Modifier.size(84.dp))
        }
        Spacer(Modifier.height(28.dp))
        Text("Success!", style = onest(30.sp, FontWeight.Bold), color = SpawnTheme.colors.heading)
        Spacer(Modifier.height(8.dp))
        Text(
            "You’ve spawned in and “${vm.created?.title ?: vm.effectiveTitle}” is now live for your friends.",
            style = onest(16.sp), color = SpawnTheme.colors.textSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        PrimaryButton(
            "Share with your network", { vm.created?.let { shareActivity(context, it) } },
            brush = Brush.horizontalGradient(listOf(Color(0xFF29C5E6), Color(0xFF3D7BF2))), leading = Icons.Outlined.IosShare,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(14.dp))
        OutlinePillButton("Return to Home", onDone, color = SpawnTheme.colors.text)
    }
}
// endregion
