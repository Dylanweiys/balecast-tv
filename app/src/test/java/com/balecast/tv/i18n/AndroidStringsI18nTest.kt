package com.balecast.tv.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AndroidStringsI18nTest {
    @Test
    fun localizedStringFilesHaveParityWithEnglishDefault() {
        val resRoot = resolveResRoot()
        val english = readKeys(File(resRoot, "values/strings.xml"))
        assertTrue(english.isNotEmpty())
        listOf("values-zh-rCN", "values-ja", "values-ko", "values-es").forEach { folder ->
            val keys = readKeys(File(resRoot, "$folder/strings.xml"))
            assertEquals("key mismatch in $folder", english, keys)
        }
    }

    private fun resolveResRoot(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res")
        )
        return candidates.first { it.isDirectory }
    }

    private fun readKeys(file: File): Set<String> {
        assertTrue("missing ${file.path}", file.isFile)
        val regex = Regex("""<string\s+name="([^"]+)"""")
        return regex.findAll(file.readText()).map { it.groupValues[1] }.toSortedSet()
    }
}
