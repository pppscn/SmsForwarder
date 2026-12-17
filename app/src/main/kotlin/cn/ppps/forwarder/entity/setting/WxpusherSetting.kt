package cn.ppps.forwarder.entity.setting

import java.io.Serializable

data class WxpusherSetting(
    var appToken: String = "",
    var uids: String = "",
    var topicIds: String = "",
    var contentType: Int = 1,
    var summaryTemplate: String = "",
) : Serializable
