package com.wh.reader.data.datasource

import com.google.re2j.Pattern
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class NameRule(val from: String, val to: String, val regex: Boolean, val enabled: Boolean = true) {
    init {
        require(from.isNotBlank() && from.length <= 128 && to.length <= 128 && (regex || from != to))
    }

    val pattern = if (regex) Pattern.compile(from).also {
        require(it.programSize() <= 1024 && !it.matcher("").find())
    } else null
}

internal const val MAX_NAME_RULES = 100
internal const val NAME_RULE_FILE = "names.bin"

internal suspend fun IndexedText.loadNames() = directory.loadNameRules()

internal suspend fun IndexedText.saveNames(rules: List<NameRule>) = directory.saveNameRules(rules)

internal suspend fun File.loadNameRules(): List<NameRule> = withContext(Dispatchers.IO) {
    val file = File(this@loadNameRules, NAME_RULE_FILE)
    if (!file.exists()) return@withContext emptyList()
    try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val count = input.readInt()
            require(count in 0..MAX_NAME_RULES)
            List(count) { NameRule(input.readUTF(), input.readUTF(), input.readBoolean(), input.readBoolean()) }
        }
    } catch (_: IOException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    } catch (_: com.google.re2j.PatternSyntaxException) {
        emptyList()
    }
}

internal suspend fun File.saveNameRules(rules: List<NameRule>) = withContext(Dispatchers.IO) {
    require(rules.size <= MAX_NAME_RULES)
    val target = File(this@saveNameRules, NAME_RULE_FILE)
    if (rules.isEmpty()) {
        Files.deleteIfExists(target.toPath())
        return@withContext
    }
    val pending = File.createTempFile("names-", ".tmp", this@saveNameRules)
    try {
        DataOutputStream(pending.outputStream().buffered()).use { output ->
            output.writeInt(rules.size)
            for (rule in rules) {
                output.writeUTF(rule.from)
                output.writeUTF(rule.to)
                output.writeBoolean(rule.regex)
                output.writeBoolean(rule.enabled)
            }
        }
        Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        pending.delete()
    }
    Unit
}
