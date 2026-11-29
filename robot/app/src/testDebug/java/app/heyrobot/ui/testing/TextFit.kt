// SPDX-License-Identifier: GPL-3.0-only
package app.heyrobot.ui.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.TextLayoutResult

/**
 * fix-chip-wrap-143: every text on screen fits whole. Fails a text that is clipped, ends a line in "…", or breaks a word
 * across lines: a control narrower than its label's longest word (1.4.2, App pause's fourth wait choice one letter wide,
 * its words running down the side) always does one of the three.
 */
fun ComposeContentTestRule.textFitProblems(): List<String> {
    waitForIdle()
    val nodes = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
    val n = nodes.fetchSemanticsNodes().size
    val out = ArrayList<String>()
    for (i in 0 until n) {
        val layouts = ArrayList<TextLayoutResult>()
        nodes[i].fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        layouts.firstOrNull()?.let { out += textFitProblems(it) }
    }
    return out
}

/** What is wrong with one laid-out text: clipped, ellipsized, or a word split between two lines. */
fun textFitProblems(l: TextLayoutResult): List<String> {
    val text = l.layoutInput.text.text
    val out = ArrayList<String>()
    // Not hasVisualOverflow: the layout GetTextLayoutResult hands back has the paragraph at the full max width, so its
    // didOverflowWidth is true for every text. A line wider than the text's own box is what clipping is.
    val wide = (0 until l.lineCount).any { l.getLineRight(it) - l.getLineLeft(it) > l.size.width + 1f }
    if (l.didOverflowHeight || wide) out += "'$text' is clipped"
    for (i in 0 until l.lineCount) {
        if (l.isLineEllipsized(i)) out += "'$text' line ${i + 1} ends in …"
        if (i == l.lineCount - 1) continue
        val e = l.getLineEnd(i)
        if (e in 1 until text.length && text[e - 1].isLetterOrDigit() && text[e].isLetterOrDigit()) {
            val a = text.substring(0, e).takeLastWhile { it.isLetterOrDigit() }
            val b = text.substring(e).takeWhile { it.isLetterOrDigit() }
            out += "'$text' breaks a word after line ${i + 1}: $a|$b"
        }
    }
    return out
}

/**
 * The source side of the same fault: a plain Row holding a loop of chips, or three chips or more, crushes the last one
 * as soon as they don't fit; such a row is a FlowRow. Returns the 1-based line of each such Row in [src].
 */
fun plainRowsOfChips(src: String): List<Int> {
    val chip = Regex("""\b(FilterChip|AssistChip|SuggestionChip|InputChip|ElevatedFilterChip|ElevatedAssistChip)\(""")
    val loopChip = Regex("""(for \(|forEach)[^\n]*\n?[^\n]*""" + chip.pattern)
    val out = ArrayList<Int>()
    for (m in Regex("""(?<![A-Za-z])Row\(""").findAll(src)) {
        var i = m.range.last + 1
        var d = 1
        while (d > 0 && i < src.length) { if (src[i] == '(') d++ else if (src[i] == ')') d--; i++ }
        while (i < src.length && (src[i] == ' ' || src[i] == '\t')) i++
        if (i >= src.length || src[i] != '{') continue
        var k = i + 1
        d = 1
        while (d > 0 && k < src.length) { if (src[k] == '{') d++ else if (src[k] == '}') d--; k++ }
        val body = src.substring(i, k)
        val n = chip.findAll(body).count()
        if (n >= 3 || (n >= 1 && loopChip.containsMatchIn(body))) out += src.substring(0, m.range.first).count { it == '\n' } + 1
    }
    return out
}
