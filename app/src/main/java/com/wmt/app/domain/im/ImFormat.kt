package com.wmt.app.domain.im

/**
 * Message formatting: a handful of markers, read the same way on the web and here. The
 * body stays plain text on the server; this decides how it is shown.
 *
 * | Typed                    | Shows                                  |
 * |--------------------------|----------------------------------------|
 * | `*bold*`                 | bold                                   |
 * | `_italic_`               | italic                                 |
 * | `~strike~`               | strikethrough                          |
 * | `` `code` ``             | inline code, nothing inside formatted  |
 * | a fenced block (```)     | a code block, nothing inside formatted |
 * | `https://…` `www.…`      | a link                                 |
 *
 * Nothing here is HTML or Markdown: anything that does not match a rule exactly is shown
 * as typed.
 */
sealed interface FormatNode {
    data class Text(val text: String) : FormatNode
    data class Bold(val children: List<FormatNode>) : FormatNode
    data class Italic(val children: List<FormatNode>) : FormatNode
    data class Strike(val children: List<FormatNode>) : FormatNode
    data class Code(val text: String) : FormatNode
    data class CodeBlock(val text: String) : FormatNode

    /** [url] is what opens: a `www.` link opens as `https://`. */
    data class Link(val text: String, val url: String) : FormatNode
}

private const val FENCE = "```"
private const val MARKERS = "*_~"
private const val OPEN_AFTER = "([{\"'"
private const val CLOSE_BEFORE = ".,!?;:)]}\"'-"
private const val LINK_TRAILING = ".,!?;:'\"*_~"

/** Parses [body] into the nodes it shows as. */
fun parseMessage(body: String): List<FormatNode> {
    val out = mutableListOf<FormatNode>()
    var cursor = 0
    var searchFrom = 0
    while (true) {
        val block = findCodeBlock(body, searchFrom) ?: break
        var before = body.substring(cursor, block.start)
        // The block sits on its own lines, so the newline that led into it is not text.
        if (before.endsWith("\n")) before = before.dropLast(1)
        out += parseInline(before)
        out += FormatNode.CodeBlock(block.code)
        cursor = block.end
        // Likewise the newline that leads out of it.
        if (cursor < body.length && body[cursor] == '\n') cursor++
        searchFrom = cursor
    }
    out += parseInline(body.substring(cursor))
    return mergeText(out)
}

/**
 * The body with every marker removed: what a one-line preview or a notification shows.
 * A code block keeps the line breaks that separated it from the text around it.
 */
fun plainText(body: String): String {
    val out = StringBuilder()
    var afterBlock = false
    for (node in parseMessage(body)) {
        if (node is FormatNode.CodeBlock) {
            if (out.isNotEmpty()) out.append('\n')
            out.append(node.text)
            afterBlock = true
        } else {
            if (afterBlock) out.append('\n')
            afterBlock = false
            out.append(node.plain())
        }
    }
    return out.toString()
}

private fun FormatNode.plain(): String = when (this) {
    is FormatNode.Text -> text
    is FormatNode.Bold -> children.joinToString("") { it.plain() }
    is FormatNode.Italic -> children.joinToString("") { it.plain() }
    is FormatNode.Strike -> children.joinToString("") { it.plain() }
    is FormatNode.Code -> text
    is FormatNode.CodeBlock -> text
    is FormatNode.Link -> text
}

// --- Code blocks -------------------------------------------------------------

private data class CodeBlockMatch(val start: Int, val end: Int, val code: String)

/**
 * The first fenced block at or after [from]: a line of three backticks, the code, a line
 * of three backticks. The newline after the opening fence and the one before the closing
 * fence belong to the fences, not the code. An empty block stays as typed.
 */
private fun findCodeBlock(s: String, from: Int): CodeBlockMatch? {
    var open = s.indexOf(FENCE, from)
    while (open >= 0) {
        val atLineStart = open == 0 || s[open - 1] == '\n'
        val contentStart = open + FENCE.length + 1
        if (atLineStart && open + FENCE.length < s.length && s[open + FENCE.length] == '\n') {
            var close = s.indexOf("\n$FENCE", contentStart - 1)
            while (close >= 0) {
                val after = close + 1 + FENCE.length
                val atLineEnd = after == s.length || s[after] == '\n'
                if (atLineEnd) {
                    // The first closing fence ends the block; an empty block stays as typed.
                    val code = if (close >= contentStart) s.substring(contentStart, close) else ""
                    if (code.isNotEmpty()) return CodeBlockMatch(open, after, code)
                    break
                }
                close = s.indexOf("\n$FENCE", close + 1)
            }
        }
        open = s.indexOf(FENCE, open + 1)
    }
    return null
}

// --- Inline ------------------------------------------------------------------

private fun parseInline(s: String): List<FormatNode> {
    val out = mutableListOf<FormatNode>()
    val text = StringBuilder()
    fun flush() {
        if (text.isNotEmpty()) {
            out += FormatNode.Text(text.toString())
            text.clear()
        }
    }

    var i = 0
    while (i < s.length) {
        val c = s[i]

        if (c == '`') {
            // An empty pair stays as typed, and must not pair with a later backtick.
            if (i + 1 < s.length && s[i + 1] == '`') {
                text.append("``")
                i += 2
                continue
            }
            val end = codeSpanEnd(s, i)
            if (end > 0) {
                flush()
                out += FormatNode.Code(s.substring(i + 1, end))
                i = end + 1
                continue
            }
        }

        if (mayOpenAt(s, i)) {
            val linkEnd = linkEnd(s, i)
            if (linkEnd > i) {
                flush()
                val raw = s.substring(i, linkEnd)
                val url = if (raw.startsWith("www.", ignoreCase = true)) "https://$raw" else raw
                out += FormatNode.Link(raw, url)
                i = linkEnd
                continue
            }
            if (c in MARKERS && i + 1 < s.length && !s[i + 1].isWhitespace() && s[i + 1] != c) {
                val close = closingMarker(s, i, c)
                if (close > 0) {
                    flush()
                    val children = mergeText(parseInline(s.substring(i + 1, close)))
                    out += when (c) {
                        '*' -> FormatNode.Bold(children)
                        '_' -> FormatNode.Italic(children)
                        else -> FormatNode.Strike(children)
                    }
                    i = close + 1
                    continue
                }
            }
        }

        text.append(c)
        i++
    }
    flush()
    return out
}

/** Where a marker or a link may start: the start, after whitespace, an opener or a marker. */
private fun mayOpenAt(s: String, i: Int): Boolean {
    if (i == 0) return true
    val prev = s[i - 1]
    return prev.isWhitespace() || prev in OPEN_AFTER || prev in MARKERS
}

/** The index of the backtick closing a span opened at [open], on the same line; -1 if none. */
private fun codeSpanEnd(s: String, open: Int): Int {
    var k = open + 1
    while (k < s.length) {
        when (s[k]) {
            '\n' -> return -1
            '`' -> return if (k > open + 1) k else -1
        }
        k++
    }
    return -1
}

/**
 * The first [marker] on the same line that follows a non-space and is followed by the
 * end, whitespace, closing punctuation or another marker. Code spans are skipped whole,
 * so a marker inside one never closes anything. -1 when the marker never closes.
 */
private fun closingMarker(s: String, open: Int, marker: Char): Int {
    var k = open + 1
    while (k < s.length) {
        val c = s[k]
        if (c == '\n') return -1
        if (c == '`') {
            val end = codeSpanEnd(s, k)
            if (end > 0) {
                k = end + 1
                continue
            }
        }
        if (c == marker && k > open + 1 && !s[k - 1].isWhitespace()) {
            val next = s.getOrNull(k + 1)
            if (next == null || next.isWhitespace() || next in CLOSE_BEFORE || next in MARKERS) return k
        }
        k++
    }
    return -1
}

/**
 * The end (exclusive) of a link starting at [start], or [start] when there is none. Only
 * `http://`, `https://` and `www.` count, so `javascript:` is never tappable. The link
 * runs to whitespace, `<`, `>` or `"`, then loses trailing punctuation and any `)` with
 * no `(` to match it inside the link.
 */
private fun linkEnd(s: String, start: Int): Int {
    val rest = s.substring(start)
    val prefix = listOf("https://", "http://", "www.").firstOrNull { rest.startsWith(it, ignoreCase = true) }
        ?: return start
    var end = start
    while (end < s.length && !s[end].isWhitespace() && s[end] != '<' && s[end] != '>' && s[end] != '"') end++

    while (end > start) {
        val last = s[end - 1]
        val candidate = s.substring(start, end)
        val unmatchedParen = last == ')' && candidate.count { it == ')' } > candidate.count { it == '(' }
        if (last in LINK_TRAILING || unmatchedParen) end-- else break
    }
    return if (end - start > prefix.length) end else start
}

/** Joins neighbouring text nodes, so "a" + "``" + "b" reads as one run. */
private fun mergeText(nodes: List<FormatNode>): List<FormatNode> {
    val out = mutableListOf<FormatNode>()
    for (node in nodes) {
        val last = out.lastOrNull()
        if (node is FormatNode.Text && last is FormatNode.Text) {
            out[out.lastIndex] = FormatNode.Text(last.text + node.text)
        } else if (!(node is FormatNode.Text && node.text.isEmpty())) {
            out += node
        }
    }
    return out
}

// --- Composer ----------------------------------------------------------------

/** The text after a formatting action, and the selection to put back. */
data class Wrapped(val text: String, val selectionStart: Int, val selectionEnd: Int)

/**
 * Bold, Italic, Strikethrough and Code in the composer.
 *
 * - Nothing selected: inserts the pair with the cursor between.
 * - Already wrapped (markers just outside the selection, or the selection's own first and
 *   last characters): unwraps.
 * - Otherwise wraps, leaving spaces at the edges of the selection outside the markers,
 *   so "  word " becomes "  *word* " rather than "*  word *", which would not render.
 */
fun wrapSelection(value: String, start: Int, end: Int, marker: String): Wrapped {
    val from = minOf(start, end).coerceIn(0, value.length)
    val to = maxOf(start, end).coerceIn(0, value.length)
    val m = marker.length

    val selected = value.substring(from, to)
    val innerFrom = from + (selected.length - selected.trimStart().length)
    val innerTo = to - (selected.length - selected.trimEnd().length)

    if (innerFrom >= innerTo) {
        val inserted = value.substring(0, from) + marker + marker + value.substring(from)
        return Wrapped(inserted, from + m, from + m)
    }

    // Markers just outside the selection.
    if (innerFrom >= m && innerTo + m <= value.length &&
        value.substring(innerFrom - m, innerFrom) == marker &&
        value.substring(innerTo, innerTo + m) == marker
    ) {
        val text = value.substring(0, innerFrom - m) +
            value.substring(innerFrom, innerTo) +
            value.substring(innerTo + m)
        return Wrapped(text, innerFrom - m, innerTo - m)
    }

    // Markers selected along with the text.
    val inner = value.substring(innerFrom, innerTo)
    if (inner.length >= 2 * m && inner.startsWith(marker) && inner.endsWith(marker)) {
        val text = value.substring(0, innerFrom) + inner.substring(m, inner.length - m) + value.substring(innerTo)
        return Wrapped(text, innerFrom, innerTo - 2 * m)
    }

    val text = value.substring(0, innerFrom) + marker + inner + marker + value.substring(innerTo)
    return Wrapped(text, innerFrom + m, innerTo + m)
}
