package com.wh.reader.data.datasource

import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val MAX_CHAPTERS = 10_000
private const val MAX_SOURCE_CHAPTERS = 100_000 // A fixed-layout book can have one entry per page.
private const val MAX_BOOK_TITLE = 256
private const val CONTENTS_FILE = "chapters.bin"
internal const val CHAPTER_RULE_FILE = "chapter-rule.bin"

/** Offsets refer to the normalized body, never to the rendered (possibly substituted) text. */
internal fun writeBookChapters(directory: File, chapters: List<Chapter>) {
    val entries = chapters.asSequence()
        .filter { it.position >= 0 && it.title.isNotBlank() }
        .distinctBy { it.position }
        .sortedBy { it.position }
        .take(MAX_SOURCE_CHAPTERS)
        .toList()
    if (entries.isEmpty()) return
    DataOutputStream(File(directory, CONTENTS_FILE).outputStream().buffered()).use { output ->
        output.writeInt(entries.size)
        for (entry in entries) {
            output.writeLong(entry.position)
            val title = entry.title.trim().take(MAX_BOOK_TITLE)
            output.writeUTF(if (title.last().isHighSurrogate()) title.dropLast(1) else title)
        }
    }
}

// Optional metadata: a damaged TOC must not prevent scanning or reading the original book.
internal fun readBookChapters(directory: File, charCount: Long): List<Chapter>? {
    val file = File(directory, CONTENTS_FILE)
    if (!file.isFile) return null
    return try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val count = input.readInt()
            if (count !in 1..MAX_SOURCE_CHAPTERS) return null
            var previous = -1L
            val entries = List(count) {
                val position = input.readLong()
                val title = input.readUTF()
                if (position <= previous || position >= charCount ||
                    title.isBlank() || title.length > MAX_BOOK_TITLE
                ) return null
                previous = position
                Chapter(title, position)
            }
            entries.takeIf { input.read() == -1 }
        }
    } catch (_: IOException) {
        null
    }
}

internal data class ChapterRule(
    val expression: String,
    val maxLength: Int = 80,
    val excludedEndings: String = DEFAULT_ENDINGS,
) {
    companion object {
        const val MAX_EXPRESSION = 256
        const val MAX_LENGTH = 256
        const val MAX_ENDINGS = 64
        const val DEFAULT_ENDINGS = "，。；：、,.;:"
    }

    init {
        require(expression.isNotBlank() && expression.length <= MAX_EXPRESSION)
        require(maxLength in 1..MAX_LENGTH && excludedEndings.length <= MAX_ENDINGS)
    }

    // Use a linear-time matcher for user-provided rules, and compile only once per scan.
    private val pattern = try {
        Pattern.compile(expression).also { require(it.programSize() <= 2_048) }
    } catch (e: PatternSyntaxException) {
        throw IllegalArgumentException(e)
    }

    fun accepts(title: CharSequence): Boolean {
        if (title.isEmpty() || title.length > maxLength || title.last() in excludedEndings) return false
        val match = pattern.matcher(title)
        return match.find() && match.end() > match.start()
    }
}

internal suspend fun IndexedText.chapterRule(): ChapterRule? = withContext(Dispatchers.IO) {
    val file = File(directory, CHAPTER_RULE_FILE)
    if (!file.isFile) return@withContext null
    try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            ChapterRule(input.readUTF(), input.readInt(), input.readUTF())
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal suspend fun IndexedText.saveChapterRule(rule: ChapterRule?) = withContext(Dispatchers.IO) {
    val file = File(directory, CHAPTER_RULE_FILE)
    if (rule == null) {
        Files.deleteIfExists(file.toPath())
    } else {
        val pending = File.createTempFile("rule-", ".tmp", directory)
        try {
            DataOutputStream(pending.outputStream().buffered()).use { output ->
                output.writeUTF(rule.expression)
                output.writeInt(rule.maxLength)
                output.writeUTF(rule.excludedEndings)
            }
            Files.move(
                pending.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            pending.delete()
        }
    }
    Unit
}
