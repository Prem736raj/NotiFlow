package com.premraj.notiflow.wellbeing.protection

data class BrowserProfile(val packages: Set<String>, val urls: Set<String>, val titles: Set<String> = setOf("toolbar_title", "page_title"))
object BrowserProfiles {
    val all = listOf(
        BrowserProfile(setOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary"), setOf("url_bar")),
        BrowserProfile(setOf("org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix"), setOf("mozac_browser_toolbar_url_view", "mozac_browser_toolbar_edit_url_view", "url_bar")),
        BrowserProfile(setOf("com.brave.browser", "com.brave.browser_beta"), setOf("url_bar")),
        BrowserProfile(setOf("com.microsoft.emmx", "com.microsoft.emmx.beta"), setOf("url_bar")),
        BrowserProfile(setOf("com.sec.android.app.sbrowser", "com.sec.android.app.sbrowser.beta"), setOf("location_bar_edit_text", "url_bar")),
        BrowserProfile(setOf("com.opera.browser", "com.opera.browser.beta", "com.opera.mini.native", "com.opera.touch"), setOf("url_field", "url_bar", "addressbarEdit")),
        BrowserProfile(setOf("com.duckduckgo.mobile.android"), setOf("omnibarTextInput", "omnibarTextInputEditText"))
    )
    val packages = all.flatMap { it.packages }.toSet()
    fun forPackage(pkg: String) = all.firstOrNull { pkg in it.packages }
}
/** Transient bounded screen evidence, never persisted or passed to a network client. */
data class BrowserField(val id: String, val text: String, val editable: Boolean = false,
    val focused: Boolean = false, val title: Boolean = false)
data class BrowserSnapshot(val url: String, val title: String)
object BrowserInspection {
    fun inspect(pkg: String, fields: List<BrowserField>): BrowserSnapshot? {
        val profile = BrowserProfiles.forPackage(pkg) ?: return null
        // A URL being typed is not a navigation. Ignore stale page headings while editing.
        val own = fields.take(250).filter { it.id.isEmpty() || it.id.startsWith("$pkg:id/") }
        if (own.any { it.id.substringAfter(":id/") in profile.urls && it.editable && it.focused }) return null
        val url = own.firstOrNull { it.id.substringAfter(":id/") in profile.urls && it.text.isNotBlank() }?.text.orEmpty().take(4096)
        val title = own.asSequence().filter { !it.editable && (it.title || it.id.substringAfter(":id/") in profile.titles) }
            .take(20).map { it.text.take(300) }.joinToString(" ").take(6000)
        return BrowserSnapshot(url, title)
    }
}
