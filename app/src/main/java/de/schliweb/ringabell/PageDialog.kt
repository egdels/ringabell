// Copyright (C) 2026 Christian Kierdorf
// SPDX-License-Identifier: GPL-3.0-or-later

package de.schliweb.ringabell

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.schliweb.ringabell.core.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The texts behind the menu; the build copies them into the assets (see app/build.gradle.kts). */
enum class Page(private val file: String, val title: Int) {
    HELP("HELP", R.string.menu_help),
    PRIVACY("PRIVACY", R.string.menu_privacy),
    LICENSES("LICENSES", R.string.menu_licenses);

    /** The licenses are in English only. */
    fun asset(language: Language) = if (this == LICENSES) "docs/$file.md" else "docs/$file.${language.code}.md"
}

/** A Markdown file from the assets, shown as a scrolling dialog. Taken over from Crate. */
@Composable
fun PageDialog(page: Page, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val language = formats.language
    val document by produceState<List<MarkdownBlock>>(initialValue = emptyList(), page) {
        value = withContext(Dispatchers.IO) { loadBlocks(context, page.asset(language)) }
    }
    // A plain Dialog with its own layout: AlertDialog sizes its text slot
    // to the content and fights a fixed height, and its default width
    // shows four lines in landscape. The text scrolls between a fixed
    // title and a fixed button row.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.9f),
        ) {
            Column(Modifier.padding(24.dp)) {
                Text(
                    stringResource(page.title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                // Lazy: the licenses are long.
                LazyColumn(Modifier.weight(1f)) {
                    items(document) { block ->
                        when (block) {
                            is MarkdownBlock.Heading -> Text(
                                block.text,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                            )
                            is MarkdownBlock.Paragraph -> Text(
                                block.text,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                            is MarkdownBlock.Bullet -> Row(Modifier.padding(bottom = 6.dp)) {
                                Text("•", style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.width(8.dp))
                                Text(block.text, style = MaterialTheme.typography.bodyMedium)
                            }
                            is MarkdownBlock.Verbatim -> Text(
                                block.text,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    MainButton(stringResource(R.string.close), onClick = onDismiss)
                }
            }
        }
    }
}

sealed class MarkdownBlock {
    class Heading(val text: String) : MarkdownBlock()
    class Paragraph(val text: AnnotatedString) : MarkdownBlock()
    class Bullet(val text: AnnotatedString) : MarkdownBlock()
    class Verbatim(val text: String) : MarkdownBlock()
}

private fun loadBlocks(context: Context, asset: String): List<MarkdownBlock> =
    parseMarkdown(context.assets.open(asset).bufferedReader().use { it.readText() })

/**
 * The subset of Markdown the files use: a "#" title (left out, the dialog has
 * its own), "##" headings, paragraphs, "-" bullets with indented continuation
 * lines, ``` blocks, web addresses, and inline `code`, **bold** and *italic*.
 */
fun parseMarkdown(markdown: String): List<MarkdownBlock> {
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraph = StringBuilder()
    var bullet: StringBuilder? = null
    var verbatim = false

    fun flush() {
        bullet?.let { blocks += MarkdownBlock.Bullet(inline(it.toString())) }
        bullet = null
        if (paragraph.isNotEmpty()) {
            blocks += MarkdownBlock.Paragraph(inline(paragraph.toString()))
            paragraph.clear()
        }
    }

    // One block per paragraph, so that the list stays lazy.
    fun flushVerbatim() {
        if (paragraph.isNotBlank()) blocks += MarkdownBlock.Verbatim(paragraph.toString().trimEnd().trimIndent())
        paragraph.clear()
    }

    for (raw in markdown.lines()) {
        val line = raw.trimEnd()
        when {
            line == "```" -> {
                if (verbatim) flushVerbatim() else flush()
                verbatim = !verbatim
            }
            verbatim -> if (line.isBlank()) flushVerbatim() else paragraph.append(line).append('\n')
            line.isBlank() -> flush()
            line.startsWith("# ") -> flush()
            line.startsWith("## ") -> { flush(); blocks += MarkdownBlock.Heading(line.removePrefix("## ").trim()) }
            line.startsWith("- ") -> { flush(); bullet = StringBuilder(line.removePrefix("- ").trim()) }
            bullet != null && raw.startsWith("  ") -> bullet!!.append(' ').append(line.trim())
            else -> {
                if (bullet != null) flush()
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(line.trim())
            }
        }
    }
    flush()
    return blocks
}

private val inlineMarkup = Regex("`([^`]+)`|\\*\\*([^*]+)\\*\\*|\\*([^*]+)\\*|(https://[^\\s,;)]*[^\\s,;).])")

private val LINK = SpanStyle(textDecoration = TextDecoration.Underline)

private fun inline(text: String): AnnotatedString = buildAnnotatedString { appendInline(text) }

/** Styled spans may nest (code inside italic), so the inner text is parsed again. */
private fun AnnotatedString.Builder.appendInline(text: String) {
    var last = 0
    for (match in inlineMarkup.findAll(text)) {
        append(text.substring(last, match.range.first))
        val (code, bold, italic, address) = match.destructured
        when {
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(bold) }
            address.isNotEmpty() -> withLink(LinkAnnotation.Url(address, TextLinkStyles(LINK))) { append(address) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(italic) }
        }
        last = match.range.last + 1
    }
    append(text.substring(last))
}
