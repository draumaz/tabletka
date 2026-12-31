package xyz.draumaz.tabletka.data

import org.junit.Assert.*
import org.junit.Test
import xyz.draumaz.tabletka.data.backup.BackupCrypto
import xyz.draumaz.tabletka.data.deeplink.DeepLinkCodec
import xyz.draumaz.tabletka.data.deeplink.DeepLinkTarget
import xyz.draumaz.tabletka.data.io.ImportExportEngine
import xyz.draumaz.tabletka.data.io.ImportFormat
import xyz.draumaz.tabletka.data.json.JsonCodec
import xyz.draumaz.tabletka.data.json.JsonValue
import xyz.draumaz.tabletka.domain.DoseEntry
import xyz.draumaz.tabletka.domain.MealState
import xyz.draumaz.tabletka.domain.RouteOfAdministration
import xyz.draumaz.tabletka.domain.Session
import xyz.draumaz.tabletka.domain.UserProfile

class JsonImportExportCryptoTest {
    @Test fun jsonCodecRoundTripAndSortedKeys() {
        val obj = JsonCodec.objOf("z" to JsonCodec.num(1), "a" to JsonCodec.str("hello\nworld"))
        val txt = JsonCodec.stringify(obj, pretty = false, sortKeys = true)
        assertEquals("{\"a\":\"hello\\nworld\",\"z\":1}", txt)
        val parsed = JsonCodec.parse(txt) as JsonValue.Obj
        assertEquals("hello\nworld", parsed.str("a"))
        assertEquals(1, parsed.int("z"))
    }

    @Test fun backupCryptoSealOpenAndTamperRejection() {
        val payload = "{\"secret\":\"tabletka\"}".toByteArray(Charsets.UTF_8)
        // Use valid minimum rounds (100,000) for fast unit test
        val sealed = BackupCrypto.sealWithPassphrase(payload, "correct-horse-battery", "1.0.0", rounds = 100_000)
        assertEquals(ImportFormat.ENCRYPTED_BACKUP, ImportExportEngine.detectFormat(sealed))
        val opened = BackupCrypto.openWithPassphrase(sealed, "correct-horse-battery")
        assertArrayEquals(payload, opened)

        // Wrong passphrase must fail
        assertThrows(Exception::class.java) {
            BackupCrypto.openWithPassphrase(sealed, "wrong-passphrase")
        }
        // Manual 64-hex key formatting round-trip
        val key = BackupCrypto.randomBytes(32)
        val formatted = BackupCrypto.formatManualKey(key)
        assertArrayEquals(key, BackupCrypto.parseManualKey(formatted))
    }

    @Test fun importExportDetectsAndRoundTripsAllFormats() {
        val d = DoseEntry(substance = "Caffeine", amount = 100.0, unit = "mg", route = RouteOfAdministration.ORAL, timestampMs = 1_700_000_000_000L, notes = "=SUM(A1)")
        val s = Session(id = "s1", startDateMs = d.timestampMs, lastDoseDateMs = d.timestampMs, title = "Morning", doses = listOf(d))

        val v2 = ImportExportEngine.exportTabletkaV2("1.0", listOf(s), listOf(d), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), listOf("Caffeine"), UserProfile())
        assertEquals(ImportFormat.TABLETKA_V2, ImportExportEngine.detectFormat(v2))
        val parsedV2 = ImportExportEngine.parseImport(v2)
        assertEquals(1, parsedV2.doses.size)
        assertEquals("Caffeine", parsedV2.doses.first().substance)

        val pw = ImportExportEngine.exportPsychonautWikiJson(listOf(s), emptyList())
        assertEquals(ImportFormat.PSYCHONAUT_WIKI, ImportExportEngine.detectFormat(pw))
        assertEquals(1, ImportExportEngine.parseImport(pw).doses.size)

        val csv = ImportExportEngine.exportCsv(listOf(d))
        assertTrue(csv.contains("'=SUM(A1)")) // formula injection neutralized
        assertEquals(ImportFormat.DELIMITED_TABLE, ImportExportEngine.detectFormat(csv))
        assertEquals(1, ImportExportEngine.parseImport(csv).doses.size)

        val drugsPro = """{"v":1,"e":[],"u":[{"dateISO":"2026-12-01T09:00:00Z","name":"Ibuprofen","dose":"400 mg","roa":"oral"}]}"""
        assertEquals(ImportFormat.DRUGS_PRO, ImportExportEngine.detectFormat(drugsPro))
        assertEquals(400.0, ImportExportEngine.parseImport(drugsPro).doses.first().amount, 1e-6)

        val psylogs = """{"doses":[{"substance":"Melatonin","amount":1,"unit":"mg","route":"oral","timestamp":"2026-12-01T23:00:00Z"}]}"""
        assertEquals(ImportFormat.PSYLOGS_WEB, ImportExportEngine.detectFormat(psylogs))
        assertEquals("Melatonin", ImportExportEngine.parseImport(psylogs).doses.first().substance)
    }

    @Test fun deepLinkCodecParsesBothSchemes() {
        val ql = DeepLinkCodec.parse("piru://quicklog?substance=Concerta&amount=27&unit=mg&route=oral&meal=empty&tags=work,am") as DeepLinkTarget.QuickLog
        assertEquals("Concerta", ql.substance)
        assertEquals(27.0, ql.amount!!, 1e-6)
        assertEquals(MealState.EMPTY, ql.meal)
        assertEquals(listOf("work", "am"), ql.tags)

        val sub = DeepLinkCodec.parse("tabletka://substance/Caffeine") as DeepLinkTarget.Substance
        assertEquals("Caffeine", sub.name)
    }
}
