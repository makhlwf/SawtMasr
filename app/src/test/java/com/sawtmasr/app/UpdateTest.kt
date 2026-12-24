package com.sawtmasr.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {

    private val manifest = """
        {
          "versionCode": 10100,
          "versionName": "1.1.0",
          "apkUrl": "https://github.com/makhlwf/SawtMasr/releases/download/v1.1.0/SawtMasr-1.1.0.apk",
          "sha256": "ABCDEF0123456789",
          "size": 3721456,
          "notes": "أول إصدار فيه تحديث تلقائي"
        }
    """.trimIndent()

    @Test fun parsesAReleaseManifest() {
        val info = Updater.parseManifest(manifest)!!
        assertEquals(10100, info.versionCode)
        assertEquals("1.1.0", info.versionName)
        assertTrue(info.apkUrl.endsWith("SawtMasr-1.1.0.apk"))
        assertEquals("abcdef0123456789", info.sha256)
        assertEquals(3721456L, info.sizeBytes)
    }

    @Test fun onlyANewerVersionCounts() {
        val info = Updater.parseManifest(manifest)!!
        assertTrue(Updater.isNewer(info, 3))
        assertFalse(Updater.isNewer(info, 10100))
        assertFalse(Updater.isNewer(info, 10200))
    }

    @Test fun rejectsUnusableManifests() {
        assertNull(Updater.parseManifest(""))
        assertNull(Updater.parseManifest("not json"))
        assertNull(Updater.parseManifest("""{"versionName":"1.1.0"}"""))
        assertNull(Updater.parseManifest("""{"versionCode":10100}"""))
        assertNull(Updater.parseManifest("""{"versionCode":0,"apkUrl":"https://x/y.apk"}"""))
    }

    @Test fun missingOptionalFieldsDoNotBreakTheCheck() {
        val info = Updater.parseManifest("""{"versionCode":10101,"apkUrl":"https://x/y.apk"}""")!!
        assertEquals("", info.sha256)
        assertEquals(0L, info.sizeBytes)
        assertTrue(Updater.isNewer(info, 10100))
    }
}
