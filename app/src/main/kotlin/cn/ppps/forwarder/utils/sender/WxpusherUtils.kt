package cn.ppps.forwarder.utils.sender

import cn.ppps.forwarder.R
import cn.ppps.forwarder.database.entity.Rule
import cn.ppps.forwarder.entity.MsgInfo
import cn.ppps.forwarder.entity.result.WxpusherResult
import cn.ppps.forwarder.entity.setting.WxpusherSetting
import cn.ppps.forwarder.utils.Log
import cn.ppps.forwarder.utils.SendUtils
import cn.ppps.forwarder.utils.SettingUtils
import com.google.gson.Gson
import com.xuexiang.xhttp2.XHttp
import com.xuexiang.xhttp2.callback.SimpleCallBack
import com.xuexiang.xhttp2.exception.ApiException
import com.xuexiang.xutil.resource.ResUtils.getString

class WxpusherUtils private constructor() {
    companion object {

        private val TAG: String = WxpusherUtils::class.java.simpleName
        private const val REQUEST_URL = "https://wxpusher.zjiecode.com/api/send/message"
        private const val MAX_UIDS = 2000
        private const val MAX_TOPIC_IDS = 5
        private const val MAX_SUMMARY_LENGTH = 100
        private val SPLIT_REGEX = Regex("[,，;；\\s]+")

        fun parseUids(raw: String): List<String> {
            return raw.split(SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }

        /**
         * 返回 null 表示存在非数字的主题 ID。
         */
        fun parseTopicIds(raw: String): List<Int>? {
            val ids = mutableListOf<Int>()
            for (item in raw.split(SPLIT_REGEX)) {
                val text = item.trim()
                if (text.isEmpty()) continue
                val id = text.toIntOrNull() ?: return null
                if (!ids.contains(id)) ids.add(id)
            }
            return ids
        }

        fun sendMsg(
            setting: WxpusherSetting,
            msgInfo: MsgInfo,
            rule: Rule? = null,
            senderIndex: Int = 0,
            logId: Long = 0L,
            msgId: Long = 0L
        ) {
            val appToken = setting.appToken.trim()
            val uids = parseUids(setting.uids)
            val topicIds = parseTopicIds(setting.topicIds)

            if (appToken.isEmpty()) {
                fail(getString(R.string.wxpusher_invalid_token), msgInfo, rule, senderIndex, logId, msgId)
                return
            }
            if (topicIds == null) {
                fail(getString(R.string.wxpusher_invalid_topic_id), msgInfo, rule, senderIndex, logId, msgId)
                return
            }
            if (uids.isEmpty() && topicIds.isEmpty()) {
                fail(getString(R.string.wxpusher_invalid_recipients), msgInfo, rule, senderIndex, logId, msgId)
                return
            }
            if (uids.size > MAX_UIDS) {
                fail(getString(R.string.wxpusher_too_many_uids), msgInfo, rule, senderIndex, logId, msgId)
                return
            }
            if (topicIds.size > MAX_TOPIC_IDS) {
                fail(getString(R.string.wxpusher_too_many_topics), msgInfo, rule, senderIndex, logId, msgId)
                return
            }

            val summary: String = if (setting.summaryTemplate.isBlank()) {
                ""
            } else if (rule != null) {
                msgInfo.getTitleForSend(setting.summaryTemplate, rule.regexReplace, rule.title)
            } else {
                msgInfo.getTitleForSend(setting.summaryTemplate)
            }
            val content: String = if (rule != null) {
                msgInfo.getContentForSend(rule.smsTemplate, rule.regexReplace, rule.title)
            } else {
                msgInfo.getContentForSend(SettingUtils.smsTemplate)
            }

            val msgMap: MutableMap<String, Any> = mutableMapOf()
            msgMap["appToken"] = appToken
            msgMap["content"] = content
            msgMap["contentType"] = if (setting.contentType in 1..3) setting.contentType else 1
            if (uids.isNotEmpty()) msgMap["uids"] = uids
            if (topicIds.isNotEmpty()) msgMap["topicIds"] = topicIds
            if (summary.isNotEmpty()) msgMap["summary"] = truncate(summary, MAX_SUMMARY_LENGTH)

            val requestMsg: String = Gson().toJson(msgMap)
            Log.i(TAG, "requestUrl:$REQUEST_URL, contentType:${msgMap["contentType"]}, uids:${uids.size}, topics:${topicIds.size}")

            XHttp.post(REQUEST_URL)
                .upJson(requestMsg)
                .keepJson(true)
                .retryCount(SettingUtils.requestRetryTimes) //超时重试的次数
                .retryDelay(SettingUtils.requestDelayTime * 1000) //超时重试的延迟时间
                .retryIncreaseDelay(SettingUtils.requestDelayTime * 1000) //超时重试叠加延时
                .execute(object : SimpleCallBack<String>() {

                    override fun onError(e: ApiException) {
                        Log.e(TAG, e.detailMessage)
                        val status = 0
                        SendUtils.updateLogs(logId, status, e.displayMessage)
                        SendUtils.senderLogic(status, msgInfo, rule, senderIndex, msgId)
                    }

                    override fun onSuccess(response: String) {
                        Log.i(TAG, response)

                        val resp = runCatching {
                            Gson().fromJson(response, WxpusherResult::class.java)
                        }.getOrNull()
                        val status = if (resp?.code == 1000) 2 else 0
                        SendUtils.updateLogs(logId, status, response)
                        SendUtils.senderLogic(status, msgInfo, rule, senderIndex, msgId)
                    }

                })
        }

        private fun fail(
            message: String,
            msgInfo: MsgInfo,
            rule: Rule?,
            senderIndex: Int,
            logId: Long,
            msgId: Long
        ) {
            SendUtils.updateLogs(logId, 0, message)
            SendUtils.senderLogic(0, msgInfo, rule, senderIndex, msgId)
        }

        private fun truncate(text: String, maxCodePoints: Int): String {
            if (text.codePointCount(0, text.length) <= maxCodePoints) return text
            return text.substring(0, text.offsetByCodePoints(0, maxCodePoints))
        }
    }
}
