// Tautan pairing untuk QR. Acuan: core/src/pair.rs.
package com.findxstd.warp.core

private const val PREFIX = "warp://pair?"
private const val MAX_HOSTS = 8

/** Hanya alamat jaringan lokal, agar QR asing tidak bisa mengarahkan file ke internet. */
fun isLocalAddress(ip: String): Boolean {
    val parts = ip.split('.')
    if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } || (it.length > 1 && it[0] == '0') }) return false
    val o = parts.map { it.toInt() }
    if (o.any { it > 255 }) return false
    return o[0] == 10 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168) || (o[0] == 169 && o[1] == 254) || (o[0] == 100 && o[1] in 64..127)
}

fun makeLink(hosts: List<String>, port: Int, secret: ByteArray) =
    "${PREFIX}v=1&c=${formatCode(secret)}&p=$port&h=${hosts.filter(::isLocalAddress).take(MAX_HOSTS).joinToString(",")}"

data class PairTarget(val address: String, val code: String)

fun parseLink(link: String): PairTarget? {
    val text = link.trim()
    if (text.length > 512 || !text.startsWith(PREFIX)) return null
    val values = HashMap<String, String>()
    for (pair in text.removePrefix(PREFIX).split('&')) {
        val at = pair.indexOf('=')
        if (at < 0) return null
        val key = pair.substring(0, at)
        if (key in listOf("v", "c", "p", "h") && values.put(key, pair.substring(at + 1)) != null) return null
    }
    if (values["v"] != "1") return null
    val secret = parseCode(values["c"] ?: return null) ?: return null
    val port = values["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val hosts = values["h"]?.split(',') ?: return null
    if (hosts.size > MAX_HOSTS || !hosts.all(::isLocalAddress)) return null
    return PairTarget(hosts.joinToString(",") { "$it:$port" }, formatCode(secret))
}

/** "host", "host:port", atau daftar dipisah koma. */
fun parseTargets(address: String): List<Pair<String, Int>> = address.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    .take(MAX_HOSTS).map { it.substringBefore(':') to (it.substringAfter(':', "").toIntOrNull() ?: WARP_PORT) }
