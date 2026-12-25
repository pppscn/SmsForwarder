package cn.ppps.forwarder.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MmsNotificationTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    // M-Notification.ind, transaction ID "t", MMS 1.2
    private val header = bytes(0x8c, 0x82, 0x98, 0x74, 0, 0x8d, 0x92)

    @Test
    fun readsNotificationWithoutDownloadingContent() {
        val subject = "測試通知，請查收附件！"
        val text = subject.toByteArray()
        val data = header +
            bytes(0x89, 6, 0x80) + "#ABC".toByteArray() + bytes(0) +
            bytes(0x96, 31, text.size + 2, 0xea) + text + bytes(0) +
            bytes(0x8a, 0x80, 0x8e, 3, 1, 2, 3, 0x88, 3, 0x81, 1, 60) +
            bytes(0x83) + "https://example.invalid/mms".toByteArray() + bytes(0)
        assertEquals(MmsNotification("#ABC", subject, 66051L), MmsNotification.parse(data))
    }

    @Test
    fun readsPlainSubjectAndStripsAddressType() {
        val from = "+123/TYPE=PLMN".toByteArray()
        val data = header + bytes(0x89, from.size + 2, 0x80) + from + bytes(0, 0x96, 0x7f) +
            "测试".toByteArray() + bytes(0)
        assertEquals(MmsNotification("+123", "测试", null), MmsNotification.parse(data))
    }

    @Test
    fun supportsMultiByteLengthAndCharset() {
        val text = "测试".repeat(32)
        // Value-length 132, GB2312 (MIBenum 2025), 128 bytes of text and a terminator.
        val data = header + bytes(0x96, 31, 0x81, 4, 2, 7, 0xe9) +
            text.toByteArray(charset("GB2312")) + bytes(0)
        assertEquals(text, MmsNotification.parse(data)?.subject)
    }

    @Test
    fun skipsOpaqueFieldsAndHandlesMissingSenderAndSubject() {
        val data = header + bytes(0x89, 1, 0x81, 0x88, 3, 0x96, 0x89, 0x8e, 0x8e, 1, 42)
        assertEquals(MmsNotification("", "", 42L), MmsNotification.parse(data))
    }

    @Test
    fun retainsCompleteFieldsOnTruncatedOrOverflowingLength() {
        val prefix = header + bytes(0x8e, 1, 42, 0x96)
        for (tail in listOf(bytes(6, 0xea, 65), bytes(65), bytes(31, 0xff, 0xff, 0xff, 0xff, 127))) {
            assertEquals(MmsNotification("", "", 42L), MmsNotification.parse(prefix + tail))
        }
    }

    @Test
    fun keepsZeroBytesInsideUtf16Characters() {
        val data = header + bytes(0x96, 6, 2, 3, 0xe8, 0, 65, 0)
        assertEquals("A", MmsNotification.parse(data)?.subject)
    }

    @Test
    fun formatsNonEmptyMessageEvenWithoutSubject() {
        val empty = MmsNotification("", "", null)
        assertEquals("收到彩信", empty.message("收到彩信") { error("missing size") })
        val message = MmsNotification("", "Hello", 42L)
        assertEquals("MMS received Hello (42 B)", message.message("MMS received") { "$it B" })
    }

    @Test
    fun ignoresOtherPdusIncludingDeliveryReports() {
        assertNull(MmsNotification.parse(byteArrayOf()))
        assertNull(MmsNotification.parse(bytes(0x8c, 0x86, 0x96, 65, 0)))
    }
}
