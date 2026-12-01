package com.downnet.update

import com.downnet.update.ChangelogMarkdown.Block
import com.downnet.update.ChangelogMarkdown.Span
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogMarkdownTest {

    @Test
    fun `release notes from changelog py render as headings and bullets`() {
        val md = """
            ### New
            - Share sheet chip
            - **Faster** merges with `ffmpeg -c copy`

            ### Fixes
            - Crash on rotate
        """.trimIndent()
        assertEquals(
            listOf(
                Block.Heading(3, listOf(Span.Plain("New"))),
                Block.Bullet(0, listOf(Span.Plain("Share sheet chip"))),
                Block.Bullet(
                    0,
                    listOf(Span.Bold("Faster"), Span.Plain(" merges with "), Span.Code("ffmpeg -c copy")),
                ),
                Block.Heading(3, listOf(Span.Plain("Fixes"))),
                Block.Bullet(0, listOf(Span.Plain("Crash on rotate"))),
            ),
            ChangelogMarkdown.parse(md),
        )
    }

    @Test
    fun `dev changelog keeps conventional-commit prefixes as text`() {
        val blocks = ChangelogMarkdown.parse("- refactor: section markers in shared files\r\n- fix: crash")
        assertEquals(
            listOf(
                Block.Bullet(0, listOf(Span.Plain("refactor: section markers in shared files"))),
                Block.Bullet(0, listOf(Span.Plain("fix: crash"))),
            ),
            blocks,
        )
    }

    @Test
    fun `paragraph lines join and nested bullets get depth`() {
        val blocks = ChangelogMarkdown.parse("First line\nsecond line\n\n- top\n  - nested\n* star")
        assertEquals(
            listOf(
                Block.Paragraph(listOf(Span.Plain("First line second line"))),
                Block.Bullet(0, listOf(Span.Plain("top"))),
                Block.Bullet(1, listOf(Span.Plain("nested"))),
                Block.Bullet(0, listOf(Span.Plain("star"))),
            ),
            blocks,
        )
    }

    @Test
    fun `unclosed or empty markers stay literal`() {
        assertEquals(listOf(Span.Plain("a **b c")), ChangelogMarkdown.inline("a **b c"))
        assertEquals(listOf(Span.Plain("tick ` here")), ChangelogMarkdown.inline("tick ` here"))
        assertEquals(listOf(Span.Plain("empty `` code")), ChangelogMarkdown.inline("empty `` code"))
        assertEquals(listOf(Span.Plain("#hashtag")), (ChangelogMarkdown.parse("#hashtag").single() as Block.Paragraph).spans)
    }

    @Test
    fun `bold line is not mistaken for a bullet`() {
        assertEquals(
            listOf(Block.Paragraph(listOf(Span.Bold("Breaking"), Span.Plain(" change")))),
            ChangelogMarkdown.parse("**Breaking** change"),
        )
    }
}
