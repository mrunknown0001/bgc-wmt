package com.wmt.app.domain.im

import com.wmt.app.domain.im.FormatNode.Bold
import com.wmt.app.domain.im.FormatNode.Code
import com.wmt.app.domain.im.FormatNode.CodeBlock
import com.wmt.app.domain.im.FormatNode.Italic
import com.wmt.app.domain.im.FormatNode.Link
import com.wmt.app.domain.im.FormatNode.Strike
import com.wmt.app.domain.im.FormatNode.Text
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The formatting rules, one behaviour per test. The web reads the same markers the same
 * way, so a difference here is a message that looks different on the two.
 */
class ImFormatTest {

    @Test
    fun `each marker`() {
        assertEquals(listOf(Bold(listOf(Text("bold")))), parseMessage("*bold*"))
        assertEquals(listOf(Italic(listOf(Text("italic")))), parseMessage("_italic_"))
        assertEquals(listOf(Strike(listOf(Text("gone")))), parseMessage("~gone~"))
        assertEquals(listOf(Text("run "), Code("ls -la"), Text(" now")), parseMessage("run `ls -la` now"))
    }

    @Test
    fun `markers nest`() {
        assertEquals(
            listOf(Bold(listOf(Text("very "), Italic(listOf(Text("big")))))),
            parseMessage("*very _big_*"),
        )
    }

    @Test
    fun `a marker closes before punctuation`() {
        assertEquals(listOf(Text("it's "), Bold(listOf(Text("done"))), Text(".")), parseMessage("it's *done*."))
        assertEquals(listOf(Text("("), Italic(listOf(Text("aside"))), Text(")")), parseMessage("(_aside_)"))
    }

    @Test
    fun `markers that never close stay as typed`() {
        assertEquals(listOf(Text("snake_case_name")), parseMessage("snake_case_name"))
        assertEquals(listOf(Text("2*3*4")), parseMessage("2*3*4"))
        assertEquals(listOf(Text("* not bold*")), parseMessage("* not bold*"))
        assertEquals(listOf(Text("**")), parseMessage("**"))
    }

    @Test
    fun `a marker does not cross a line break`() {
        assertEquals(listOf(Text("*one\ntwo*")), parseMessage("*one\ntwo*"))
    }

    @Test
    fun `nothing inside inline code is formatted or linked`() {
        assertEquals(
            listOf(Code("*not bold* https://x.test")),
            parseMessage("`*not bold* https://x.test`"),
        )
        // A marker inside code does not close one opened outside it.
        assertEquals(
            listOf(Bold(listOf(Text("a "), Code("b*"), Text(" c")))),
            parseMessage("*a `b*` c*"),
        )
    }

    @Test
    fun `an empty code pair stays as typed`() {
        assertEquals(listOf(Text("use `` then "), Code("x")), parseMessage("use `` then `x`"))
    }

    @Test
    fun `a code block between two lines`() {
        assertEquals(
            listOf(Text("before"), CodeBlock("val x = *1*\nhttps://x.test"), Text("after")),
            parseMessage("before\n```\nval x = *1*\nhttps://x.test\n```\nafter"),
        )
    }

    @Test
    fun `a code block on its own keeps its inner blank lines`() {
        assertEquals(listOf(CodeBlock("a\n\nb")), parseMessage("```\na\n\nb\n```"))
    }

    @Test
    fun `an empty code block stays as typed`() {
        assertEquals(listOf(Text("```\n```")), parseMessage("```\n```"))
    }

    @Test
    fun `a link followed by a full stop`() {
        assertEquals(
            listOf(Text("see "), Link("https://wmt.test/a", "https://wmt.test/a"), Text(".")),
            parseMessage("see https://wmt.test/a."),
        )
    }

    @Test
    fun `a link inside brackets`() {
        assertEquals(
            listOf(Text("("), Link("https://wmt.test", "https://wmt.test"), Text(")")),
            parseMessage("(https://wmt.test)"),
        )
    }

    @Test
    fun `a balanced bracket stays in the link`() {
        val url = "https://en.wikipedia.org/wiki/A_(b)"
        assertEquals(listOf(Link(url, url)), parseMessage(url))
    }

    @Test
    fun `www opens as https`() {
        assertEquals(
            listOf(Text("go to "), Link("www.wmt.test", "https://www.wmt.test")),
            parseMessage("go to www.wmt.test"),
        )
    }

    @Test
    fun `only http, https and www become links`() {
        assertEquals(listOf(Text("javascript:alert(1)")), parseMessage("javascript:alert(1)"))
        assertEquals(listOf(Text("ftp://wmt.test")), parseMessage("ftp://wmt.test"))
    }

    @Test
    fun `a link starts only where a marker could`() {
        assertEquals(listOf(Text("xhttps://wmt.test")), parseMessage("xhttps://wmt.test"))
    }

    @Test
    fun `plain text drops the markers and keeps the words`() {
        assertEquals("very big, run ls and see https://x.test", plainText("*very _big_*, run `ls` and see https://x.test"))
        assertEquals("snake_case_name", plainText("snake_case_name"))
        assertEquals("a\ncode\nb", plainText("a\n```\ncode\n```\nb"))
    }

    @Test
    fun `wrap a selection`() {
        assertEquals(Wrapped("say *hello* now", 5, 10), wrapSelection("say hello now", 4, 9, "*"))
    }

    @Test
    fun `wrapping leaves the spaces at the edges outside`() {
        assertEquals(Wrapped("say _hello_ now", 5, 10), wrapSelection("say hello now", 3, 10, "_"))
    }

    @Test
    fun `wrapping an already wrapped selection unwraps it`() {
        // Markers just outside the selection.
        assertEquals(Wrapped("say hello now", 4, 9), wrapSelection("say *hello* now", 5, 10, "*"))
        // Markers selected with the text.
        assertEquals(Wrapped("say hello now", 4, 9), wrapSelection("say ~hello~ now", 4, 11, "~"))
    }

    @Test
    fun `an empty selection inserts the pair with the cursor between`() {
        assertEquals(Wrapped("say `` now", 5, 5), wrapSelection("say  now", 4, 4, "`"))
        assertEquals(Wrapped("**", 1, 1), wrapSelection("", 0, 0, "*"))
    }
}
