package com.example.xiaofucamera.core

import androidx.exifinterface.media.ExifInterface
import com.example.xiaofucamera.domain.location.FixSourcePolicy
import com.example.xiaofucamera.domain.model.PhotoMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 0.8.7 数据卫生 G3（R44）——EXIF 坐标来源/解龄注释（UserComment）与新鲜度策略单测。
 *
 * 钉住：只 GPS/GNSS 且解龄 ≤30s 才写坐标（带 provider+ageMs）；
 * 超龄/网络/超时拒写并写 `gnss=none;reason=...`；ASCII 前缀经标准 API 往返可读；
 * UserComment 纳入受控清单后与回抄清单零交集。
 */
class ExifLocationCommentTest {

    private fun jpegBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        writeSegment(out, 0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        val tiff = byteArrayOf(
            0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00,
            0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        writeSegment(out, 0xE1, "Exif\u0000\u0000".toByteArray() + tiff)
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02))
        out.write(byteArrayOf(0x12, 0x34, 0x56))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun writeSegment(out: ByteArrayOutputStream, marker: Int, payload: ByteArray) {
        out.write(0xFF)
        out.write(marker)
        val length = payload.size + 2
        out.write((length shr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write(payload)
    }

    private fun newJpegFile(): File =
        File.createTempFile("exif-location-", ".jpg").apply {
            deleteOnExit()
            writeBytes(jpegBytes())
        }

    @Test
    fun `接受GPS新解_载荷带provider与ageMs`() {
        val meta = PhotoMetadata(
            hasLocation = true,
            locationProvider = "gps",
            locationAgeMs = 1_234L
        )
        assertEquals("gnss=gps;ageMs=1234", ExifLocationComment.payload(meta))
    }

    @Test
    fun `拒写三种原因_none加reason`() {
        assertEquals(
            "gnss=none;reason=stale",
            ExifLocationComment.payload(
                PhotoMetadata(hasLocation = false, locationRejectReason = ExifLocationComment.REASON_STALE)
            )
        )
        assertEquals(
            "gnss=none;reason=network",
            ExifLocationComment.payload(
                PhotoMetadata(hasLocation = false, locationRejectReason = ExifLocationComment.REASON_NETWORK)
            )
        )
        assertEquals(
            "gnss=none;reason=timeout",
            ExifLocationComment.payload(
                PhotoMetadata(hasLocation = false, locationRejectReason = ExifLocationComment.REASON_TIMEOUT)
            )
        )
    }

    @Test
    fun `无权限未尝试不写注释`() {
        assertNull(ExifLocationComment.payload(PhotoMetadata()))
    }

    @Test
    fun `策略组合_EXIF只接受GPS主解且新鲜`() {
        // 网络解：非主解 → reason=network
        assertFalse(FixSourcePolicy.isPrimaryProvider("network"))
        // 解龄 63s（081 现场值）：超 30s → reason=stale
        val age63s = FixSourcePolicy.ageMillis(1_000L, 64_000L)
        assertTrue(age63s > FixSourcePolicy.MAX_FIX_AGE_MILLIS)
        assertFalse(FixSourcePolicy.isFreshForCoordinate(age63s))
        // 解龄未知 → 不新鲜（不静默写）
        assertFalse(FixSourcePolicy.isFreshForCoordinate(FixSourcePolicy.AGE_UNKNOWN))
        // GPS + 15s 内（080 现场值）→ 可写但 ageMs 如实落盘
        val age15s = FixSourcePolicy.ageMillis(49_000L, 64_000L)
        assertTrue(FixSourcePolicy.isFreshForCoordinate(age15s))
        val payload = ExifLocationComment.payload(
            PhotoMetadata(hasLocation = true, locationProvider = "gps", locationAgeMs = age15s)
        )
        assertEquals("gnss=gps;ageMs=15000", payload)
    }

    @Test
    fun `UserComment经标准API写入并带ASCII前缀_往返可读`() {
        val file = newJpegFile()
        val exif = ExifInterface(file.absolutePath)
        ExifLocationComment.write(
            exif,
            PhotoMetadata(hasLocation = true, locationProvider = "gps", locationAgeMs = 3_456L)
        )
        exif.saveAttributes()

        // ExifInterface 读回时会按规范剥掉 ASCII 前缀 → 标准 API 往返得纯载荷
        val reread = ExifInterface(file.absolutePath)
        assertEquals("gnss=gps;ageMs=3456", ExifLocationComment.read(reread))
        // 落盘字节里必须有完整 8 字节 ASCII 前缀（"ASCII" + 3 NUL）
        val needle = (ExifLocationComment.ASCII_PREFIX + "gnss=gps;ageMs=3456")
            .toByteArray(Charsets.US_ASCII)
        assertTrue("EXIF 字节应包含 ASCII 前缀 + 载荷", file.readBytes().containsSubArray(needle))
    }

    @Test
    fun `拒写注释同样往返可读`() {
        val file = newJpegFile()
        val exif = ExifInterface(file.absolutePath)
        ExifLocationComment.write(
            exif,
            PhotoMetadata(hasLocation = false, locationRejectReason = ExifLocationComment.REASON_STALE)
        )
        exif.saveAttributes()

        val reread = ExifInterface(file.absolutePath)
        assertEquals("gnss=none;reason=stale", ExifLocationComment.read(reread))
        assertNull("拒写时不得写经纬度", reread.getLatLong())
    }

    private fun ByteArray.containsSubArray(needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > size) return false
        outer@ for (i in 0..(size - needle.size)) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    @Test
    fun `UserComment受控清单与回抄清单零交集`() {
        assertTrue(ExifFieldCatalog.WRITTEN_TAGS.contains("UserComment"))
        assertFalse(ExifFieldCatalog.PRESERVED_TAGS.contains("UserComment"))
        val overlap = ExifFieldCatalog.PRESERVED_TAGS intersect ExifFieldCatalog.WRITTEN_TAGS.toSet()
        assertTrue("两份清单必须零交集，实际交集=$overlap", overlap.isEmpty())
    }
}
