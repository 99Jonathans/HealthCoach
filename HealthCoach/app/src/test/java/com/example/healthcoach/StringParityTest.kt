package com.example.healthcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** English and German string resources must define exactly the same keys in every file. */
class StringParityTest {
    private fun resDir(): File {
        val candidates = listOf(File("src/main/res"), File("app/src/main/res"), File("../app/src/main/res"))
        return candidates.firstOrNull { File(it, "values").isDirectory }
            ?: error("Could not find app/src/main/res from ${File(".").absolutePath}")
    }

    private fun keys(file: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.documentElement.childNodes
        val out = LinkedHashSet<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val tag = el.tagName
            if (tag == "string" || tag == "plurals" || tag == "string-array" || tag == "integer-array") {
                val name = el.getAttribute("name")
                if (name.isNotBlank()) out += name
            }
        }
        return out
    }

    @Test
    fun englishAndGermanStringFilesHaveIdenticalKeys() {
        val res = resDir()
        val enDir = File(res, "values")
        val deDir = File(res, "values-de")
        val deFiles = deDir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }?.sortedBy { it.name }.orEmpty()
        assertTrue("values-de must contain string files", deFiles.isNotEmpty())
        deFiles.forEach { de ->
            val en = File(enDir, de.name)
            assertTrue("English base file missing for ${de.name}", en.isFile)
            val enKeys = keys(en)
            val deKeys = keys(de)
            assertEquals("Keys only in English (${de.name}): ${enKeys - deKeys}", emptySet<String>(), enKeys - deKeys)
            assertEquals("Keys only in German (${de.name}): ${deKeys - enKeys}", emptySet<String>(), deKeys - enKeys)
        }
        // Every English string file must have a German counterpart too.
        enDir.listFiles { f -> f.isFile && f.name.startsWith("strings") && f.name.endsWith(".xml") }!!
            .forEach { en -> assertTrue("German file missing for ${en.name}", File(deDir, en.name).isFile) }
    }
}
