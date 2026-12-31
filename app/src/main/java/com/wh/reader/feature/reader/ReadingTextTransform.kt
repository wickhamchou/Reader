package com.wh.reader.feature.reader

import android.icu.text.Transliterator
import com.wh.reader.core.designsystem.HanScript
import com.wh.reader.data.datasource.NameRule

/** Search positions and bookmarks are always UTF-16 offsets in the original document. */
internal class DisplayText(
    val text: String,
    private val changes: List<Change> = emptyList(),
    private val input: DisplayText? = null,
) {
    internal data class Change(val from: Int, val until: Int, val start: Int, val end: Int)

    // Keep a second offset map only when script conversion changed UTF-16 widths.
    fun withReplacements(result: String, replacements: List<Change>) =
        DisplayText(result, replacements, takeIf { changes.isNotEmpty() })

    fun displayOffset(offset: Int, end: Boolean = false): Int {
        if (changes.isEmpty()) return offset.coerceIn(0, text.length)
        val position = input?.displayOffset(offset, end) ?: offset
        var delta = 0
        for (change in changes) {
            if (position <= change.from) break
            // A match inside a replaced name highlights the entire new name.
            if (position < change.until) return if (end) change.end else change.start
            delta = change.end - change.until
        }
        return (position + delta).coerceIn(0, text.length)
    }

    fun sourceOffset(offset: Int): Int {
        if (changes.isEmpty()) return offset
        val position = inputOffset(offset)
        return input?.sourceOffset(position) ?: position
    }

    private fun inputOffset(offset: Int): Int {
        var delta = 0
        for (change in changes) {
            if (offset < change.start) break
            if (offset < change.end) return change.from
            delta = change.until - change.end
        }
        return offset + delta
    }
}

/** Match original text and its displayed script, never the output of another rule. */
internal class ReadingTextTransform(
    script: HanScript,
    replacements: List<Pair<String, String>> = emptyList(),
    expressions: List<NameRule> = emptyList(),
) {
    private val converter = when (script) {
        HanScript.Original -> null
        HanScript.Simplified -> toSimplified
        HanScript.Traditional -> toTraditional
    }
    private val rules = replacements.filter { it.first.isNotEmpty() && it.first != it.second }
        .sortedByDescending { it.first.length }
        .map { (from, to) -> from to convert(to) }
        .groupBy { it.first.first() }
    private val patterns = expressions.mapNotNull { rule -> rule.pattern?.let { it to convert(rule.to) } }

    private fun convert(text: String): String = converter?.transliterate(text) ?: text

    private fun literalAt(text: String, index: Int) =
        rules[text[index]]?.firstOrNull { text.startsWith(it.first, index) }

    private fun regexMatches(text: String): Map<Int, Pair<Int, String>> {
        if (patterns.isEmpty()) return emptyMap()
        val matches = mutableMapOf<Int, Pair<Int, String>>()
        for ((pattern, replacement) in patterns) {
            val matcher = pattern.matcher(text)
            while (matcher.find()) {
                val length = matcher.end() - matcher.start()
                if (length > (matches[matcher.start()]?.first ?: 0)) {
                    matches[matcher.start()] = length to replacement
                }
            }
        }
        return matches
    }

    fun apply(text: String): DisplayText {
        val display = convertPassage(text)
        val matches = regexMatches(text)
        if (rules.isEmpty() && matches.isEmpty()) return display
        val matchDisplay = rules.isNotEmpty() && display.text != text
        val output = StringBuilder(display.text.length)
        val changes = mutableListOf<DisplayText.Change>()
        var copied = 0
        var i = 0
        while (i < text.length) {
            val exact = literalAt(text, i)
            var length = exact?.first?.length ?: 0
            var replacement = exact?.second
            val regex = matches[i]
            if (regex != null && regex.first > length) {
                length = regex.first
                replacement = regex.second
            }
            val start = display.displayOffset(i)
            if (matchDisplay && start < display.text.length) {
                val shown = literalAt(display.text, start)
                if (shown != null) {
                    // Compare original spans, giving an equal-length original match priority.
                    val span = display.sourceOffset(start + shown.first.length) - i
                    if (span > length) {
                        length = span
                        replacement = shown.second
                    }
                }
            }
            if (replacement == null) {
                i += Character.charCount(text.codePointAt(i))
                continue
            }
            i += length
            val until = display.displayOffset(i, end = true)
            output.append(display.text, copied, start)
            val before = output.length
            output.append(replacement)
            changes.add(DisplayText.Change(start, until, before, output.length))
            copied = until
        }
        if (changes.isEmpty()) return display
        output.append(display.text, copied, display.text.length)
        return display.withReplacements(output.toString(), changes)
    }

    private fun convertPassage(text: String): DisplayText {
        if (converter == null) return DisplayText(text)
        val converted = convert(text)
        if (converted.length == text.length) return DisplayText(converted)
        // Supplementary ideographs may change UTF-16 width while keeping one code point.
        val changes = mutableListOf<DisplayText.Change>()
        if (text.codePointCount(0, text.length) == converted.codePointCount(0, converted.length)) {
            var source = 0
            var target = 0
            while (source < text.length) {
                val before = Character.charCount(text.codePointAt(source))
                val after = Character.charCount(converted.codePointAt(target))
                if (before != after) changes.add(DisplayText.Change(source, source + before, target, target + after))
                source += before
                target += after
            }
            return DisplayText(converted, changes)
        }
        // If the code point count also changed, localize the differing span by bisection.
        val output = StringBuilder(converted.length)
        fun append(from: Int, until: Int, part: String) {
            if (part.length == until - from) {
                output.append(part)
                return
            }
            if (from + Character.charCount(text.codePointAt(from)) == until) {
                changes.add(DisplayText.Change(from, until, output.length, output.length + part.length))
                output.append(part)
                return
            }
            var mid = (from + until) / 2
            if (text[mid].isLowSurrogate() && text[mid - 1].isHighSurrogate()) mid++
            append(from, mid, convert(text.substring(from, mid)))
            append(mid, until, convert(text.substring(mid, until)))
        }
        append(0, text.length, converted)
        return DisplayText(output.toString(), changes)
    }

    private companion object {
        val toSimplified by lazy { Transliterator.getInstance("Hant-Hans") }
        val toTraditional by lazy { Transliterator.getInstance("Hans-Hant") }
    }
}
