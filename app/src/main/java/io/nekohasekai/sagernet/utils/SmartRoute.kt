package io.nekohasekai.sagernet.utils

/**
 * Built-in domains that are always kept out of the proxy when mainland bypass
 * is enabled. They cover the ByteDance / Douyin CDN domains that are sometimes
 * missing from geosite:cn.
 */
object SmartRoute {

    val defaultDirectDomains = listOf(
        "douyin.com",
        "douyinvod.com",
        "douyincdn.com",
        "douyinpic.com",
        "douyinstatic.com",
        "amemv.com",
        "snssdk.com",
        "pstatp.com",
        "byteimg.com",
        "bytedance.com",
        "ibytedtos.com",
        "zijieapi.com",
        "volccdn.com",
        "volces.com",
        "ixigua.com",
        "toutiao.com",
        "feishu.cn",
    )

    fun parseDomains(raw: String): List<String> = raw
        .lineSequence()
        .flatMap { it.split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
        .distinct()
        .toList()

}
