package com.fahadali.lumora.player.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastingTest {
    @Test fun dtsIsRisky() = assertEquals("DTS", Casting.audioRisk("Reacher.S01E01.1080p.BluRay.REMUX.AVC.DTS-HD.MA.5.1-NOGRP.mkv"))
    @Test fun trueHdIsRisky() = assertEquals("TrueHD", Casting.audioRisk("Movie.2160p.UHD.BluRay.TrueHD.7.1.Atmos-X"))
    @Test fun ddpIsRisky() = assertEquals("Dolby Digital Plus", Casting.audioRisk("Show.S01E02.1080p.AMZN.WEB-DL.DDP5.1.H.264-FLUX"))
    @Test fun ac3IsRisky() = assertEquals("Dolby Digital", Casting.audioRisk("Old.Movie.720p.BluRay.x264.AC3-GRP"))
    @Test fun aacIsFine() = assertNull(Casting.audioRisk("Playdate.2025.1080p.WEBRip.x264.AAC5.1-YTS"))
    @Test fun unknownIsNotFlagged() = assertNull(Casting.audioRisk("Some.Movie.1080p.WEB-DL.mkv"))
    @Test fun safeNeedsAac() {
        assertTrue(Casting.audioSafe("Movie.1080p.WEBRip.AAC2.0.x264"))
        assertFalse(Casting.audioSafe("Movie.1080p.WEB-DL.DDP5.1"))
        assertFalse(Casting.audioSafe("Movie.1080p.WEB-DL"))
    }
    @Test fun localAndHeaderSourcesCantCast() {
        assertFalse(Casting.canCast("http://127.0.0.1:8080/stream", false))
        assertFalse(Casting.canCast("https://cdn.example.com/a.m3u8", needsHeaders = true))
        assertTrue(Casting.canCast("https://cdn.example.com/a.mkv", false))
    }
}
