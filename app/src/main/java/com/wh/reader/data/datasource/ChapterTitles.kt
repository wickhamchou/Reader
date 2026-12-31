package com.wh.reader.data.datasource

internal const val MAX_TITLE = 100

private const val NUMERALS = "0-9０-９零〇一二三四五六七八九十百千万萬两兩壹贰貳叁參肆伍陆陸柒捌玖拾佰仟"
private const val SPACE = """[\s　]"""
private const val LABEL_END = """(?=$|[\s　：:·—（(【\[】\]）)一二三四五六七八九十0-9０-９])"""
private const val ENGLISH_NUMBER =
    "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|" +
        "sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety"

private val heading = Regex(
    """^(?:正文$SPACE*[:：]?$SPACE*)?[【\[（(]?$SPACE*(?:""" +
        """第$SPACE*[$NUMERALS]+$SPACE*(?:[章卷部篇幕话話折]|回(?!合)|[节節](?![课課])|集(?![合和]))""" +
        """|卷$SPACE*[$NUMERALS]+$LABEL_END""" +
        """|(?:序章|序言|序幕|序|前言|楔子|引子|番外篇?|尾声|尾聲|后记|後記|终章|終章|终幕|終幕)$LABEL_END""" +
        """|(?:chapter|part|volume|book|section|episode|глава)$SPACE+(?:[0-9０-９]+|[ivxlcdm]+|$ENGLISH_NUMBER)\b""" +
        """|(?:prologue|epilogue|preface)\b|#{1,6}$SPACE+\S|##.+##$)""",
    RegexOption.IGNORE_CASE,
)

// Keep the fast path for ordinary lines: no substring or matcher for unrelated initials.
private fun isHeading(line: CharSequence, first: Int): Boolean {
    if (line[first] !in "第正卷序前楔引番尾后後终終CcPpVvBbEeSsГг【[（(#") return false
    val title = line.subSequence(first, line.length).trimEnd()
    // Keep a stand-alone label such as “第一章：” and a separately delimited subtitle.
    if (title.last() !in "，。；、,;") return heading.containsMatchIn(title)
    val match = heading.find(title) ?: return false
    val separator = title.getOrNull(match.range.last + 1) ?: return true
    return separator.isWhitespace() || separator in "：:"
}

internal fun isChapterTitle(text: String): Boolean {
    if (text.length > MAX_TITLE) return false
    val first = text.indexOfFirst { !it.isWhitespace() }
    return first >= 0 && isHeading(text, first)
}

private val numbered = Regex(
    """^(?:[（(【\[][$NUMERALS]{1,6}[）)】\]]|[$NUMERALS]{1,6}(?:$|$SPACE|[、：:.．](?![0-9０-９])))""",
)

/** A group of adjacent numbers is probably a list. Require body text between inferred headings. */
private class Candidates {
    val titles = mutableListOf<Chapter>()
    private var lastBody = -1L
    private var inList = false

    fun add(title: CharSequence, position: Long, body: Long) {
        if (body == lastBody) {
            if (!inList && titles.isNotEmpty()) titles.removeAt(titles.lastIndex)
            inList = true
            return
        }
        if (titles.size < MAX_CHAPTERS) titles += Chapter(title.toString(), position)
        lastBody = body
        inList = false
    }
}

/** One bounded scan collects explicit headings and, only when needed, weaker alternatives. */
internal class ChapterTitles(rule: ChapterRule?) {
    val chapters = mutableListOf<Chapter>()
    private val rule = rule
    private val numbers = Candidates()
    private val brackets = Candidates()
    private var bodyLines = 0L
    private var lastHeading = -1L

    fun accept(line: CharSequence, start: Long, tooLong: Boolean) {
        if (tooLong) {
            bodyLines++
            return
        }
        val first = line.indexOfFirst { !it.isWhitespace() }
        if (first < 0) return
        val matched = if (rule != null) {
            rule.accepts(line.subSequence(first, line.length).trimEnd())
        } else {
            isHeading(line, first)
        }
        if (matched) {
            val title = line.substring(first).trimEnd()
            if (lastHeading != bodyLines || chapters.lastOrNull()?.title != title) {
                chapters += Chapter(title, start + first)
                lastHeading = bodyLines
            }
        } else if (rule != null || chapters.size >= 3 || !infer(line, first, start + first)) {
            bodyLines++
        }
    }

    private fun infer(line: CharSequence, first: Int, position: Long): Boolean {
        val initial = line[first]
        if (line.length > 40 || initial !in "（(【[0123456789０１２３４５６７８９零〇一二三四五六七八九十百千两兩") {
            return false
        }
        val title = line.subSequence(first, line.length).trimEnd()
        if (title.last() in ChapterRule.DEFAULT_ENDINGS) return false
        val group = when {
            numbered.containsMatchIn(title) -> numbers
            title.length > 2 && ((initial == '【' && title.last() == '】') ||
                (initial == '[' && title.last() == ']')) -> brackets
            else -> return false
        }
        group.add(title, position, bodyLines)
        return true
    }

    fun result(): List<Chapter> {
        if (rule != null || chapters.size >= 3) return chapters
        val fallback = if (numbers.titles.size >= brackets.titles.size) numbers.titles else brackets.titles
        if (fallback.size < 3) return chapters
        return (chapters + fallback).sortedBy { it.position }.take(MAX_CHAPTERS)
    }
}
