package xyz.draumaz.tabletka.design

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

class LanguageResourcesTest {
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val argument = Regex("""%(\d+)\$(?:\.\d+)?([dsf])""")

    @Test fun bothLanguagesCoverAllLabelsAndFormatArguments() {
        val en = read("values", Locale.ENGLISH, setOf("one", "other"))
        val ru = read("values-ru", Locale.forLanguageTag("ru"), setOf("one", "few", "many", "other"))
        assertTrue("No app strings found", en.isNotEmpty())
        assertEquals("Each translatable resource needs an English and a Russian value", en.keys, ru.keys)
        en.forEach { (key, args) -> assertEquals(key, args, ru[key]) }
    }

    private fun read(folder: String, locale: Locale, forms: Set<String>): Map<String, Map<Int, String>> {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val resources = mutableMapOf<String, Map<Int, String>>()
        for (file in res.resolve(folder).listFiles().orEmpty().filter { it.extension == "xml" }) {
            val nodes = parser.parse(file).documentElement.childNodes
            for (i in 0 until nodes.length) {
                val entry = nodes.item(i) as? Element ?: continue
                if (entry.tagName !in setOf("string", "plurals") || entry.getAttribute("translatable") == "false") continue
                // Only these files are mirrored into values-en by the build.
                assertTrue(file.name, file.name.startsWith("strings"))
                val key = entry.tagName + "/" + entry.getAttribute("name")
                val texts = if (entry.tagName == "string") listOf(entry.textContent) else {
                    val items = entry.getElementsByTagName("item")
                    val variants = (0 until items.length).map { items.item(it) as Element }
                    assertEquals(key, forms, variants.map { it.getAttribute("quantity") }.toSet())
                    variants.map { it.textContent }
                }
                val signatures = texts.map { text ->
                    assertTrue(key, text.isNotBlank())
                    val args = argument.findAll(text).associate { it.groupValues[1].toInt() to it.groupValues[2] }
                    if (args.isNotEmpty()) {
                        val examples: List<Any> = (1..args.keys.max()).map {
                            when (args.getValue(it)) {
                                "d" -> 3
                                "f" -> 1.25
                                else -> "Example"
                            }
                        }
                        assertTrue(key, String.format(locale, text, *examples.toTypedArray()).isNotBlank())
                    }
                    args
                }
                assertEquals(key, 1, signatures.distinct().size)
                assertNull(key, resources.put(key, signatures.first()))
            }
        }
        return resources
    }
}
