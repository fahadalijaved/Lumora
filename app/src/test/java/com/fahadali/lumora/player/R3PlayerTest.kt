package com.fahadali.lumora.player

import com.fahadali.lumora.data.db.Kind
import com.fahadali.lumora.player.PlayerRules.AudioFacts
import com.fahadali.lumora.player.PlayerRules.ResumeStart
import com.fahadali.lumora.player.PlayerRules.VideoFacts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UX Round 3, R3-06 (phone player): the stream badges, the episode line, the "Resumed at ·
 * Start over" pill, the loading cover's gate, Open in and its headers, the channel list's search
 * and a doze's save.
 */
class R3PlayerTest {

    // ── P61: the top bar's badges, from what is really playing ──

    private val uhdHdr10 = VideoFacts(3840, 2160, "video/hevc", "hvc1.2.4.L153.B0", PlayerRules.TRANSFER_PQ, hdrStaticInfo = true)
    private val atmos = AudioFacts(6, "audio/eac3-joc", "ec+3")

    @Test fun a4kHdr10FilmWithAtmosSaysAllOfItThenTheAddonLast() {
        assertEquals(listOf("4K", "HDR10", "5.1", "Atmos", "Torrentio"), PlayerRules.streamBadges(false, uhdHdr10, atmos, "Torrentio"))
    }

    @Test fun liveTvHasNoBadgesWhateverItCarries() {
        assertTrue(PlayerRules.streamBadges(true, uhdHdr10, atmos, "Torrentio").isEmpty())
    }

    @Test fun dolbyVisionWinsOverItsHdr10BaseLayer() {
        val dv = VideoFacts(3840, 1600, "video/dolby-vision", "dvh1.08.06", PlayerRules.TRANSFER_PQ, hdrStaticInfo = true)
        assertEquals("DV", PlayerRules.hdrShort(dv))
        // Played as plain HEVC by a decoder without DV: the codec string still says so.
        val asHevc = VideoFacts(3840, 2160, "video/hevc", "dvhe.05.06", PlayerRules.TRANSFER_PQ)
        assertEquals("DV", PlayerRules.hdrShort(asHevc))
        assertEquals(listOf("4K", "DV"), PlayerRules.streamBadges(false, dv, AudioFacts(2), null))
    }

    @Test fun hlgAndPqWithoutHdr10MetadataAndSdr() {
        assertEquals("HLG", PlayerRules.hdrShort(VideoFacts(1920, 1080, colorTransfer = PlayerRules.TRANSFER_HLG)))
        assertEquals("HDR", PlayerRules.hdrShort(VideoFacts(3840, 2160, colorTransfer = PlayerRules.TRANSFER_PQ)))
        assertNull(PlayerRules.hdrShort(VideoFacts(1920, 1080, colorTransfer = 3)))
        assertNull(PlayerRules.hdrShort(VideoFacts(1920, 1080)))
    }

    @Test fun surroundLayoutsAndStereoSaysNothing() {
        assertEquals("5.1", PlayerRules.channelLayout(6))
        assertEquals("7.1", PlayerRules.channelLayout(8))
        assertEquals("4ch", PlayerRules.channelLayout(4))
        assertNull(PlayerRules.channelLayout(2))
        assertNull(PlayerRules.channelLayout(1))
        // Format.NO_VALUE.
        assertNull(PlayerRules.channelLayout(-1))
        assertEquals(listOf("1080p", "7.1"), PlayerRules.streamBadges(false, VideoFacts(1920, 1080), AudioFacts(8, "audio/true-hd"), null))
    }

    @Test fun atmosOnlyWhenTheStreamDeclaresIt() {
        assertTrue(PlayerRules.isAtmos(AudioFacts(6, "audio/eac3-joc")))
        assertTrue(PlayerRules.isAtmos(AudioFacts(6, "audio/eac3", "ec+3")))
        assertFalse(PlayerRules.isAtmos(AudioFacts(6, "audio/eac3", "ec-3")))
        assertFalse(PlayerRules.isAtmos(AudioFacts(6, "audio/ac3")))
    }

    @Test fun qualityGoesByTheLongSideForScopeFilms() {
        assertEquals("1080p", PlayerRules.qualityName(1920, 804))
        assertEquals("4K", PlayerRules.qualityName(3840, 1600))
        assertEquals("720p", PlayerRules.qualityName(1280, 534))
        assertEquals("1440p", PlayerRules.qualityName(2560, 1440))
        assertEquals("576p", PlayerRules.qualityName(720, 576))
        assertNull(PlayerRules.qualityName(0, 0))
    }

    @Test fun theAddonIsLastAndABlankOneIsLeftOut() {
        val v = VideoFacts(1920, 1080)
        assertEquals(listOf("1080p", "Comet"), PlayerRules.streamBadges(false, v, null, " Comet "))
        assertEquals(listOf("1080p"), PlayerRules.streamBadges(false, v, null, "  "))
        assertEquals(listOf("1080p"), PlayerRules.streamBadges(false, v, null, null))
        // Nothing known yet (before the tracks): no badges at all, not even the addon on its own.
        assertTrue(PlayerRules.streamBadges(false, null, null, "Comet").isEmpty())
        // A radio stream (sound only): what its audio says, then the addon.
        assertEquals(listOf("5.1", "Comet"), PlayerRules.streamBadges(false, null, AudioFacts(6), "Comet"))
        assertTrue(PlayerRules.streamBadges(false, VideoFacts(0, 0), AudioFacts(2), null).isEmpty())
    }

    // ── P61: the episode line ──

    @Test fun aStremioEpisodeReadsAsTheShowOverItsSeasonAndNumber() {
        val h = PlayerRules.episodeHeading("stremio:series:tt0944947:1:3", true, "3. Pilot", "Game of Thrones · Season 1", "3. Pilot")
        assertEquals(PlayerRules.EpisodeHeading("Game of Thrones", 1, 3, "Pilot"), h)
    }

    @Test fun anXtreamEpisodeReadsTheSameWayNotAsThreeDotPilot() {
        val h = PlayerRules.episodeHeading("http://host:8080/series/user/pass/12345.mkv", true, "3. Pilot", "Show · Season 2", "3. Pilot")
        assertEquals(PlayerRules.EpisodeHeading("Show", 2, 3, "Pilot"), h)
    }

    @Test fun tmdbAndAnimeIds() {
        assertEquals(1 to 4, PlayerRules.episodeNumbers("stremio:series:tmdb:1399:1:4", null, null))
        // kitsu:1234:5 has no season.
        assertEquals(null to 5, PlayerRules.episodeNumbers("stremio:series:kitsu:1234:5", null, null))
        val h = PlayerRules.episodeHeading("stremio:series:kitsu:1234:5", true, "5. The Fight", "Anime · Season 1", "x")
        assertEquals(PlayerRules.EpisodeHeading("Anime", null, 5, "The Fight"), h)
    }

    @Test fun filmsAndThingsThatArentEpisodesKeepTheirName() {
        // A film.
        assertNull(PlayerRules.episodeHeading("stremio:movie:tt0111161", false, "The Shawshank Redemption", "1994", "x"))
        assertNull(PlayerRules.episodeNumbers("stremio:movie:tt0111161", null, null))
        // A catch-up replay: queued as a film, its subtitle "From the start · BBC One".
        assertNull(PlayerRules.episodeHeading("http://h/timeshift/u/p/60/2026-10-27:20-00/1.ts", false, "News", "From the start · BBC One", "News"))
        // An episode with no show line, or no number in its name.
        assertNull(PlayerRules.episodeHeading("http://h/series/u/p/1.mkv", true, "3. Pilot", "Show", "x"))
        assertNull(PlayerRules.episodeHeading("http://h/series/u/p/1.mkv", true, "Pilot", "Show · Season 1", "x"))
    }

    @Test fun aBlankQueueTitleFallsBackToTheChannelName() {
        val h = PlayerRules.episodeHeading("stremio:series:tt1:2:7", true, "", "Show · Season 2", "7. The Long Night")
        assertEquals(PlayerRules.EpisodeHeading("Show", 2, 7, "The Long Night"), h)
        assertEquals("Pilot", PlayerRules.episodeTitle("1. Pilot"))
        assertEquals("Pilot", PlayerRules.episodeTitle("Pilot"))
    }

    // ── P62: "Resumed at 42:10 · Start over" ──

    private val resumed = ResumeStart(
        firstStart = true, handedStart = false, stored = true, resumeAtMs = 42 * 60_000L + 10_000L, carded = false, chosen = false,
    )

    @Test fun aTitleThatResumedByItselfOffersStartOver() {
        assertTrue(PlayerRules.offersStartOver(resumed))
    }

    @Test fun notForARetryASourceSwitchOrAHandedStart() {
        assertFalse(PlayerRules.offersStartOver(resumed.copy(firstStart = false)))
        assertFalse(PlayerRules.offersStartOver(resumed.copy(handedStart = true)))
    }

    @Test fun notWithoutASavedPointNorUnderAMinuteIn() {
        assertFalse(PlayerRules.offersStartOver(resumed.copy(stored = false)))
        assertFalse(PlayerRules.offersStartOver(resumed.copy(resumeAtMs = null)))
        assertFalse(PlayerRules.offersStartOver(resumed.copy(resumeAtMs = PlayerRules.START_OVER_FROM_MS - 1)))
        assertTrue(PlayerRules.offersStartOver(resumed.copy(resumeAtMs = PlayerRules.START_OVER_FROM_MS)))
    }

    @Test fun notWhenACardAlreadySaysItOrTheSourcesPanelCameFirst() {
        assertFalse(PlayerRules.offersStartOver(resumed.copy(carded = true)))
        assertFalse(PlayerRules.offersStartOver(resumed.copy(chosen = true)))
    }

    @Test fun theOfferedPillWaitsForAClearScreen() {
        assertTrue(PlayerRules.showsStartOver(pip = false, locked = false, errorClip = false, blocked = false))
        assertFalse(PlayerRules.showsStartOver(pip = true, locked = false, errorClip = false, blocked = false))
        assertFalse(PlayerRules.showsStartOver(pip = false, locked = true, errorClip = false, blocked = false))
        assertFalse(PlayerRules.showsStartOver(pip = false, locked = false, errorClip = true, blocked = false))
        assertFalse(PlayerRules.showsStartOver(pip = false, locked = false, errorClip = false, blocked = true))
        assertEquals(6_000L, PlayerRules.START_OVER_SHOWN_MS)
    }

    // ── P63: the loading cover's gate ──

    @Test fun stremioFilmsAndEpisodesGetTheCoverButNotItsTvChannels() {
        assertTrue(PlayerRules.wantsCover("stremio:movie:tt0111161", xtream = false, pageKind = null))
        assertTrue(PlayerRules.wantsCover("stremio:series:tt0944947:1:3", xtream = false, pageKind = null))
        assertFalse(PlayerRules.wantsCover("stremio:tv:abc", xtream = false, pageKind = null))
        assertFalse(PlayerRules.wantsCover("stremio:channel:yt123", xtream = false, pageKind = null))
    }

    @Test fun anXtreamFilmAndAnXtreamEpisodeWithTheirPagesGetTheCover() {
        assertTrue(PlayerRules.wantsCover("http://h:80/movie/u/p/101.mp4", xtream = true, pageKind = Kind.MOVIE))
        assertTrue(PlayerRules.wantsCover("http://h:80/series/u/p/202.mkv", xtream = true, pageKind = Kind.SERIES))
    }

    @Test fun catchUpAndGuideReplaysNeverGetAChannelLogoAsTheirCover() {
        // "From the start" and a guide replay: queued as films, with no page of their own.
        assertFalse(PlayerRules.wantsCover("http://h:80/timeshift/u/p/60/2026-10-27:20-00/7.ts", xtream = true, pageKind = null))
        assertFalse(PlayerRules.wantsCover("http://h:80/streaming/timeshift.php?stream=7&start=2026-10-27:19-00", xtream = true, pageKind = null))
        assertFalse(PlayerRules.wantsCover("http://h:80/live/u/p/7.ts", xtream = true, pageKind = Kind.LIVE))
        // An M3U playlist's film: no Xtream info to take its art from.
        assertFalse(PlayerRules.wantsCover("http://cdn/film.mp4", xtream = false, pageKind = Kind.MOVIE))
    }

    // ── P64: Open in ──

    @Test fun onlyALinkAnotherAppCanFetchGoesOut() {
        assertTrue(PlayerRules.opensExternally("https://debrid.example/dl/film.mkv", torrent = false, drm = false))
        assertTrue(PlayerRules.opensExternally("content://com.android.externalstorage.documents/document/1", torrent = false, drm = false))
        // A torrent's link is Lumora's own server on the phone: it stops when Lumora goes to the background.
        assertFalse(PlayerRules.opensExternally("http://127.0.0.1:11470/abc/0", torrent = true, drm = false))
        assertFalse(PlayerRules.opensExternally("https://cdn/live.mpd", torrent = false, drm = true))
        assertFalse(PlayerRules.opensExternally("stremio:movie:tt1", torrent = false, drm = false))
        assertFalse(PlayerRules.opensExternally("magnet:?xt=urn:btih:abc", torrent = false, drm = false))
        assertFalse(PlayerRules.opensExternally("/storage/emulated/0/Android/data/x/film.mkv", torrent = false, drm = false))
        assertFalse(PlayerRules.opensExternally("file:///data/user/0/x/film.mkv", torrent = false, drm = false))
        assertFalse(PlayerRules.opensExternally(null, torrent = false, drm = false))
        assertFalse(PlayerRules.opensExternally("  ", torrent = false, drm = false))
    }

    @Test fun theStreamsOwnHeadersGoAlongAsMxPlayersPairs() {
        val h = PlayerRules.externalHeaders(
            userAgent = "Lumora/1.0", referrer = "https://site.example/",
            headers = "Origin: https://site.example\nUser-Agent: Other/2\nreferer: https://elsewhere/",
            fallbackUserAgent = "VLC/3",
        )
        assertArrayEquals(arrayOf("User-Agent", "Lumora/1.0", "Referer", "https://site.example/", "Origin", "https://site.example"), h)
    }

    @Test fun aUserAgentLineThenThePlaylistsAndNothingAtAll() {
        assertArrayEquals(
            arrayOf("User-Agent", "Other/2", "X-Token", "abc"),
            PlayerRules.externalHeaders(null, null, "X-Token: abc\nUser-Agent: Other/2\nnot a header", "VLC/3"),
        )
        assertArrayEquals(arrayOf("User-Agent", "VLC/3"), PlayerRules.externalHeaders(null, " ", null, "VLC/3"))
        assertEquals(0, PlayerRules.externalHeaders(null, null, null, null).size)
    }

    // ── P66: the channel list's search ──

    private val names = ChannelFilter.fold(
        listOf(
            "BBC One HD", // 0
            "Al Jazeera English", // 1
            "الجزيرة", // 2
            "Canal+ Sport", // 3
            "Spider-Man TV", // 4
            "beIN Sports 1", // 5
            "Sportsnet", // 6
            "Télé Québec", // 7
            "الأولى", // 8
        )
    )

    @Test fun aNameMatchesWhateverItsCaseOrAccents() {
        assertArrayEquals(intArrayOf(0), ChannelFilter.match(names, "bbc"))
        assertArrayEquals(intArrayOf(7), ChannelFilter.match(names, "tele quebec"))
        assertArrayEquals(intArrayOf(7), ChannelFilter.match(names, "TÉLÉ"))
    }

    @Test fun arabicLetterFormsFoldTogether() {
        // ة / ه and أ / ا.
        assertArrayEquals(intArrayOf(2), ChannelFilter.match(names, "الجزيره"))
        assertArrayEquals(intArrayOf(8), ChannelFilter.match(names, "الاولى"))
        assertArrayEquals(intArrayOf(8), ChannelFilter.match(names, "الاولي"))
    }

    @Test fun startsThenAWordThenAnywhereInListOrder() {
        // "Sportsnet" starts with it; "Canal+ Sport" and "beIN Sports 1" have a word that does.
        assertArrayEquals(intArrayOf(6, 3, 5), ChannelFilter.match(names, "sport"))
        assertArrayEquals(intArrayOf(1), ChannelFilter.match(names, "jazeera"))
    }

    @Test fun spacesAndHyphensDontMatter() {
        assertArrayEquals(intArrayOf(4), ChannelFilter.match(names, "spider man"))
        assertArrayEquals(intArrayOf(4), ChannelFilter.match(names, "spiderman"))
    }

    @Test fun aNumberIsThePlaceInTheListFirstThenNamesWithIt() {
        // 1 = the first row (BBC One), then the names with a 1 in them.
        assertArrayEquals(intArrayOf(0, 5), ChannelFilter.match(names, "1"))
        assertArrayEquals(intArrayOf(5), ChannelFilter.match(names, "6"))
        // Arabic-Indic digits are the same numbers.
        assertArrayEquals(intArrayOf(0, 5), ChannelFilter.match(names, "١"))
        // Past the end of the list: names only.
        assertArrayEquals(intArrayOf(), ChannelFilter.match(names, "42"))
    }

    @Test fun onlyPunctuationFindsNothing() {
        assertArrayEquals(intArrayOf(), ChannelFilter.match(names, "--"))
        assertArrayEquals(intArrayOf(), ChannelFilter.match(names, ""))
        assertArrayEquals(intArrayOf(), ChannelFilter.match(ChannelFilter.fold(emptyList()), "bbc"))
    }

    @Test fun aLongListIsSearchedInOnePass() {
        val big = ChannelFilter.fold(List(10_000) { "Channel $it" })
        val found = ChannelFilter.match(big, "9999")
        // Place 9999 first, then the one named "Channel 9999".
        assertEquals(9998, found.first())
        assertTrue(9999 in found)
    }

    // ── R1-03: a doze's save never ticks ──

    @Test fun aDozeSavesItsPlaceButNeverAsFinished() {
        val dur = 45 * 60_000L
        val saved = PlayerRules.savedPosition(dur - 5_000L, dur, dozing = true)
        assertTrue(saved < dur * 0.9)
        assertEquals((dur * PlayerRules.DOZE_SAVE_CAP).toLong(), saved)
        // Earlier than the cap: kept as it is.
        assertEquals(10 * 60_000L, PlayerRules.savedPosition(10 * 60_000L, dur, dozing = true))
        // Awake: the real place, even at the very end.
        assertEquals(dur - 5_000L, PlayerRules.savedPosition(dur - 5_000L, dur, dozing = false))
        // Length unknown: nothing to cap against.
        assertEquals(123L, PlayerRules.savedPosition(123L, 0L, dozing = true))
    }

    @Test fun thePlaceIsKeptOnTheWayOnlyInTheMiddle() {
        val dur = 100 * 60_000L
        assertTrue(PlayerRules.keepsPlace(40 * 60_000L, dur, null))
        assertFalse("barely started", PlayerRules.keepsPlace(29_000, dur, null))
        assertFalse("nearly over: leaving says so", PlayerRules.keepsPlace(90 * 60_000L, dur, null))
        assertFalse("its credits", PlayerRules.keepsPlace(85 * 60_000L, dur, 84 * 60_000L))
        assertFalse("no length", PlayerRules.keepsPlace(40 * 60_000L, 0, null))
    }

    @Test fun namelessTracksAreCountedDownTheList() {
        val names = listOf(null to null, "" to "", null to "Hindi", "Commentary" to "English", null to null)
            .mapIndexed { n, (label, language) -> PlayerRules.trackName(label, language, n) { "Track $it" } }
        assertEquals(listOf("Track 1", "Track 2", "Hindi", "Commentary", "Track 5"), names)
    }

    @Test fun startedAgainOnlyWhenEnoughIsLoadedAndNotForEver() {
        assertTrue(PlayerRules.stuckLoaded(12_000, 0))
        assertFalse("a slow source or torrent is waited for", PlayerRules.stuckLoaded(2_000, 0))
        assertFalse(PlayerRules.stuckLoaded(60_000, PlayerRules.STUCK_TRIES))
    }
}
