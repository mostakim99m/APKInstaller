package com.apkinstaller.app

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogicTest {
    private fun choose(names: List<String>, abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
                       density: Int = 420, langs: List<String> = listOf("bn", "en")) =
        Splits.choose(names.map { Splits.part(it) }, abis, density, langs)

    @Test fun picksThePartsForThisPhone() {
        val c = choose(listOf("split_config.arm64_v8a.apk", "split_config.armeabi_v7a.apk", "split_config.x86_64.apk",
            "split_config.xhdpi.apk", "split_config.xxhdpi.apk", "split_config.xxxhdpi.apk",
            "split_config.bn.apk", "split_config.en.apk", "split_config.fr.apk"))
        assertEquals(setOf("split_config.arm64_v8a.apk", "split_config.xxhdpi.apk", "split_config.bn.apk", "split_config.en.apk"), c.files)
        assertFalse(c.missingAbi)
    }

    @Test fun xapkNamesAndFeatureModules() {
        val c = choose(listOf("config.armeabi_v7a.apk", "config.hdpi.apk", "maps.apk", "split_maps.config.arm64_v8a.apk",
            "split_maps.config.armeabi_v7a.apk"), density = 480)
        assertEquals(setOf("config.armeabi_v7a.apk", "config.hdpi.apk", "maps.apk", "split_maps.config.arm64_v8a.apk"), c.files)
    }

    @Test fun wrongProcessorAndLanguages() {
        assertTrue(choose(listOf("config.x86.apk")).missingAbi)
        assertEquals(setOf("config.en.apk"), choose(listOf("config.en.apk", "config.fr.apk"), langs = listOf("bn")).files)
        assertEquals(setOf("config.in.apk"), choose(listOf("config.in.apk", "config.en.apk"), langs = listOf("id")).files)
        assertEquals("Bangla", Splits.describe(Splits.part("config.bn.apk")))
    }

    @Test fun findsTheBase() {
        assertEquals("base.apk", Splits.base(listOf("split_config.en.apk" to 9L, "base.apk" to 5L), null, null))
        assertEquals("com.a.b.apk", Splits.base(listOf("config.en.apk" to 9L, "com.a.b.apk" to 5L), null, "com.a.b"))
        assertEquals("game.apk", Splits.base(listOf("config.x86.apk" to 99L, "game.apk" to 5L, "split_maps.apk" to 50L), null, null))
        assertNull(Splits.base(listOf("config.en.apk" to 9L), null, null))
    }

    private fun <T> zip(bytes: ByteArray, block: (Zip) -> T): T {
        val f = File.createTempFile("test", ".zip")
        try { f.writeBytes(bytes); return RandomAccessFile(f, "r").use { r -> block(Zip(r.channel)) } } finally { f.delete() }
    }

    private fun sample(note: String = ""): ByteArray {
        val o = ByteArrayOutputStream()
        ZipOutputStream(o).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write("{\"name\":\"বাংলা\"}".toByteArray()); z.closeEntry()
            val raw = ByteArray(300_000) { (it * 7).toByte() }
            z.putNextEntry(ZipEntry("base.apk").apply {
                method = ZipEntry.STORED; size = raw.size.toLong(); compressedSize = size; crc = CRC32().apply { update(raw) }.value
            })
            z.write(raw); z.closeEntry()
            z.putNextEntry(ZipEntry("empty")); z.closeEntry()
            if (note.isNotEmpty()) z.setComment(note)
        }
        return o.toByteArray()
    }

    @Test fun readsZips() = zip(sample("a note at the end")) { z ->
        assertEquals(listOf("manifest.json", "base.apk", "empty"), z.entries.map { it.name })
        assertEquals("{\"name\":\"বাংলা\"}", z.text(z["manifest.json"]!!))
        val o = ByteArrayOutputStream()
        var seen = 0L
        z.copy(z["base.apk"]!!, o) { seen += it }
        assertArrayEquals(ByteArray(300_000) { (it * 7).toByte() }, o.toByteArray())
        assertEquals(300_000L, seen)
        assertEquals("", z.text(z["empty"]!!))
    }

    @Test fun refusesDamagedFiles() {
        val good = sample()
        val bad = good.copyOf().also { it[good.size / 2] = (it[good.size / 2] + 1).toByte() }
        for (action in listOf<() -> Unit>(
            { zip(bad) { z -> z.copy(z["base.apk"]!!, ByteArrayOutputStream()) } },
            { zip(good.copyOf(good.size / 2)) { } },
            { zip(ByteArray(10)) { } })) {
            try { action(); fail("a damaged file was accepted") } catch (_: IOException) { }
        }
    }

    @Test fun explainsErrors() {
        assertEquals("Signature does not match", Problems.explain(5, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: x").title)
        assertEquals("A newer version is installed", Problems.explain(4, "INSTALL_FAILED_VERSION_DOWNGRADE").title)
        assertEquals("Not enough space", Problems.explain(6, null).title)
        assertEquals("Installation cancelled", Problems.explain(3, "INSTALL_FAILED_ABORTED: User rejected permissions").title)
        assertEquals("Not made for this processor", Problems.explain(7, "INSTALL_FAILED_NO_MATCHING_ABIS: res=-113").title)
        assertEquals("Could not install", Problems.explain(1, null).title)
        assertEquals("Signature does not match", Problems.explain(1, "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package]").title)
        assertEquals("A newer version is installed", Problems.explain(1, Problems.oldCode(-25)).title)
        assertEquals("com.other.app", Problems.explain(5, "INSTALL_FAILED_CONFLICTING_PROVIDER: Can't install because provider name " +
            "com.x.files (in package com.x) is already used by com.other.app").owner)
        assertEquals("org.z_1.app", Problems.explain(1, "INSTALL_FAILED_DUPLICATE_PERMISSION: Package com.x attempting to redeclare " +
            "permission com.x.P already owned by org.z_1.app").owner)
        assertNull(Problems.explain(1, "INSTALL_FAILED_CONFLICTING_PROVIDER").owner)
    }
}
