package cn.ppps.forwarder.entity.setting

import java.io.Serializable

data class ServerchanSetting(
    var sendKey: String = "",
    var channel: String = "",
    var openid: String = "",
    var titleTemplate: String = "",
) : Serializable {
    override fun toString(): String {
        val maskedSendKey = if (sendKey.isEmpty()) "" else "***"
        return "ServerchanSetting(sendKey=$maskedSendKey, channel=$channel, openid=$openid, titleTemplate=$titleTemplate)"
    }
}