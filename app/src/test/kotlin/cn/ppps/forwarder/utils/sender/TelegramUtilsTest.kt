package cn.ppps.forwarder.utils.sender

import org.junit.Assert.assertEquals
import org.junit.Test

class TelegramUtilsTest {

    private val sms = "A&B <1234> \"ok\""

    @Test
    fun escapeForParseMode_encodesHtml() {
        assertEquals("A&amp;B &lt;1234&gt; &quot;ok&quot;", TelegramUtils.escapeForParseMode(sms, "HTML"))
    }

    @Test
    fun escapeForParseMode_keepsPlainText() {
        assertEquals(sms, TelegramUtils.escapeForParseMode(sms, "TEXT"))
    }

    @Test
    fun escapeForParseMode_escapesOnlyReservedCharacterInMarkdown() {
        assertEquals("A&B <1234\\> \"ok\"", TelegramUtils.escapeForParseMode(sms, "MarkdownV2"))
    }
}
