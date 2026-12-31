package com.wh.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wh.reader.data.datasource.MAX_NAME_RULES
import com.wh.reader.data.datasource.NameRule
import com.wh.reader.feature.reader.RuleFileProblem
import com.wh.reader.feature.reader.encodeRuleFile
import com.wh.reader.feature.reader.importRuleFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NameRuleFileCodecTest {
    private val original = NameRule("阿明", "陈先生", regex = false)

    @Test fun jsonPreservesOrderFlagsEscapesAndHiddenNames() {
        val rules = listOf(
            original,
            NameRule("""第\d+章""", "", regex = true, enabled = false),
            NameRule("“甲”#->#乙", " \"丙\"\\渡口🚣 ", regex = false, enabled = false),
        )
        val bytes = encodeRuleFile(rules)
        assertEquals(rules, importRuleFile(bytes.inputStream(), emptyList()))
        assertEquals(rules, importRuleFile(bytes.inputStream(), rules))
    }

    @Test fun moonRowsAreLiteralAndMergeWithoutReplacingExistingRules() {
        val text = "\uFEFF[旧]#->#\r\n\r\n阿明#->#陈先生\r\n阿.#->#新#->#名\r\n[旧]#->#\r\n"
        val draft = listOf(original, NameRule("阿.", "匹配", regex = true))
        val expected = draft + listOf(NameRule("[旧]", "", false), NameRule("阿.", "新#->#名", false))
        assertEquals(expected, importRuleFile(text.byteInputStream(), draft))
    }

    @Test fun conflictsInTheDraftOrFileRejectTheEntireImport() {
        val draft = mutableListOf(original)
        val newRule = NameRule("小王", "老王", false)
        for (conflict in listOf(original.copy(to = "阿亮"), original.copy(enabled = false))) {
            val error = assertThrows(RuleFileProblem::class.java) {
                importRuleFile(encodeRuleFile(listOf(newRule, conflict)).inputStream(), draft)
            }
            assertEquals(R.string.rule_file_conflict, error.messageId)
            assertEquals(listOf(original), draft)
        }
        val error = assertThrows(RuleFileProblem::class.java) {
            importRuleFile("甲#->#乙\n甲#->#丙".byteInputStream(), emptyList())
        }
        assertEquals(R.string.rule_file_conflict, error.messageId)
    }

    @Test fun invalidRowsTrailingDataAndBrokenUtf8AreRejected() {
        val invalid = listOf(
            "甲#->#乙\n没有分隔符",
            """[{"from":"a*","to":"","regex":true}]""",
            """[{"from":"a","to":"x","enabled":"false"}]""",
            """[{"from":"a","to":"b"}] trailing""",
        )
        for (text in invalid) {
            assertThrows(Exception::class.java) { importRuleFile(text.byteInputStream(), emptyList()) }
        }
        val bytes = "旧#->#".encodeToByteArray() + 0xFF.toByte()
        assertThrows(Exception::class.java) { importRuleFile(bytes.inputStream(), emptyList()) }
    }

    @Test fun ruleLimitCountsOnlyNewRulesAndOversizedFilesFailBeforeParsing() {
        val draft = List(MAX_NAME_RULES) { NameRule("原名$it", "新名$it", false) }
        assertEquals(draft, importRuleFile("原名0#->#新名0".byteInputStream(), draft))
        val overflow = assertThrows(RuleFileProblem::class.java) {
            importRuleFile("甲#->#乙".byteInputStream(), draft)
        }
        assertEquals(R.string.rule_file_limit, overflow.messageId)
        val tooLarge = assertThrows(RuleFileProblem::class.java) {
            importRuleFile(ByteArray(256 * 1024 + 1).inputStream(), emptyList())
        }
        assertEquals(R.string.rule_file_too_large, tooLarge.messageId)
    }
}
