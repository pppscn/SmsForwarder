package cn.ppps.forwarder.utils.sender

import cn.ppps.forwarder.entity.result.ServerchanResult
import cn.ppps.forwarder.entity.setting.ServerchanSetting
import com.google.gson.Gson
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class ServerchanUtilsTest {

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val hostHeader: String?,
        val contentType: String?,
        val body: String,
    )

    @Test
    fun buildRequestUrl_routesMaxKeyPreservingCase() {
        val key = "scx-12345-AbCdEfGhIjKlMnOpQrStUvWx"
        val url = ServerchanUtils.buildRequestUrl(key)
        assertEquals("https://12345.max.ft07.com/$key.send", url)
    }

    @Test
    fun buildRequestUrl_trimsWhitespaceForAllKeyTypes() {
        assertEquals(
            "https://12345.max.ft07.com/scx-12345-AbCdEfGhIjKlMnOpQrStUvWx.send",
            ServerchanUtils.buildRequestUrl("  scx-12345-AbCdEfGhIjKlMnOpQrStUvWx \n")
        )
        assertEquals(
            "https://12345.push.ft07.com/send/sctp12345tAbCdEf.send",
            ServerchanUtils.buildRequestUrl("  sctp12345tAbCdEf  ")
        )
        assertEquals(
            "https://sctapi.ftqq.com/SCT12345TAbCdEf.send",
            ServerchanUtils.buildRequestUrl("\tSCT12345TAbCdEf ")
        )
    }

    @Test
    fun buildRequestUrl_supportsBoundaryMaxUidLengths() {
        assertEquals(
            "https://1.max.ft07.com/scx-1-a.send",
            ServerchanUtils.buildRequestUrl("scx-1-a")
        )
        val uid20 = "12345678901234567890"
        val key20 = "scx-$uid20-AbCdEf"
        assertEquals(
            "https://$uid20.max.ft07.com/$key20.send",
            ServerchanUtils.buildRequestUrl(key20)
        )
    }

    @Test
    fun buildRequestUrl_routesSc3Key() {
        val key = "sctp12345tAbCdEf"
        assertEquals(
            "https://12345.push.ft07.com/send/$key.send",
            ServerchanUtils.buildRequestUrl(key)
        )
    }

    @Test
    fun buildRequestUrl_routesTurboKey() {
        val key = "SCT12345TAbCdEf"
        assertEquals(
            "https://sctapi.ftqq.com/$key.send",
            ServerchanUtils.buildRequestUrl(key)
        )
    }

    @Test
    fun buildRequestUrl_rejectsInvalidMaxKeysWithoutFallbackOrLeak() {
        val invalidMaxKeys = listOf(
            "scx-0-abc",
            "scx-abc-def",
            "scx-1-",
            "scx-1",
            "scx-",
            "scx-01-abc",
            "scx-123456789012345678901-abc",
        )
        for (badKey in invalidMaxKeys) {
            try {
                ServerchanUtils.buildRequestUrl(badKey)
                fail("Expected IllegalArgumentException for invalid Max key")
            } catch (e: IllegalArgumentException) {
                val msg = e.message ?: ""
                assertFalse("Error message must not fall back or mention sctapi.ftqq.com", msg.contains("sctapi.ftqq.com"))
                assertFalse("Error message must not leak raw SendKey", msg.contains(badKey))
            }
        }
    }

    @Test
    fun buildRequestUrl_rejectsInvalidSc3AndEmptyKeysWithoutFallbackOrLeak() {
        val invalidKeys = listOf(
            "sctp-invalid",
            "sctp12345",
            "sctpabc",
            "",
            "   ",
        )
        for (badKey in invalidKeys) {
            try {
                ServerchanUtils.buildRequestUrl(badKey)
                fail("Expected IllegalArgumentException for invalid key")
            } catch (e: IllegalArgumentException) {
                val msg = e.message ?: ""
                assertFalse("Error message must not mention sctapi.ftqq.com", msg.contains("sctapi.ftqq.com"))
                if (badKey.isNotBlank()) {
                    assertFalse("Error message must not leak raw SendKey", msg.contains(badKey))
                }
            }
        }
    }

    @Test
    fun redactRequestUrl_masksSendKeyAcrossAllEndpoints() {
        val maxKey = "scx-12345-AbCdEfGhIjKlMnOpQrStUvWx"
        val maxRedacted = ServerchanUtils.redactRequestUrl(ServerchanUtils.buildRequestUrl(maxKey))
        assertEquals("https://12345.max.ft07.com/***.send", maxRedacted)
        assertFalse(maxRedacted.contains(maxKey))

        val sc3Key = "sctp12345tAbCdEf"
        val sc3Redacted = ServerchanUtils.redactRequestUrl(ServerchanUtils.buildRequestUrl(sc3Key))
        assertEquals("https://12345.push.ft07.com/send/***.send", sc3Redacted)
        assertFalse(sc3Redacted.contains(sc3Key))

        val turboKey = "SCT12345TAbCdEf"
        val turboRedacted = ServerchanUtils.redactRequestUrl(ServerchanUtils.buildRequestUrl(turboKey))
        assertEquals("https://sctapi.ftqq.com/***.send", turboRedacted)
        assertFalse(turboRedacted.contains(turboKey))
    }

    @Test
    fun settingToString_redactsSendKey() {
        val maxKey = "scx-12345-AbCdEfGhIjKlMnOpQrStUvWx"
        val setting = ServerchanSetting(sendKey = maxKey, channel = "9|66", openid = "oid1")
        val rendered = setting.toString()
        assertFalse("ServerchanSetting.toString() must not expose raw SendKey", rendered.contains(maxKey))
        assertTrue(rendered.contains("sendKey=***"))
    }

    @Test
    fun buildRequestParams_populatesTitleDespAndOptionalFields() {
        val settingWithOptional = ServerchanSetting(
            sendKey = "scx-12345-AbCdEfGhIjKlMnOpQrStUvWx",
            channel = "9|66",
            openid = "user1,user2"
        )
        val params = ServerchanUtils.buildRequestParams(settingWithOptional, "SMS Title", "SMS Body")
        assertEquals("SMS Title", params["title"])
        assertEquals("SMS Body", params["desp"])
        assertEquals("9|66", params["channel"])
        assertEquals("user1,user2", params["group"])

        val settingMinimal = ServerchanSetting(sendKey = "scx-12345-AbCdEfGhIjKlMnOpQrStUvWx")
        val minimalParams = ServerchanUtils.buildRequestParams(settingMinimal, "Title", "Body")
        assertEquals(mapOf("title" to "Title", "desp" to "Body"), minimalParams)
    }

    @Test
    fun mockHttpServer_receivesExpectedPostUrlHeadersAndPayloadForAllRoutes() {
        val recorded = CopyOnWriteArrayList<RecordedRequest>()
        val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val executor = Executors.newSingleThreadExecutor()
        val responseJson = """{"code":0,"message":"success","data":{"pushid":"10001"}}"""
        val responseBytes = responseJson.toByteArray(StandardCharsets.UTF_8)

        executor.submit {
            while (!serverSocket.isClosed) {
                try {
                    val socket = serverSocket.accept()
                    socket.use { conn ->
                        val input = BufferedInputStream(conn.getInputStream())
                        val requestLine = readLine(input) ?: return@use
                        val parts = requestLine.split(" ")
                        val method = parts.getOrElse(0) { "" }
                        val path = parts.getOrElse(1) { "" }

                        val headers = mutableMapOf<String, String>()
                        while (true) {
                            val line = readLine(input) ?: break
                            if (line.isEmpty()) break
                            val colon = line.indexOf(':')
                            if (colon > 0) {
                                headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                                    line.substring(colon + 1).trim()
                            }
                        }
                        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                        val bodyBytes = ByteArray(contentLength)
                        var readTotal = 0
                        while (readTotal < contentLength) {
                            val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                        recorded.add(
                            RecordedRequest(
                                method = method,
                                path = path,
                                hostHeader = headers["host"],
                                contentType = headers["content-type"],
                                body = String(bodyBytes, 0, readTotal, StandardCharsets.UTF_8),
                            )
                        )

                        val out = conn.getOutputStream()
                        val respHeader = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: application/json; charset=utf-8\r\n" +
                            "Content-Length: ${responseBytes.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        out.write(respHeader.toByteArray(StandardCharsets.US_ASCII))
                        out.write(responseBytes)
                        out.flush()
                    }
                } catch (_: SocketException) {
                    break
                }
            }
        }

        try {
            val port = serverSocket.localPort
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val original = chain.request()
                    val originalHost = original.url().host()
                    val rewrittenUrl = original.url().newBuilder()
                        .scheme("http")
                        .host("127.0.0.1")
                        .port(port)
                        .build()
                    val rewritten = original.newBuilder()
                        .url(rewrittenUrl)
                        .header("Host", originalHost)
                        .build()
                    chain.proceed(rewritten)
                }
                .build()

            val cases = listOf(
                Triple("scx-12345-AbCdEfGhIjKlMnOpQrStUvWx", "12345.max.ft07.com", "/scx-12345-AbCdEfGhIjKlMnOpQrStUvWx.send"),
                Triple("sctp12345tAbCdEf", "12345.push.ft07.com", "/send/sctp12345tAbCdEf.send"),
                Triple("SCT12345TAbCdEf", "sctapi.ftqq.com", "/SCT12345TAbCdEf.send"),
            )

            for ((index, case) in cases.withIndex()) {
                val (key, expectedHost, expectedPath) = case
                val setting = ServerchanSetting(sendKey = key, channel = "9", openid = "op1")
                val targetUrl = ServerchanUtils.buildRequestUrl(setting.sendKey)
                val parsed = HttpUrl.parse(targetUrl)
                assertNotNull("Expected valid URL", parsed)
                assertEquals("https", parsed!!.scheme())
                assertEquals(expectedHost, parsed.host())
                assertEquals(expectedPath, parsed.encodedPath())

                val formBuilder = FormBody.Builder()
                ServerchanUtils.buildRequestParams(setting, "Alert #$index", "Hello Max $index")
                    .forEach { entry -> formBuilder.add(entry.key, entry.value) }

                val request = Request.Builder()
                    .url(targetUrl)
                    .post(formBuilder.build())
                    .build()

                client.newCall(request).execute().use { response ->
                    assertEquals(200, response.code())
                    val respText = response.body()!!.string()
                    val result = Gson().fromJson(respText, ServerchanResult::class.java)
                    assertEquals(0L, result.code)
                }
            }

            assertEquals(3, recorded.size)
            for ((index, case) in cases.withIndex()) {
                val (_, expectedHost, expectedPath) = case
                val req = recorded[index]
                assertEquals("POST", req.method)
                assertEquals(expectedPath, req.path)
                assertEquals(expectedHost, req.hostHeader)
                assertTrue(
                    "Expected form-urlencoded Content-Type, got ${req.contentType}",
                    req.contentType?.startsWith("application/x-www-form-urlencoded") == true
                )
                val form = parseFormBody(req.body)
                assertEquals("Alert #$index", form["title"])
                assertEquals("Hello Max $index", form["desp"])
                assertEquals("9", form["channel"])
                assertEquals("op1", form["group"])
            }
        } finally {
            serverSocket.close()
            executor.shutdownNow()
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (sb.isEmpty()) null else sb.toString()
            }
            if (b == '\n'.code) {
                if (prev == '\r'.code && sb.isNotEmpty()) {
                    sb.deleteCharAt(sb.length - 1)
                }
                return sb.toString()
            }
            sb.append(b.toChar())
            prev = b
        }
    }

    private fun parseFormBody(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        return raw.split("&").associate { pair ->
            val parts = pair.split("=", limit = 2)
            val key = URLDecoder.decode(parts[0], "UTF-8")
            val value = if (parts.size > 1) URLDecoder.decode(parts[1], "UTF-8") else ""
            key to value
        }
    }
}
