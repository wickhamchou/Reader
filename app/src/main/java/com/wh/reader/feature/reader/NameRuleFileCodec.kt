package com.wh.reader.feature.reader

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.annotation.StringRes
import com.wh.reader.R
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule
import java.io.InputStream
import java.io.StringWriter

// Even escaping every character in 100 pairs of 128-character fields fits comfortably.
private const val MAX_BYTES = 256 * 1024
private const val SEPARATOR = "#->#"

internal class RuleFileProblem(@param:StringRes val messageId: Int) : IllegalArgumentException()

internal fun encodeRuleFile(rules: List<NameRule>): ByteArray {
    val text = StringWriter()
    JsonWriter(text).use { json ->
        json.setIndent("  ")
        json.beginArray()
        for (rule in rules) {
            json.beginObject()
            json.name("from").value(rule.from)
            json.name("to").value(rule.to)
            json.name("regex").value(rule.regex)
            json.name("enabled").value(rule.enabled)
            json.endObject()
        }
        json.endArray()
    }
    return text.toString().encodeToByteArray(throwOnInvalidSequence = true)
}

/** Merge into a copy so a conflict, invalid row or read failure leaves the entire draft intact. */
internal fun importRuleFile(input: InputStream, draft: List<NameRule>): List<NameRule> {
    val bytes = input.readNBytes(MAX_BYTES + 1)
    if (bytes.size > MAX_BYTES) throw RuleFileProblem(R.string.rule_file_too_large)
    val text = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    val merged = draft.associateByTo(linkedMapOf()) { it.from to it.regex }
    var read = 0
    fun add(rule: NameRule) {
        val existing = merged.putIfAbsent(rule.from to rule.regex, rule)
        if (existing != null && existing != rule) throw RuleFileProblem(R.string.rule_file_conflict)
        if (merged.size > MAX_NAME_RULES) throw RuleFileProblem(R.string.rule_file_limit)
        read++
    }

    // A literal .replacement name may also begin with a bracket, e.g. [旧]#->#新.
    val start = text.trimStart()
    if (start.startsWith('[') && start.drop(1).trimStart().startsWith('{')) {
        JsonReader(text.reader()).use { json ->
            json.beginArray()
            while (json.hasNext()) add(json.readRule())
            json.endArray()
            require(json.peek() == JsonToken.END_DOCUMENT)
        }
    } else {
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val split = line.indexOf(SEPARATOR)
            require(split > 0)
            add(NameRule(line.substring(0, split), line.substring(split + SEPARATOR.length), regex = false))
        }
    }
    require(read > 0)
    return merged.values.toList()
}

private fun JsonReader.readRule(): NameRule {
    var from: String? = null
    var to: String? = null
    var regex: Boolean? = null
    var enabled: Boolean? = null
    beginObject()
    while (hasNext()) {
        when (nextName()) {
            "from" -> {
                require(from == null && peek() == JsonToken.STRING)
                from = nextString()
            }
            "to" -> {
                require(to == null && peek() == JsonToken.STRING)
                to = nextString()
            }
            "regex" -> {
                require(regex == null)
                regex = nextBoolean()
            }
            "enabled" -> {
                require(enabled == null)
                enabled = nextBoolean()
            }
            else -> error("Unknown name rule field")
        }
    }
    endObject()
    return NameRule(requireNotNull(from), requireNotNull(to), regex ?: false, enabled ?: true)
}
