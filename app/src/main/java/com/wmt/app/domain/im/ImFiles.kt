package com.wmt.app.domain.im

import java.time.Instant

/**
 * What is wrong with one picked file, by the server's limits, or null when it may be
 * sent. Checked before uploading so a refusal costs nothing; the server checks again,
 * by content as well as extension, and always refuses SVG and HTML.
 *
 * @param size in bytes; unknown (null) passes, and the server decides.
 */
fun fileProblem(name: String, size: Long?, limits: ImLimits): String? {
    val extension = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    if (extension.isEmpty() || extension !in limits.allowedExtensions.map { it.lowercase() }) {
        return "$name: that file type cannot be sent."
    }
    val maxBytes = limits.maxAttachmentMb.toLong() * BYTES_PER_MB
    if (size != null && limits.maxAttachmentMb > 0 && size > maxBytes) {
        return "$name is larger than ${limits.maxAttachmentMb} MB."
    }
    return null
}

/** The problem with adding [adding] to the [already] picked, or null. */
fun filesProblem(already: Int, adding: List<PendingFile>, limits: ImLimits): String? {
    if (already + adding.size > limits.maxAttachmentsPerMessage) {
        return "You can send at most ${limits.maxAttachmentsPerMessage} files in one message."
    }
    return adding.firstNotNullOfOrNull { fileProblem(it.name, it.size, limits) }
}

/**
 * Whether an attachment can no longer be downloaded. A message loaded before the file
 * was purged can still say `expired: false`, so the date counts too.
 */
fun ImAttachment.isExpired(now: Instant = Instant.now()): Boolean =
    expired || apiUrl == null || (expiresAt != null && !expiresAt.isAfter(now))

/** An image that can be shown in the bubble. */
val ImAttachment.showsInline: Boolean get() = isImage && inlineUrl != null

/** "48 KB", "1.2 MB". */
fun fileSizeLabel(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes < BYTES_PER_KB -> "$bytes B"
    bytes < BYTES_PER_MB -> "${(bytes + BYTES_PER_KB / 2) / BYTES_PER_KB} KB"
    else -> "%.1f MB".format(java.util.Locale.ROOT, bytes.toDouble() / BYTES_PER_MB)
}

private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
