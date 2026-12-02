package com.premraj.notiflow.wellbeing.protection

import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

object DomainPolicy {
    fun domain(value: String): String? = runCatching {
        val text = value.trim().takeIf { it.length in 3..4096 && it.none(Char::isWhitespace) } ?: return null
        val uri = URI(if (text.contains("://")) text else "https://$text")
        if (uri.scheme.lowercase(Locale.ROOT) !in setOf("http", "https")) return null
        val authority = uri.rawAuthority ?: return null
        val host = uri.host ?: authority.substringAfterLast('@').substringBefore(':')
        ascii(host.trimEnd('.'))
    }.getOrNull()
    fun ascii(host: String): String? = runCatching {
        val name = if (host.all { it.code < 128 }) host.lowercase(Locale.ROOT) else IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
        if (name.length !in 3..253 || !name.contains('.') || name.all { it.isDigit() || it == '.' }) return null
        if (name.split('.').any { it.isEmpty() || it.length > 63 || it.first() == '-' || it.last() == '-' || it.any { c -> !c.isLetterOrDigit() && c != '-' } }) null else name
    }.getOrNull()
    fun blocked(domain: String, domains: Set<String>): Boolean = blocked(domain) { it in domains }
    fun blocked(domain: String, contains: (String) -> Boolean): Boolean {
        var suffix = domain
        while (suffix.contains('.')) {
            if (contains(suffix)) return true
            suffix = suffix.substringAfter('.')
        }
        return false
    }
    fun parseList(text: String): Set<String> = text.lineSequence().map { it.substringBefore('#').trim() }
        .filter { it.isNotEmpty() }.map { line ->
            val item = line.split(Regex("\\s+")).last()
            ascii(item.trimEnd('.')) ?: error("Invalid domain-list format")
        }.toSet()
    fun keywordMatch(url: String, title: String, keywords: Set<String>): Boolean {
        val decoded = runCatching { URLDecoder.decode(url, "UTF-8") }.getOrDefault(url)
        val text = (decoded.take(4096) + " " + title.take(6000)).lowercase(Locale.ROOT)
        return keywords.any { keyword -> keyword.length in 2..50 &&
            Regex("(?<![\\p{L}\\p{N}_])${Regex.escape(keyword.lowercase(Locale.ROOT))}(?![\\p{L}\\p{N}_])").containsMatchIn(text) }
    }
    // Explicit Google search hosts only: never redirect Gmail, Docs, accounts, etc.
    private val googleSuffixes = setOf("com", "co.in", "co.uk", "de", "fr", "ca", "com.au", "co.jp", "com.br", "es", "it", "nl")
    fun safeSearchHost(domain: String): String? = when {
        googleSuffixes.any { domain == "www.google.$it" || domain == "google.$it" } -> "forcesafesearch.google.com"
        domain in setOf("www.bing.com", "bing.com", "edgeservices.bing.com") -> "strict.bing.com"
        else -> null
    }
    val defaultKeywords = setOf("porn", "pornography", "xxx", "hentai", "अश्लील")
}
