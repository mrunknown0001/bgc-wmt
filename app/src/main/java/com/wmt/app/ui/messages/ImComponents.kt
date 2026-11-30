package com.wmt.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wmt.app.domain.im.CustomStatus
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.Presence
import com.wmt.app.domain.model.UserSummary
import com.wmt.app.ui.components.UserAvatar
import com.wmt.app.ui.theme.dotColor

/** A presence dot with its own content description ("Online", "Away", …). */
@Composable
fun PresenceDot(presence: Presence, modifier: Modifier = Modifier, size: Dp = 10.dp) {
    Box(
        modifier = modifier
            .size(size)
            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            .background(presence.dotColor(), CircleShape)
            .semantics { contentDescription = presence.label },
    )
}

/** A person's avatar, with a presence dot on its corner when [presence] is known. */
@Composable
fun PersonAvatar(
    id: Long,
    name: String,
    avatarUrl: String?,
    presence: Presence?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    Box(modifier = modifier) {
        UserAvatar(user = summaryOf(id, name, avatarUrl), size = size)
        if (presence != null) {
            PresenceDot(
                presence = presence,
                size = (size.value * DOT_RATIO).dp.coerceAtLeast(10.dp),
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

/**
 * A conversation's picture. Direct: the other person, with their presence dot. Group: the
 * group picture when one is set, else the initials of the group name.
 */
@Composable
fun ConversationAvatar(conversation: ImConversation, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    if (conversation.isGroup) {
        val picture = (avatarContent(conversation.name, conversation.avatarUrl) as? AvatarContent.Picture)?.url
        UserAvatar(
            // No url: UserAvatar draws the initials of the group name.
            user = summaryOf(conversation.id, conversation.name, picture),
            size = size,
            modifier = modifier,
        )
    } else {
        PersonAvatar(
            id = conversation.id,
            name = conversation.name,
            avatarUrl = conversation.avatarUrl,
            presence = conversation.status,
            size = size,
            modifier = modifier,
        )
    }
}

/** Emoji then text, on one line. Shown whatever the person's presence, offline included. */
@Composable
fun CustomStatusLine(
    status: CustomStatus?,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
) {
    if (status == null || status.isEmpty) return
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        status.emoji?.let {
            Text(it, style = style)
            if (status.text != null) Spacer(Modifier.width(4.dp))
        }
        status.text?.let {
            Text(
                it,
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * [UserAvatar] keys its colour on the id; chat ids are Long, and only the hue depends on
 * it, so folding to Int is fine.
 */
internal fun summaryOf(id: Long, name: String, avatarUrl: String?) =
    UserSummary(id = (id xor (id ushr 32)).toInt(), name = name, avatarUrl = avatarUrl)

private const val DOT_RATIO = 0.28f
