package xyz.draumaz.tabletka.data

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CatalogAssetIntegrityTest {
    private fun assetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/assets from ${File(".").absolutePath}")
    }

    @Test fun catalogDatabaseIsValidSqliteAndWithinSizeBudget() {
        val db = File(assetsDir(), "tabletka_catalog.db")
        assertTrue("Missing ${db.absolutePath}", db.isFile)
        val sizeBytes = db.length()
        assertTrue("Catalog DB too small: $sizeBytes bytes", sizeBytes > 500_000L)
        assertTrue("Catalog DB exceeds 15 MB budget: $sizeBytes bytes", sizeBytes < 15_000_000L)

        val header = ByteArray(16)
        db.inputStream().use { input ->
            val read = input.read(header)
            assertEquals(16, read)
        }
        assertEquals("SQLite format 3\u0000", String(header, Charsets.US_ASCII))
    }

    @Test fun attributionNoticesArePackagedAndNonEmpty() {
        val dir = assetsDir()
        for (name in listOf("DATA-LICENSES.txt", "MIT-Kestrel.txt", "OFL-GoogleSans.txt")) {
            val file = File(dir, name)
            assertTrue("Missing attribution file $name", file.isFile)
            assertTrue("Empty attribution file $name", file.length() > 100L)
        }
    }
}
