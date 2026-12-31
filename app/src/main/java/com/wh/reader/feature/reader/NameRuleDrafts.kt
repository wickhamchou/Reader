package com.wh.reader.feature.reader

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import com.wh.reader.R
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule

internal data class NameDraft(
    val id: Int,
    val from: String = "",
    val to: String = "",
    val regex: Boolean = false,
    val enabled: Boolean = true,
    val prefilled: Boolean = false,
) {
    val empty get() = from.isEmpty() && to.isEmpty()
    val rule = if (empty) null else runCatching { NameRule(from, to, regex, enabled) }.getOrNull()
    val error get() = when {
        empty || rule != null -> null
        from.isBlank() -> R.string.name_rule_missing
        from.length > 128 || to.length > 128 -> R.string.name_rule_length
        regex -> R.string.name_rule_invalid
        else -> R.string.name_rule_unchanged
    }
}

/** One independent, cancelable edit session per scope. IDs keep focus on the same row after removal. */
internal class NameRuleDrafts private constructor(initial: List<NameDraft>) {
    val rows = mutableStateListOf<NameDraft>().apply { addAll(initial) }
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0) + 1
    val errors by derivedStateOf {
        val seen = mutableSetOf<Pair<String, Boolean>>()
        buildMap {
            for (row in rows) {
                val error = row.error
                if (error != null) put(row.id, error)
                else if (!row.empty && !seen.add(row.from to row.regex)) put(row.id, R.string.name_rule_duplicate)
            }
        }
    }
    val overLimit by derivedStateOf { rows.count { !it.empty } > MAX_NAME_RULES }
    val rules by derivedStateOf { if (errors.isEmpty() && !overLimit) rows.mapNotNull { it.rule } else null }

    fun addBlank(): Int {
        val blank = rows.indexOfFirst { it.empty }
        if (blank >= 0) return blank
        rows.add(NameDraft(nextId++))
        return rows.lastIndex
    }

    fun remove(row: NameDraft) {
        rows.remove(row)
        if (rows.isEmpty()) addBlank()
    }

    private fun prefill(name: String): Int {
        val existing = rows.indexOfFirst { !it.regex && it.from == name }
        if (existing >= 0) return existing
        val index = addBlank()
        rows[index] = NameDraft(rows[index].id, from = name, prefilled = true)
        return index
    }

    // The initial selection follows a scope change until the reader edits it.
    // Leaving it behind with an empty target would silently hide the name in this book.
    fun transferSelectionTo(target: NameRuleDrafts): Int {
        val selected = rows.firstOrNull { it.prefilled } ?: return 0
        remove(selected)
        return target.prefill(selected.from)
    }

    fun replaceAll(rules: List<NameRule>) {
        rows.clear()
        for (rule in rules) rows.add(NameDraft(nextId++, rule.from, rule.to, rule.regex, rule.enabled))
        if (rows.isEmpty()) addBlank()
    }

    companion object {
        fun create(rules: List<NameRule>, selected: String? = null) =
            NameRuleDrafts(emptyList()).apply {
                replaceAll(rules)
                if (selected != null) prefill(selected)
            }

        val Saver = listSaver<NameRuleDrafts, Any>(
            save = { drafts -> drafts.rows.flatMap { listOf(it.id, it.from, it.to, it.regex, it.enabled, it.prefilled) } },
            restore = { values ->
                NameRuleDrafts(values.chunked(6).map {
                    NameDraft(it[0] as Int, it[1] as String, it[2] as String, it[3] as Boolean, it[4] as Boolean, it[5] as Boolean)
                })
            },
        )
    }
}
