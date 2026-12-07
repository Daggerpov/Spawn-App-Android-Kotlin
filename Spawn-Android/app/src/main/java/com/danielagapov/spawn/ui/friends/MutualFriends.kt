package com.danielagapov.spawn.ui.friends

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.danielagapov.spawn.core.model.BaseUserDTO
import com.danielagapov.spawn.core.model.MinimalFriendDTO
import com.danielagapov.spawn.ui.components.Avatar
import com.danielagapov.spawn.ui.theme.SpawnTheme
import com.danielagapov.spawn.ui.theme.onest

private const val PREVIEW_LIMIT = 3

private val MinimalFriendDTO.label get() = name?.takeIf { it.isNotBlank() } ?: username ?: "friend"

/** Marks an avatar as a button for screen readers; replaces the initials and image text it would otherwise read out. */
private fun Modifier.mutualFriendButton(friend: MinimalFriendDTO, onClick: () -> Unit) = this
    .clickable(role = Role.Button, onClick = onClick)
    .clearAndSetSemantics {
        contentDescription = "Mutual friend ${friend.label}"
        role = Role.Button
    }

/**
 * "N mutual friends" on a user row, led by up to 3 overlapping 20dp avatars of who they are. Each avatar opens
 * that person's profile, like tapping a row does. Servers that don't send the people yet leave just the text.
 */
@Composable
fun MutualFriendsLine(
    count: Int,
    friends: List<MinimalFriendDTO>,
    onOpenProfile: (BaseUserDTO) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (count <= 0) return
    val c = SpawnTheme.colors
    val shown = friends.take(PREVIEW_LIMIT)
    Row(modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (shown.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                shown.forEachIndexed { i, f ->
                    Avatar(
                        f.profilePicture, f.label, 20.dp,
                        Modifier.zIndex((shown.size - i).toFloat()).mutualFriendButton(f) { onOpenProfile(f.toBase()) },
                        border = BorderStroke(1.5.dp, c.background),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
        }
        Text(
            if (count == 1) "1 mutual friend" else "$count mutual friends",
            style = onest(12.sp), color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "Mutual friends" on someone's profile: a row of everyone you both know, each opening their profile. */
@Composable
fun MutualFriendsSection(friends: List<MinimalFriendDTO>, onOpenProfile: (BaseUserDTO) -> Unit, modifier: Modifier = Modifier) {
    if (friends.isEmpty()) return
    val c = SpawnTheme.colors
    Column(modifier.fillMaxWidth()) {
        Text("Mutual friends", style = onest(16.sp, FontWeight.SemiBold), color = c.textSecondary, modifier = Modifier.padding(horizontal = 32.dp))
        Spacer(Modifier.height(10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(friends, key = { it.id }) { f ->
                Column(
                    Modifier.width(68.dp).clip(RoundedCornerShape(12.dp)).mutualFriendButton(f) { onOpenProfile(f.toBase()) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Avatar(f.profilePicture, f.label, 56.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        f.toBase().firstName, style = onest(12.sp, FontWeight.Medium), color = c.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
