package com.downnet.update

/**
 * The slice of markdown CI changelogs use — `###` headings, `- ` bullets,
 * inline `code` and **bold** — parsed into blocks a composable can draw.
 * Anything else stays literal text, so an unusual changelog still reads fine.
 */
object ChangelogMarkdown {

    sealed interface Span {
        val text: String

        data class Plain(override val text: String) : Span
        data class Bold(override val text: String) : Span
        data class Code(override val text: String) : Span
    }

    sealed interface Block {
        data class Heading(val level: Int, val spans: List<Span>) : Block
        data class Bullet(val depth: Int, val spans: List<Span>) : Block
        data class Paragraph(val spans: List<Span>) : Block
    }

    private val HEADING = Regex("^(#{1,6})\\s+(.*?)\\s*#*\\s*$")
    private val BULLET = Regex("^(\\s*)[-*+]\\s+(.*)$")

    fun parse(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = StringBuilder()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += Block.Paragraph(inline(paragraph.toString()))
                paragraph.clear()
            }
        }
        for (rawLine in markdown.replace("\r\n", "\n").lines()) {
            val line = rawLine.trimEnd()
            val heading = HEADING.matchEntire(line.trimStart())
            val bullet = BULLET.matchEntire(line)
            when {
                line.isBlank() -> flushParagraph()
                heading != null -> {
                    flushParagraph()
                    blocks += Block.Heading(heading.groupValues[1].length, inline(heading.groupValues[2]))
                }
                bullet != null -> {
                    flushParagraph()
                    val indent = bullet.groupValues[1].replace("\t", "    ").length
                    blocks += Block.Bullet((indent / 2).coerceAtMost(MAX_DEPTH), inline(bullet.groupValues[2].trim()))
                }
                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(line.trim())
                }
            }
        }
        flushParagraph()
        return blocks
    }

    /** Inline `code` and **bold**; an unclosed marker stays literal. */
    fun inline(text: String): List<Span> {
        val spans = mutableListOf<Span>()
        val plain = StringBuilder()
        fun flush() {
            if (plain.isNotEmpty()) {
                spans += Span.Plain(plain.toString())
                plain.clear()
            }
        }
        var i = 0
        while (i < text.length) {
            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    flush()
                    spans += Span.Code(text.substring(i + 1, end))
                    i = end + 1
                    continue
                }
            } else if (text.startsWith("**", i)) {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    flush()
                    spans += Span.Bold(text.substring(i + 2, end))
                    i = end + 2
                    continue
                }
                plain.append("**")
                i += 2
                continue
            }
            plain.append(text[i])
            i++
        }
        flush()
        return spans
    }

    private const val MAX_DEPTH = 3
}
