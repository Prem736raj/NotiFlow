package com.premraj.notiflow.wellbeing.shortvideo

enum class VideoMode { SHORT, NORMAL, UNKNOWN, AD }
data class VisibleNode(val id: String, val text: String = "", val selected: Boolean = false,
    val visible: Boolean = true, val editable: Boolean = false, val password: Boolean = false)
data class VideoSurface(val mode: VideoMode, val identity: String? = null, val watchPage: Boolean = false)
interface ShortVideoDetector {
    val packageName: String
    val label: String
    fun detect(nodes: List<VisibleNode>): VideoSurface
}

// Text is transient, restricted to visible nodes and never written to storage/debug logs.
abstract class ResourceDetector : ShortVideoDetector {
    abstract val playerIds: Set<String>
    abstract val identityIds: Set<String>
    abstract val tabWords: Set<String>
    open val fallbackPlayerTokens = setOf("reel")
    val adIds = setOf("ad_badge", "sponsored_label", "ad_text", "sponsor_label")
    val watchTitleIds = setOf("video_title", "title")
    fun allowsText(id: String, selected: Boolean): Boolean {
        if (id.contains(":id/") && id.substringBefore(":id/") != packageName) return false
        val name = id.substringAfter(":id/")
        return name in identityIds || name in adIds ||
            (packageName == YOUTUBE && name in watchTitleIds) ||
            (selected && (name.contains("tab") || name.contains("navigation")))
    }
    /** Shared by the accessibility traversal and fixtures. Never retain arbitrary page text. */
    fun sanitize(nodes: List<VisibleNode>): List<VisibleNode> = nodes.asSequence()
        .filter { it.visible && (!it.id.contains(":id/") || it.id.substringBefore(":id/") == packageName) }
        .map { it.copy(text = if (it.editable || it.password || !allowsText(it.id, it.selected)) ""
            else it.text.take(250).trim()) }.toList()
    override fun detect(nodes: List<VisibleNode>): VideoSurface {
        val safe = sanitize(nodes)
        val ids = safe.map { it.id.substringAfter(":id/") }.toSet()
        val player = ids.any { it in playerIds }
        val selectedTab = safe.any { it.selected && it.text.lowercase(java.util.Locale.ROOT) in tabWords }
        // A selected navigation tab alone is not evidence of a visible video.
        val fallbackPlayer = ids.any { id -> fallbackPlayerTokens.any { id.contains(it) } &&
            (id.contains("player") || id.contains("pager")) }
        val short = player || (selectedTab && fallbackPlayer)
        if (safe.any { it.id.substringAfter(":id/") in adIds &&
                it.text.lowercase(java.util.Locale.ROOT) in setOf("sponsored", "advertisement", "ad", "paid partnership", "प्रायोजित", "विज्ञापन") })
            return VideoSurface(VideoMode.AD)
        if (!short) {
            val watch = packageName == YOUTUBE && ids.none { it.contains("miniplayer") } &&
                ("watch_fragment" in ids || ("watch_while_player" in ids && ids.any { it in watchTitleIds }))
            val title = if (watch) watchTitleIds.firstNotNullOfOrNull { id -> safe.firstOrNull {
                it.id.substringAfter(":id/") == id && it.text.isNotBlank() }?.text } else null
            return VideoSurface(VideoMode.NORMAL, identity = title, watchPage = watch)
        }
        // A creator name is not a video identity; appended metadata changes are not swipes.
        val identity = identityIds.firstNotNullOfOrNull { id -> safe.firstOrNull {
            it.id.substringAfter(":id/") == id && it.text.isNotBlank() }?.text }
        return VideoSurface(VideoMode.SHORT, identity)
    }
    companion object { const val YOUTUBE = "com.google.android.youtube" }
}
class YoutubeShortsDetector : ResourceDetector() {
    override val fallbackPlayerTokens = setOf("reel", "shorts")
    companion object {
        // Click evidence for navigating between watch pages; title changes alone include autoplay.
        val watchNavigationIds = setOf("related_video", "related_video_title", "video_with_context", "video_with_context_thumbnail")
    }
    override val packageName = YOUTUBE
    override val label = "YouTube Shorts"
    override val playerIds = setOf("reel_watch_fragment", "reel_recycler", "shorts_player", "reel_player_page_container")
    override val identityIds = setOf("reel_title", "reel_video_title", "reel_player_header_title")
    override val tabWords = setOf("shorts", "शॉर्ट्स")
}
class InstagramReelsDetector : ResourceDetector() {
    override val fallbackPlayerTokens = setOf("clips", "reel")
    override val packageName = "com.instagram.android"
    override val label = "Instagram Reels"
    override val playerIds = setOf("clips_viewer_view_pager", "clips_viewer_video_layout", "clips_video_container")
    override val identityIds = setOf("clips_caption", "clips_video_caption")
    override val tabWords = setOf("reels", "रील्स")
}
class FacebookReelsDetector : ResourceDetector() {
    override val packageName = "com.facebook.katana"
    override val label = "Facebook Reels"
    override val playerIds = setOf("reels_viewer", "reels_view_pager", "reels_video_container")
    override val identityIds = setOf("reel_caption", "reels_caption")
    override val tabWords = setOf("reels", "रील्स")
}
object VideoDetectors {
    val all: List<ShortVideoDetector> = listOf(YoutubeShortsDetector(), InstagramReelsDetector(), FacebookReelsDetector())
}
