package com.dfdx047.dragonblast.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModStoreTest {
    private lateinit var root: File

    @Before fun setUp() {
        root = Files.createTempDirectory("modstore").toFile()
        ModStore.rootOverride = root
    }

    @After fun tearDown() {
        ModStore.rootOverride = null
        root.deleteRecursively()
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArrayInputStream {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, text) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray())
                z.closeEntry()
            }
        }
        return ByteArrayInputStream(out.toByteArray())
    }

    private fun failure(block: () -> Unit): ModException.Reason {
        try {
            block()
        } catch (e: ModException) {
            return e.reason
        }
        fail("expected a ModException")
        throw AssertionError()
    }

    @Test fun replacementModWithTopFolder() {
        val m = ModStore.importStream(zip("Cool Skin/data/X360/a.bin" to "A", "Cool Skin/data/X360/sub/b.bin" to "BB", "Cool Skin/readme.txt" to "x"), "Cool Skin.zip")
        assertEquals(ModKind.REPLACEMENT, m.kind)
        assertEquals("Cool Skin", m.name)
        assertTrue(m.enabled)
        assertEquals("a.bin", File(m.overlayRoot, "data/X360/a.bin").name)
        assertTrue(File(m.overlayRoot, "data/X360/sub/b.bin").isFile)
        // The overlay root is the folder that CONTAINS data/, so engine paths start at data/.
        assertEquals("Cool Skin", m.overlayRoot!!.name)
    }

    @Test fun afsEntryModIsAReplacementMod() {
        val m = ModStore.importStream(zip("My Skin/afs/st_pack_battle_character_pt_x360.afs/5118.bin" to "x", "My Skin/rb2mod.txt" to "y"), "My Skin.zip")
        assertEquals(ModKind.REPLACEMENT, m.kind)
        assertTrue(File(m.overlayRoot, "afs/st_pack_battle_character_pt_x360.afs/5118.bin").isFile)
        assertEquals("My Skin", m.overlayRoot!!.name)
    }

    @Test fun activeListFollowsSwitches() {
        val a = ModStore.importStream(zip("data/a.bin" to "1"), "A.zip")
        Thread.sleep(5)
        val b = ModStore.importStream(zip("data/b.bin" to "2"), "B.zip")
        ModStore.writeActive(true)
        val lines = ModStore.activeList.readLines()
        assertEquals(2, lines.size)
        assertEquals(b.overlayRoot!!.absolutePath, lines[0]) // newest first
        ModStore.setEnabled(b.id, false)
        ModStore.writeActive(true)
        assertEquals(listOf(a.overlayRoot!!.absolutePath), ModStore.activeList.readLines())
        ModStore.writeActive(false)
        assertFalse(ModStore.activeList.exists())
        ModStore.delete(a.id)
        assertEquals(1, ModStore.list().size)
    }

    @Test fun sameNameIsAnUpdateAndKeepsSwitch() {
        val first = ModStore.importStream(zip("data/a.bin" to "1"), "Skin.zip")
        ModStore.setEnabled(first.id, false)
        val second = ModStore.importStream(zip("data/a.bin" to "22"), "Skin.zip")
        assertEquals(1, ModStore.list().size)
        assertFalse(second.enabled)
        assertEquals("22", File(second.overlayRoot, "data/a.bin").readText())
    }

    @Test fun zipSlipIsRefused() {
        assertEquals(ModException.Reason.NOT_A_MOD, failure { ModStore.importStream(zip("../evil.txt" to "x", "data/a" to "y"), "x.zip") })
        assertEquals(ModException.Reason.NOT_A_MOD, failure { ModStore.importStream(zip("data/../../evil.txt" to "x"), "x.zip") })
        assertFalse(File(root.parentFile, "evil.txt").exists())
        assertTrue(ModStore.list().isEmpty())
        assertTrue(dir().none { it.name.startsWith(".partial") }) // nothing left behind
    }

    @Test fun notAModAndOtherFormats() {
        assertEquals(ModException.Reason.NOT_A_MOD, failure { ModStore.importStream(zip("readme.txt" to "hi"), "x.zip") })
        assertEquals(ModException.Reason.NOT_A_MOD, failure { ModStore.importStream(ByteArrayInputStream("hello world".toByteArray()), "x.zip") })
        assertEquals(ModException.Reason.UNSUPPORTED_FORMAT, failure { ModStore.importStream(ByteArrayInputStream("Rar!\u001a\u0007\u0001\u0000".toByteArray()), "x.rar") })
        assertEquals(ModException.Reason.UNSUPPORTED_FORMAT, failure { ModStore.importStream(ByteArrayInputStream(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)), "x.7z") })
        assertTrue(dir().none { it.name.startsWith(".partial") })
    }

    private fun dir() = ModStore.dir.listFiles()?.toList() ?: emptyList()

    /** The real Vegeta Daima package, when its path is given (RB2MOD_SAMPLE). */
    @Test fun realCharacterPackage() {
        val path = System.getenv("RB2MOD_SAMPLE")
        assumeTrue(path != null && File(path).isFile)
        val m = File(path!!).inputStream().use { ModStore.importStream(it, "Vegeta Daima SSJ3.rb2mod") }
        assertEquals(ModKind.CHARACTER, m.kind)
        assertEquals("Vegeta Daima", m.name)
        assertEquals("KeepTryin", m.author)
        assertEquals("1.1", m.version)
        assertEquals(listOf(113), m.characterIds)
        assertFalse(m.enabled)
        assertNotNull(m.preview)
        assertEquals(null, m.overlayRoot)
        ModStore.writeActive(true)
        assertFalse(ModStore.activeList.exists()) // a character mod never reaches the engine
        println("files=${m.fileCount} size=${m.sizeBytes}")
    }
}
