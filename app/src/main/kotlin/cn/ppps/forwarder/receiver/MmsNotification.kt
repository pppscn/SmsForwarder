package cn.ppps.forwarder.receiver

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** 只读 M-Notification.ind 通知头，不下载彩信。 */
internal data class MmsNotification(val from: String, val subject: String, val size: Long?) {
    fun message(label: String, formatSize: (Long) -> String) = buildString {
        append(label)
        if (subject.isNotBlank()) append(" ").append(subject)
        size?.let { append(" (").append(formatSize(it)).append(")") }
    }

    companion object {
        fun parse(data: ByteArray): MmsNotification? {
            val input = ByteArrayInputStream(data)
            // X-Mms-Message-Type 必须是首个字段，忽略状态报告等其他 PDU。
            if (input.read() != 0x8c || input.read() != 0x82) return null

            var from = ""
            var subject = ""
            var size: Long? = null
            try {
                while (input.available() > 0) {
                    when (val header = input.octet()) {
                        0x89 -> { // From: Address-present-token / Insert-address-token
                            val value = input.value()
                            if (value.octet() == 0x80) {
                                from = value.encodedString().substringBefore("/TYPE=")
                            }
                        }
                        0x96 -> subject = input.encodedString()
                        0x8e -> size = input.longInteger()
                        0x84 -> break // Content-Type 后面可能是正文
                        else -> {
                            if (header < 0x80) input.text() // 扩展字段名
                            input.skipValue()
                        }
                    }
                }
            } catch (_: IllegalArgumentException) {
                // 字段截断或长度非法时保留已读信息，至少能提示收到彩信。
            }
            return MmsNotification(from, subject, size)
        }

        private fun ByteArrayInputStream.octet() = read().also { require(it >= 0) }

        private fun ByteArrayInputStream.peek(): Int {
            mark(1)
            return octet().also { reset() }
        }

        // WSP Value-length: Short-length 或 Length-quote + Uintvar-integer。
        private fun ByteArrayInputStream.value(): ByteArrayInputStream {
            var length = octet()
            require(length <= 31)
            if (length == 31) {
                length = 0
                var count = 0
                do {
                    val b = octet()
                    require(++count <= 5 && length <= (Int.MAX_VALUE ushr 7))
                    length = (length shl 7) or (b and 0x7f)
                } while (b >= 0x80)
            }
            require(length <= available())
            return ByteArrayInputStream(ByteArray(length).also { read(it) })
        }

        private fun ByteArrayInputStream.skipValue() {
            when (peek()) {
                in 0..31 -> value()
                in 32..127 -> text()
                else -> read()
            }
        }

        private fun ByteArrayInputStream.longInteger(): Long {
            val length = octet()
            require(length in 1..8)
            var result = 0L
            repeat(length) { result = (result shl 8) or octet().toLong() }
            require(result >= 0)
            return result
        }

        private fun ByteArrayInputStream.encodedString(): String {
            if (peek() !in 1..31) return text()
            val value = value()
            val mib = if (value.peek() >= 0x80) (value.octet() and 0x7f).toLong() else value.longInteger()
            val charset = when (mib) {
                4L -> Charsets.ISO_8859_1
                113L, 2025L -> charset("GBK")
                2026L -> charset("Big5")
                1000L -> Charsets.UTF_16BE
                1015L -> Charsets.UTF_16
                else -> Charsets.UTF_8
            }
            // 使用字段长度读取，避免将 UTF-16 字符中的零字节误作结束符。
            if (value.peek() == 0x7f) value.read()
            val bytes = value.readBytes()
            require(bytes.isNotEmpty() && bytes.last() == 0.toByte())
            return String(bytes, 0, bytes.size - 1, charset).trim()
        }

        private fun ByteArrayInputStream.text(): String {
            if (peek() == 0x7f) read() // Quote
            val bytes = ByteArrayOutputStream()
            while (true) {
                val b = octet()
                if (b == 0) return bytes.toString("UTF-8").trim()
                bytes.write(b)
            }
        }
    }
}
