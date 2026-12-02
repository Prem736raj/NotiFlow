package com.premraj.notiflow.wellbeing

import com.premraj.notiflow.wellbeing.shortvideo.*
import org.junit.Assert.*
import org.junit.Test

class VideoCounterTest {
    @Test fun watchNavigationTimeoutUsesTheOriginalTapRatherThanTheSettledSampleTime() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.NORMAL, "A", true), 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.NORMAL, "A", true), 9000,
            watchNavigation = true, watchNavigationAt = 1000).long)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.NORMAL, "B", true), 12_000).long)
    }
    @Test fun missingTitleDuringWatchPageRefreshDoesNotTurnAutoplayIntoANewOpen() {
        val detector = YoutubeShortsDetector(); val engine = VideoCounterEngine()
        fun page(title: String?) = detector.detect(listOfNotNull(VisibleNode("watch_fragment"),
            title?.let { VisibleNode("video_title", it) }))
        assertTrue(engine.accept("yt", page("A"), 0).long)
        assertFalse(engine.accept("yt", page(null), 1000).long)
        assertFalse(engine.accept("yt", page("B"), 2000).long)
    }
    @Test fun actualSettlingGateRejectsFlickerAndWaitsForTheNewPagerIndex() {
        val gate = VideoObservationGate()
        val surface = VideoSurface(VideoMode.SHORT, "Clip")
        assertFalse(gate.settled("yt", surface, 0, 0))
        assertFalse(gate.settled("yt", VideoSurface(VideoMode.AD), 0, 100))
        assertFalse(gate.settled("yt", surface, 0, 200))
        assertTrue(gate.settled("yt", surface, 0, 700))
        assertFalse(gate.settled("yt", surface, 1, 800))
        assertTrue(gate.settled("yt", surface, 1, 1300))
        assertFalse(gate.settled("ig", surface, 1, 1400))
        gate.reset()
        assertFalse(gate.settled("ig", surface, 1, 2000))
    }
    @Test fun delayedMetadataAfterIndexedSwipeDoesNotCountTheSwipeTwice() {
        val engine = VideoCounterEngine()
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "A"), 1000, 0).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "A"), 2000, 1).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "B"), 3000).short)
    }

    @Test fun duplicateScrollAndContentEventsOnlyCountOnce() {
        val engine = VideoCounterEngine()
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "a"), 0).short)
        repeat(20) { assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "a"), 1000L + it).short) }
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "b"), 2000).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "b"), 2100).short)
    }
    @Test fun independentAppsHaveIndependentDebouncing() {
        val engine = VideoCounterEngine()
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "same"), 0).short)
        assertTrue(engine.accept("ig", VideoSurface(VideoMode.SHORT, "same"), 100).short)
    }
    @Test fun adAndUnknownFlickerDoNotCountOrResetIdentity() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.SHORT, "a"), 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.AD), 2000).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.UNKNOWN), 2100).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "a"), 3000).short)
    }
    @Test fun missingIdentityUsesChangedPageIndexConservatively() {
        val engine = VideoCounterEngine()
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT), 0, 0).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT), 1000, 0).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT), 2000, 1).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT), 4000, null).short)
    }
    @Test fun delayedMetadataDoesNotCountInitialVideoAgain() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.SHORT), 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "caption"), 2000).short)
    }
    @Test fun watchPageCountsOpensRatherThanEveryContentChange() {
        val engine = VideoCounterEngine()
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.NORMAL, watchPage = true), 0).long)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.NORMAL, watchPage = true), 1000).long)
        engine.accept("yt", VideoSurface(VideoMode.NORMAL), 2000)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.NORMAL, watchPage = true), 3000).long)
    }
    @Test fun detectorsRequirePlayerEvidenceAndRejectKnownAds() {
        VideoDetectors.all.forEach { detector ->
            val resource = detector as ResourceDetector
            assertEquals(VideoMode.NORMAL, detector.detect(listOf(VisibleNode("tab", resource.tabWords.first(), true))).mode)
            val player = VisibleNode("${detector.packageName}:id/${resource.playerIds.first()}")
            assertEquals(VideoMode.SHORT, detector.detect(listOf(player)).mode)
            assertEquals(VideoMode.AD, detector.detect(listOf(player, VisibleNode("sponsored_label", "Sponsored"))).mode)
        }
    }
    @Test fun identityIgnoresLikesAndCommentCounters() {
        val detector = YoutubeShortsDetector()
        val first = detector.detect(listOf(VisibleNode("reel_watch_fragment"), VisibleNode("reel_title", "Video"), VisibleNode("likes", "5")))
        val second = detector.detect(listOf(VisibleNode("reel_watch_fragment"), VisibleNode("reel_title", "Video"), VisibleNode("likes", "6")))
        assertEquals(first, second)
    }
    @Test fun metadataBeforeAndAfterIndexedSwipeHasOneAuthoritativeSignal() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.SHORT, "A"), 0, 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "B"), 1000).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "B"), 1500, 1).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "B"), 3000, 1).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "A"), 3500, 0).short)
    }
    @Test fun stablePagerChangesUnderNineHundredMillisecondsAreNotDropped() {
        val engine = VideoCounterEngine()
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT), 0, 0).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT), 500, 1).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT), 1000, 2).short)
    }
    @Test fun missingPagerAfterIndexedEntryCannotTurnLabelsIntoPhantomSwipes() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.SHORT, "A"), 0, 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "B"), 1000).short)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "C"), 2000).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "C"), 2500, 2).short)
    }
    @Test fun firstLateIndexEnrichesEntryAndUncommittedTrialDoesNotMutateEngine() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.SHORT, "A"), 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.SHORT, "B"), 1000, 1).short)
        assertTrue(engine.copy().accept("yt", VideoSurface(VideoMode.SHORT, "C"), 2000, 2).short)
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "C"), 2500, 2).short)
        engine.leave("yt")
        assertTrue(engine.accept("yt", VideoSurface(VideoMode.SHORT, "C"), 3000, 2).short)
    }
    @Test fun consecutiveWatchPagesRequireNavigationAndChangedTitleWhileAutoplayDoesNotCount() {
        val engine = VideoCounterEngine()
        fun watch(title: String) = VideoSurface(VideoMode.NORMAL, title, watchPage = true)
        assertTrue(engine.accept("yt", watch("A"), 0).long)
        assertFalse(engine.accept("yt", watch("B"), 1000).long) // autoplay
        assertFalse(engine.accept("yt", watch("B"), 2000, watchNavigation = true).long)
        assertTrue(engine.accept("yt", watch("C"), 2500).long) // navigation label arrives later
        assertFalse(engine.accept("yt", watch("C"), 3000).long)
        assertFalse(engine.accept("yt", watch("D"), 3500).long)
    }
    @Test fun watchNavigationExpiresAndLateFirstTitleIsOnlyMetadata() {
        val engine = VideoCounterEngine()
        engine.accept("yt", VideoSurface(VideoMode.NORMAL, watchPage = true), 0)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.NORMAL, "A", true), 1000, watchNavigation = true).long)
        assertFalse(engine.accept("yt", VideoSurface(VideoMode.NORMAL, "B", true), 12_000).long)
    }
    @Test fun sanitizedFixturesCoverEveryProfileWithoutReadingUnrelatedText() {
        VideoDetectors.all.forEach { detector ->
            val profile = detector as ResourceDetector
            assertFalse(profile.allowsText("other.app:id/${profile.identityIds.first()}", false))
            val base = listOf(VisibleNode(profile.playerIds.first()), VisibleNode(profile.identityIds.first(), "Clip"))
            val safe = profile.sanitize(base + listOf(VisibleNode("message", "private message"),
                VisibleNode(profile.identityIds.first(), "secret", editable = true),
                VisibleNode("sponsored_label", "Sponsored", visible = false)))
            assertFalse(safe.any { it.text.contains("private") || it.text == "secret" })
            val first = detector.detect(safe)
            assertEquals(VideoSurface(VideoMode.SHORT, "Clip"), first)
            assertEquals(first, detector.detect(base + VisibleNode("caption_unrelated", "Sponsored")))
            assertEquals(VideoMode.AD, detector.detect(base + VisibleNode("ad_badge", "विज्ञापन")).mode)
            assertEquals(first, detector.detect(base + VisibleNode("other.app:id/ad_badge", "Sponsored")))
        }
    }
    @Test fun creatorMetadataCannotBecomeAVideoIdentityAndWatchMiniplayerIsExcluded() {
        val detector = YoutubeShortsDetector()
        assertNull(detector.detect(listOf(VisibleNode("reel_watch_fragment"), VisibleNode("reel_channel_name", "Creator"))).identity)
        val watch = listOf(VisibleNode("watch_fragment"), VisibleNode("video_title", "Title"))
        assertEquals(VideoSurface(VideoMode.NORMAL, "Title", true), detector.detect(watch))
        assertFalse(detector.detect(watch + VisibleNode("miniplayer")).watchPage)
    }
    @Test fun fallbackRequiresBothASelectedSupportedTabAndAProfilePlayerToken() {
        VideoDetectors.all.forEach { detector ->
            val profile = detector as ResourceDetector
            val tab = VisibleNode("navigation_tab", profile.tabWords.first(), selected = true)
            val player = VisibleNode("${profile.fallbackPlayerTokens.first()}_updated_pager")
            assertEquals(VideoMode.NORMAL, detector.detect(listOf(tab)).mode)
            assertEquals(VideoMode.NORMAL, detector.detect(listOf(player)).mode)
            assertEquals(VideoMode.SHORT, detector.detect(listOf(tab, player)).mode)
        }
    }
}
