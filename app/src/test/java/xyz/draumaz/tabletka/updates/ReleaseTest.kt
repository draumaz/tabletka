package xyz.draumaz.tabletka.updates

import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest

class ReleaseTest {
    private val hash = "ab".repeat(32)
    private fun asset(
        name: String = "Tabletka-1.10.0-release.apk",
        url: String = "$RELEASES_PAGE/download/v1.10.0/$name",
        size: Long = 9876543,
        state: String = "uploaded",
        digest: String = "\"sha256:$hash\"",
    ) = """{"state":"$state","name":"$name","size":$size,"digest":$digest,"browser_download_url":"$url"}"""

    private fun available(vararg assets: String): Release {
        val json = """{"tag_name":"v1.10.0","body":"## Changes\n- **Faster** checks","assets":[${assets.joinToString()}]}"""
        return (parseRelease(json, "1.9.2") as ReleaseCheck.Available).release
    }

    @Test fun compareNumericPartsWithoutConfusingTenAndOneOrOfferingReinstalls() {
        assertTrue(compareVersions("v1.10", "1.9.8") > 0)
        assertTrue(compareVersions("1.10.0.3", "1.10.0.4") < 0)
        assertEquals(0, compareVersions("V1.0.0+build.42", "1"))
        for (tag in listOf("v1.0", "1.0.0", "v0.9.99")) {
            assertEquals(ReleaseCheck.Current, parseRelease("""{"tag_name":"$tag"}""", "1.0.0"))
        }
        for (tag in listOf("v1.2.0-rc.1", "stable", "1..2", "1.0/../2", "99999999999999.42")) {
            assertThrows(IllegalArgumentException::class.java) { compareVersions(tag, "1.0.0") }
        }
    }

    @Test fun draftsAndPrereleasesNeverTriggerOffers() {
        for (key in listOf("draft", "prerelease")) {
            assertEquals(ReleaseCheck.Unpublished, parseRelease("""{"tag_name":"v9.0","$key":true}""", "1.0"))
        }
    }

    @Test fun selectTheUploadedSignedUniversalCandidateAndReadPlainTextNotes() {
        val name = "Tabletka-universal-release.apk"
        val release = available(asset("app.apk"), asset(), asset(name), asset("Tabletka-debug.apk"))
        assertEquals("1.10.0", release.version)
        assertEquals("$RELEASES_PAGE/tag/v1.10.0", release.page)
        assertEquals("Changes\n• Faster checks", release.notes)
        assertEquals(ReleaseApk("$RELEASES_PAGE/download/v1.10.0/$name", 9876543, hash), release.apk)
        assertNull(available(asset(digest = "null")).apk!!.sha256)
    }

    @Test fun keepTheReleaseLinkWhenThereIsNoSafeOrCompatibleAsset() {
        assertNull(available().apk)
        for (name in listOf("release.aab", "app.apk.zip", "app-debug.apk", "Tabletka-release-unsigned.apk",
            "Tabletka-Wear.apk", "split-x86.apk", "Tabletka-arm64-v8a.apk", "app-androidTest.apk")) {
            assertNull(name, available(asset(name)).apk)
        }
        assertNull(available(asset(size = 0), asset(size = MAX_APK_BYTES + 1), asset(state = "new"),
            asset(digest = "\"sha256:wrong\"")).apk)
    }

    @Test fun assetMustBelongToThisRepositoryAndRelease() {
        for (url in listOf(
            "http://github.com/draumaz/tabletka/releases/download/v1.10.0/app.apk",
            "https://github.com.invalid/draumaz/tabletka/releases/download/v1.10.0/app.apk",
            "https://github.com/other/tabletka/releases/download/v1.10.0/app.apk",
            "$RELEASES_PAGE/download/v1.10.1/app.apk", "$RELEASES_PAGE/download/v1.10.0/other.apk",
            "$RELEASES_PAGE/download/v1.10.0/app.apk?redirect=x", "file:///system/app.apk",
        )) assertNull(url, available(asset(name = "app.apk", url = url)).apk)
    }

    @Test fun onlyHttpsRedirectsToReleaseStorageAreFollowed() {
        assertTrue(trustedRedirect(URI("https://release-assets.githubusercontent.com/path?token=example")))
        assertTrue(trustedRedirect(URI("https://objects.githubusercontent.com/asset")))
        for (url in listOf("http://release-assets.githubusercontent.com/asset", "https://example.com/file",
            "https://objects.githubusercontent.com@invalid.example/file", "https://objects.githubusercontent.com.example/file",
            "https://objects.githubusercontent.com:8443/file", "file:///local")) {
            assertFalse(url, trustedRedirect(URI(url)))
        }
    }

    @Test fun downloadsMatchSizeAndDigestAndReportProgress() = runBlocking {
        val input = ByteArray(160_000) { it.toByte() }
        val expected = MessageDigest.getInstance("SHA-256").digest(input).toHexString()
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Float>()
        checkApkBytes(input.inputStream(), ReleaseApk("", input.size.toLong(), expected), output) { progress.add(it) }
        assertArrayEquals(input, output.toByteArray())
        assertTrue(progress.size >= 2)
        assertTrue(progress.zipWithNext().all { (a, b) -> a < b })
        assertEquals(1f, progress.last())
    }

    @Test fun rejectTruncatedOversizedAndMismatchedDownloads() {
        for (apk in listOf(ReleaseApk("", 2, null), ReleaseApk("", 4, null), ReleaseApk("", 3, hash))) {
            assertThrows(InvalidUpdate::class.java) {
                runBlocking { checkApkBytes("apk".byteInputStream(), apk) }
            }
        }
    }

    @Test fun cancellationStopsTheTransferBeforeTheNextChunk() = runBlocking {
        val output = ByteArrayOutputStream()
        val download = launch {
            checkApkBytes(ByteArray(200_000).inputStream(), ReleaseApk("", 200_000L, null), output) { cancel() }
        }
        download.join()
        assertTrue(download.isCancelled)
        assertTrue(output.size() in 1..199_999)
    }

    @Test fun automaticChecksDefaultOnAndCanBeTurnedOff() {
        assertTrue(shouldCheck(DEFAULT_AUTOMATIC_CHECKS, 0, 5))
        assertFalse(shouldCheck(false, 0, CHECK_INTERVAL_MS * 2))
    }

    @Test fun automaticChecksAreThrottledEvenAfterFailure() {
        assertFalse(shouldCheck(true, 1, CHECK_INTERVAL_MS))
        assertTrue(shouldCheck(true, 1, CHECK_INTERVAL_MS + 1))
        assertTrue(shouldCheck(true, 101, 100))
    }
}
