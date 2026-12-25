package cn.ppps.forwarder.utils.sender

import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.entity.MsgInfo
import cn.ppps.forwarder.entity.result.ServerchanResult
import cn.ppps.forwarder.entity.setting.ServerchanSetting
import cn.ppps.forwarder.utils.Log
import cn.ppps.forwarder.utils.SendUtils
import cn.ppps.forwarder.utils.SettingUtils
import cn.ppps.forwarder.utils.interceptor.LoggingInterceptor
import com.google.gson.Gson
import com.xuexiang.xhttp2.XHttp
import com.xuexiang.xhttp2.callback.SimpleCallBack
import com.xuexiang.xhttp2.exception.ApiException

class ServerchanUtils {
    companion object {

        private val TAG: String = ServerchanUtils::class.java.simpleName
        private val SCX_REGEX = Regex("^scx-([1-9][0-9]{0,19})-(.+)$")
        private val SCTP_REGEX = Regex("^sctp(\\d+)t", RegexOption.IGNORE_CASE)

        @Throws(IllegalArgumentException::class)
        fun buildRequestUrl(rawSendKey: String): String {
            val sendKey = rawSendKey.trim()
            if (sendKey.isEmpty()) {
                throw IllegalArgumentException("ServerChan SendKey cannot be empty")
            }
            // Server酱 Max：严格区分大小写，格式不合法时直接报错，禁止静默回退到 Turbo 地址
            if (sendKey.startsWith("scx-")) {
                val maxMatch = SCX_REGEX.matchEntire(sendKey)
                    ?: throw IllegalArgumentException("Invalid ServerChan Max SendKey format")
                val uid = maxMatch.groupValues[1]
                return "https://$uid.max.ft07.com/$sendKey.send"
            }
            // 兼容 Server酱³ SendKey，提取数字 UID；格式不合法时直接报错，禁止静默回退
            if (sendKey.startsWith("sctp", ignoreCase = true)) {
                val sc3Match = SCTP_REGEX.find(sendKey)
                val uid = sc3Match?.groups?.get(1)?.value
                    ?: throw IllegalArgumentException("Invalid ServerChan 3 SendKey format")
                return "https://$uid.push.ft07.com/send/$sendKey.send"
            }
            // 默认 Server酱·Turbo 推送地址
            return "https://sctapi.ftqq.com/$sendKey.send"
        }

        internal fun redactRequestUrl(requestUrl: String): String {
            val lastSlash = requestUrl.lastIndexOf('/')
            if (lastSlash < 0) return "***"
            val suffix = if (requestUrl.endsWith(".send")) ".send" else ""
            return requestUrl.substring(0, lastSlash + 1) + "***" + suffix
        }

        internal fun buildRequestParams(
            setting: ServerchanSetting,
            title: String,
            content: String
        ): LinkedHashMap<String, String> {
            val params = LinkedHashMap<String, String>()
            params["title"] = title
            params["desp"] = content
            if (setting.channel.isNotEmpty()) params["channel"] = setting.channel
            if (setting.openid.isNotEmpty()) params["group"] = setting.openid
            return params
        }

        fun sendMsg(
            setting: ServerchanSetting,
            msgInfo: MsgInfo,
            rule: Rule? = null,
            senderIndex: Int = 0,
            logId: Long = 0L,
            msgId: Long = 0L
        ) {
            val requestUrl = buildRequestUrl(setting.sendKey)

            val title: String = if (rule != null) {
                msgInfo.getTitleForSend(setting.titleTemplate, rule.regexReplace, rule.title)
            } else {
                msgInfo.getTitleForSend(setting.titleTemplate)
            }
            val content: String = if (rule != null) {
                msgInfo.getContentForSend(rule.smsTemplate, rule.regexReplace, rule.title)
            } else {
                msgInfo.getContentForSend(SettingUtils.smsTemplate)
            }

            Log.i(TAG, "requestUrl:${redactRequestUrl(requestUrl)}")

            val request = XHttp.post(requestUrl)
            buildRequestParams(setting, title, content).forEach { (key, value) ->
                request.params(key, value)
            }

            request.keepJson(true)
                .retryCount(SettingUtils.requestRetryTimes) //超时重试的次数
                .retryDelay(SettingUtils.requestDelayTime * 1000) //超时重试的延迟时间
                .retryIncreaseDelay(SettingUtils.requestDelayTime * 1000) //超时重试叠加延时
                .timeStamp(true) //url自动追加时间戳，避免缓存
                .addInterceptor(LoggingInterceptor(logId)) //增加一个log拦截器, 记录请求日志
                .execute(object : SimpleCallBack<String>() {

                    override fun onError(e: ApiException) {
                        Log.e(TAG, e.detailMessage)
                        val status = 0
                        SendUtils.updateLogs(logId, status, e.displayMessage)
                        SendUtils.senderLogic(status, msgInfo, rule, senderIndex, msgId)
                    }

                    override fun onSuccess(response: String) {
                        Log.i(TAG, response)
                        val resp = Gson().fromJson(response, ServerchanResult::class.java)
                        val status = if (resp?.code == 0L) 2 else 0
                        SendUtils.updateLogs(logId, status, response)
                        SendUtils.senderLogic(status, msgInfo, rule, senderIndex, msgId)
                    }

                })

        }

    }
}