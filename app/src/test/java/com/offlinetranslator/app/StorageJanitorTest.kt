package com.offlinetranslator.app

import com.offlinetranslator.app.diag.StorageJanitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 12-22 用户问“用完会不会不停产生新文件占空间”：拍照留下的照片、已装上的更新包要能清掉 */
class StorageJanitorTest {
    private fun tmpDir(): File = Files.createTempDirectory("janitor").toFile()

    @Test fun photosOlderThanKeepAreDeleted() {
        val dir = tmpDir()
        val now = 10_000_000L
        val old = File(dir, "photo-1.jpg").apply { writeText("x"); setLastModified(now - StorageJanitor.PHOTO_KEEP_MS - 1000) }
        val fresh = File(dir, "photo-2.jpg").apply { writeText("x"); setLastModified(now - 1000) }
        assertEquals(1, StorageJanitor.cleanPhotos(dir, now, StorageJanitor.PHOTO_KEEP_MS))
        assertFalse(old.exists())
        assertTrue(fresh.exists())
        // 离开拍照页：全删
        assertEquals(1, StorageJanitor.cleanPhotos(dir, now, 0L))
        assertFalse(fresh.exists())
    }

    @Test fun missingDirIsFine() {
        assertEquals(0, StorageJanitor.cleanPhotos(File(tmpDir(), "nope"), 1L, 0L))
        assertEquals(0, StorageJanitor.cleanUpdates(File(tmpDir(), "nope"), 5L))
    }

    @Test fun installedUpdatesAreDeletedNewerKept() {
        val dir = tmpDir()
        val installed = File(dir, "offline-translator-100.apk").apply { writeText("x") }
        val older = File(dir, "offline-translator-90.apk.part").apply { writeText("x") }
        val junk = File(dir, "something.tmp").apply { writeText("x") }
        val newer = File(dir, "offline-translator-120.apk").apply { writeText("x") }
        val newerPart = File(dir, "offline-translator-130.apk.part").apply { writeText("x") }
        assertEquals(3, StorageJanitor.cleanUpdates(dir, 100L))
        assertFalse(installed.exists()); assertFalse(older.exists()); assertFalse(junk.exists())
        assertTrue(newer.exists()); assertTrue(newerPart.exists())
    }

    @Test fun updateCodeParse() {
        assertEquals(1037520L, StorageJanitor.updateCode("offline-translator-1037520.apk"))
        assertEquals(7L, StorageJanitor.updateCode("offline-translator-7.apk.part"))
        assertNull(StorageJanitor.updateCode("offline-translator.apk"))
    }

    /** 审查（R64）：下了一半的模型放久了要能自己清掉，装好的和刚下的不动 */
    @Test fun staleHalfDownloadsAreDeleted() {
        val root = tmpDir()
        val now = 100L * 24 * 60 * 60 * 1000
        val old = now - StorageJanitor.PART_KEEP_MS - 1000
        val pack = File(root, "mt-7b").apply { mkdirs() }
        val part = File(pack, "m.gguf.part").apply { writeText("x"); setLastModified(old) }
        val len = File(pack, "m.gguf.part.len").apply { writeText("9"); setLastModified(old) }
        val imp = File(pack, "m.gguf.import").apply { writeText("x"); setLastModified(old) }
        val model = File(pack, "m.gguf").apply { writeText("GGUF"); setLastModified(old) }
        val fresh = File(File(root, "asr").apply { mkdirs() }, "a.tar.bz2.part").apply { writeText("x"); setLastModified(now - 1000) }
        assertEquals(3, StorageJanitor.cleanStaleParts(root, now))
        assertFalse(part.exists()); assertFalse(len.exists()); assertFalse(imp.exists())
        assertTrue(model.exists()); assertTrue(fresh.exists())
        assertEquals(0, StorageJanitor.cleanStaleParts(File(root, "nope"), now))
    }
}
