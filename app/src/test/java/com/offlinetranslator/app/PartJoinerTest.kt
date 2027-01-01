package com.offlinetranslator.app

import com.offlinetranslator.app.model.PartJoiner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PartJoinerTest {
    @Test
    fun joinsPartsInOrderAndCleansUp() {
        val dir = Files.createTempDirectory("pj").toFile()
        val data = ByteArray(5000) { (it % 251).toByte() }
        // 故意乱序写入，拼的时候要按 part00、01、02
        listOf(2 to data.copyOfRange(4000, 5000), 0 to data.copyOfRange(0, 1500), 1 to data.copyOfRange(1500, 4000)).forEach { (i, b) ->
            java.io.File(dir, "encoder.int8.onnx.data.part0$i").writeBytes(b)
            java.io.File(dir, "encoder.int8.onnx.data.part0$i.got").writeText("1")
        }
        java.io.File(dir, "decoder.int8.onnx").writeBytes(byteArrayOf(1, 2, 3))
        PartJoiner.joinParts(dir)
        assertArrayEquals(data, java.io.File(dir, "encoder.int8.onnx.data").readBytes())
        assertEquals(setOf("encoder.int8.onnx.data", "decoder.int8.onnx"), dir.list()!!.toSet())
        dir.deleteRecursively()
    }

    @Test
    fun downloadTempIsNotAPart() {
        assertTrue(PartJoiner.isPart("encoder.int8.onnx.data.part00"))
        assertFalse(PartJoiner.isPart("encoder.int8.onnx.data.part00.part"))
        assertFalse(PartJoiner.isPart("tokens.txt.part"))
    }
}
