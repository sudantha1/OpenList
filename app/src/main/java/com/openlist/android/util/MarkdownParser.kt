package com.openlist.android.util

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

@Immutable
sealed interface MarkdownBlock {
    @Immutable
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    @Immutable
    data class Paragraph(val text: String) : MarkdownBlock
    @Immutable
    data class CodeFence(val language: String, val code: String) : MarkdownBlock
    @Immutable
    data class BlockQuote(val text: String) : MarkdownBlock
    @Immutable
    data class BulletItem(val bullet: String, val text: String) : MarkdownBlock
    @Immutable
    data object Divider : MarkdownBlock
}

object MarkdownParser {

    private val HEADING_REGEX = Regex("^(#{1,6})\\s+(.+)$")
    private val DIVIDER_REGEX = Regex("^\\s*([-*_]){3,}\\s*$")
    private val TASK_ITEM_REGEX = Regex("^\\s*[-*+]\\s+\\[([ xX])]\\s+(.+)$")
    private val BULLET_ITEM_REGEX = Regex("^\\s*[-*+]\\s+(.+)$")
    private val ORDERED_ITEM_REGEX = Regex("^\\s*(\\d+\\.)\\s+(.+)$")

    fun parseBlocks(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var index = 0
        val paragraphBuffer = StringBuilder()

        fun flushParagraph() {
            val content = paragraphBuffer.toString().trim()
            if (content.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(content))
            }
            paragraphBuffer.clear()
        }

        while (index < lines.size) {
            val line = lines[index]
            val trimmed = line.trim()

            if (trimmed.startsWith("```")) {
                flushParagraph()
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                index++
                while (index < lines.size && !lines[index].trim().startsWith("```")) {
                    codeLines.add(lines[index])
                    index++
                }
                blocks.add(MarkdownBlock.CodeFence(lang, codeLines.joinToString("\n")))
                index++
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                index++
                continue
            }

            if (DIVIDER_REGEX.matches(trimmed)) {
                flushParagraph()
                blocks.add(MarkdownBlock.Divider)
                index++
                continue
            }

            val headingMatch = HEADING_REGEX.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                blocks.add(MarkdownBlock.Heading(level, headingMatch.groupValues[2].trim()))
                index++
                continue
            }

            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (index < lines.size && lines[index].trim().startsWith(">")) {
                    quoteLines.add(lines[index].trim().removePrefix(">").trimStart())
                    index++
                }
                blocks.add(MarkdownBlock.BlockQuote(quoteLines.joinToString("\n")))
                continue
            }

            val taskMatch = TASK_ITEM_REGEX.matchEntire(line)
            if (taskMatch != null) {
                flushParagraph()
                val checked = taskMatch.groupValues[1].equals("x", ignoreCase = true)
                blocks.add(MarkdownBlock.BulletItem(if (checked) "☑" else "☐", taskMatch.groupValues[2]))
                index++
                continue
            }

            val bulletMatch = BULLET_ITEM_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                blocks.add(MarkdownBlock.BulletItem("•", bulletMatch.groupValues[1]))
                index++
                continue
            }

            val orderedMatch = ORDERED_ITEM_REGEX.matchEntire(line)
            if (orderedMatch != null) {
                flushParagraph()
                blocks.add(MarkdownBlock.BulletItem(orderedMatch.groupValues[1], orderedMatch.groupValues[2]))
                index++
                continue
            }

            if (paragraphBuffer.isNotEmpty()) {
                paragraphBuffer.append(' ')
            }
            paragraphBuffer.append(trimmed)
            index++
        }
        flushParagraph()
        return blocks
    }

    fun formatInline(
        raw: String,
        codeBackground: Color,
        linkColor: Color
    ): AnnotatedString = buildAnnotatedString {
        var i = 0
        val n = raw.length
        while (i < n) {
            when {
                raw.startsWith("`", i) -> {
                    val end = raw.indexOf('`', i + 1)
                    if (end > i + 1) {
                        val startOut = length
                        append(raw.substring(i + 1, end))
                        addStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBackground
                            ),
                            startOut,
                            length
                        )
                        i = end + 1
                    } else {
                        append('`')
                        i++
                    }
                }
                raw.startsWith("**", i) -> {
                    val end = raw.indexOf("**", i + 2)
                    if (end > i + 2) {
                        val startOut = length
                        append(raw.substring(i + 2, end))
                        addStyle(SpanStyle(fontWeight = FontWeight.Bold), startOut, length)
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                raw.startsWith("~~", i) -> {
                    val end = raw.indexOf("~~", i + 2)
                    if (end > i + 2) {
                        val startOut = length
                        append(raw.substring(i + 2, end))
                        addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), startOut, length)
                        i = end + 2
                    } else {
                        append("~~")
                        i += 2
                    }
                }
                raw.startsWith("*", i) -> {
                    val end = raw.indexOf('*', i + 1)
                    if (end > i + 1) {
                        val startOut = length
                        append(raw.substring(i + 1, end))
                        addStyle(SpanStyle(fontStyle = FontStyle.Italic), startOut, length)
                        i = end + 1
                    } else {
                        append('*')
                        i++
                    }
                }
                raw.startsWith("[", i) -> {
                    val closeBracket = raw.indexOf(']', i + 1)
                    val openParen = if (closeBracket != -1 && closeBracket + 1 < n && raw[closeBracket + 1] == '(') {
                        closeBracket + 1
                    } else {
                        -1
                    }
                    val closeParen = if (openParen != -1) raw.indexOf(')', openParen + 1) else -1
                    if (closeBracket > i && closeParen > openParen) {
                        val label = raw.substring(i + 1, closeBracket)
                        val url = raw.substring(openParen + 1, closeParen)
                        val startOut = length
                        append(label)
                        addStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            ),
                            startOut,
                            length
                        )
                        addStringAnnotation("URL", url, startOut, length)
                        i = closeParen + 1
                    } else {
                        append('[')
                        i++
                    }
                }
                else -> {
                    append(raw[i])
                    i++
                }
            }
        }
    }
}
