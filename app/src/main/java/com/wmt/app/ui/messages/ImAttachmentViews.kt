package com.wmt.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.wmt.app.domain.im.ImAttachment
import com.wmt.app.domain.im.PendingFile
import com.wmt.app.domain.im.fileSizeLabel
import com.wmt.app.domain.im.isExpired
import com.wmt.app.domain.im.showsInline
import com.wmt.app.ui.theme.MediaBackdrop
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** A sent message's files: images as thumbnails, everything else as a row. */
@Composable
fun AttachmentList(
    attachments: List<ImAttachment>,
    content: Color,
    onView: (ImAttachment) -> Unit,
    onOpen: (ImAttachment) -> Unit,
    onSave: (ImAttachment) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
        attachments.forEach { attachment ->
            val expired = attachment.isExpired()
            if (attachment.showsInline && !expired) {
                AsyncImage(
                    // Loaded through the app's image loader, which carries the token.
                    model = attachment.inlineUrl,
                    contentDescription = attachment.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .widthIn(max = 240.dp)
                        .heightIn(min = 80.dp, max = 240.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = "View image") { onView(attachment) },
                )
                ExpiryLine(attachment, content)
            } else {
                FileRow(attachment, expired, content, onOpen, onSave)
            }
        }
    }
}

@Composable
private fun FileRow(
    attachment: ImAttachment,
    expired: Boolean,
    content: Color,
    onOpen: (ImAttachment) -> Unit,
    onSave: (ImAttachment) -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(content.copy(alpha = 0.08f))
                .clickable(enabled = !expired, onClickLabel = "Open file") { onOpen(attachment) }
                .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
        ) {
            Icon(
                if (expired) Icons.Outlined.BrokenImage else Icons.AutoMirrored.Outlined.InsertDriveFile,
                contentDescription = null,
                tint = content,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.widthIn(max = 180.dp)) {
                Text(
                    attachment.name,
                    color = content,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    fileSizeLabel(attachment.size),
                    color = content.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (!expired) {
                IconButton(onClick = { onSave(attachment) }) {
                    Icon(Icons.Default.Download, contentDescription = "Save ${attachment.name}", tint = content)
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }
        ExpiryLine(attachment, content)
    }
}

/** "Available until 7 Dec 2026", or "Attachment expired" with nothing to tap. */
@Composable
private fun ExpiryLine(attachment: ImAttachment, content: Color) {
    val text = if (attachment.isExpired()) {
        "Attachment expired"
    } else {
        attachment.expiresAt?.let {
            "Available until " + DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
                .format(it.atZone(ZoneId.systemDefault()))
        }
    } ?: return
    Text(text, color = content.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
}

/** The files of a message still on its way. */
@Composable
fun PendingFilesList(files: List<PendingFile>, content: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = 4.dp)) {
        files.forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.AutoMirrored.Outlined.InsertDriveFile,
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    file.name,
                    color = content,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 200.dp),
                )
            }
        }
    }
}

/** Picked files above the composer, each removable. */
@Composable
fun ComposerFileChips(files: List<PendingFile>, onRemove: (PendingFile) -> Unit) {
    if (files.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        files.forEach { file ->
            InputChip(
                selected = false,
                onClick = { onRemove(file) },
                label = {
                    Text(
                        file.name + (file.size?.let { " · ${fileSizeLabel(it)}" } ?: ""),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 200.dp),
                    )
                },
                trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove ${file.name}") },
            )
        }
    }
}

/** Full screen, pinch to zoom. */
@Composable
fun ImageViewer(attachment: ImAttachment, onSave: (ImAttachment) -> Unit, onDismiss: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, MAX_ZOOM)
        offset = if (scale > 1f) offset + pan else Offset.Zero
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MediaBackdrop),
        ) {
            AsyncImage(
                model = attachment.inlineUrl,
                contentDescription = attachment.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                    .transformable(transform),
            )
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    attachment.name,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                )
                if (!attachment.isExpired()) {
                    IconButton(onClick = { onSave(attachment) }) {
                        Icon(Icons.Default.Download, contentDescription = "Save", tint = Color.White)
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }
        }
    }
}

private const val MAX_ZOOM = 5f
