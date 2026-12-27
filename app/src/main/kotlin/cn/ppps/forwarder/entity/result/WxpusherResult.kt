package cn.ppps.forwarder.entity.result

data class WxpusherResult(
    var code: Int? = null,
    var msg: String? = null,
    var data: Any? = null,
    var success: Boolean? = null,
)
