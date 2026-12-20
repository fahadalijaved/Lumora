package com.fahadali.lumora.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipSegmentsTest {

    @Test fun readsAniSkipAnswers() {
        val body = """{"found":true,"results":[
            {"interval":{"startTime":1290.5,"endTime":1380.0},"skipType":"ed","skipId":"b","episodeLength":1420.1},
            {"interval":{"startTime":85.2,"endTime":175.0},"skipType":"op","skipId":"a","episodeLength":1420.1},
            {"interval":{"startTime":0,"endTime":40},"skipType":"recap","skipId":"c","episodeLength":1420.1}
        ],"message":"Successfully found skip times","statusCode":200}"""
        val s = SkipSegments.parse(body)
        assertEquals(listOf(SkipSegments.Type.RECAP, SkipSegments.Type.INTRO, SkipSegments.Type.CREDITS), s.map { it.type })
        assertEquals(85_200L, s[1].startMs)
        assertEquals(175_000L, s[1].endMs)
    }

    @Test fun nothingFoundIsNothing() {
        assertTrue(SkipSegments.parse("""{"found":false,"results":[],"message":"No skip times found","statusCode":404}""").isEmpty())
        assertTrue(SkipSegments.parse("not json").isEmpty())
    }

    // ── IntroDB (R1-03) ──

    @Test fun readsIntroDbForAnEpisode() {
        // Game of Thrones S1E1, as IntroDB answered it.
        val body = """{"imdb_id":"tt0944947","media_type":"tv","is_movie":false,"season":1,"episode":1,
            "intro":{"start_sec":437,"end_sec":531,"start_ms":437000,"end_ms":531000,"confidence":1,"submission_count":2},
            "recap":{"start_sec":0,"end_sec":58.5,"start_ms":0,"end_ms":58500,"confidence":1,"submission_count":1},
            "outro":{"start_sec":3631.5,"end_sec":3699.5,"start_ms":3631500,"end_ms":3699500,"confidence":1,"submission_count":2},
            "post_credits":null,"no_intro":false,"no_recap":true,"no_outro":false}"""
        val s = SkipSegments.parseIntroDb(body, movie = false)!!
        assertEquals(listOf(SkipSegments.Type.RECAP, SkipSegments.Type.INTRO, SkipSegments.Type.CREDITS), s.map { it.type })
        assertEquals(SkipSegments.Segment(SkipSegments.Type.INTRO, 437_000L, 531_000L), s[1])
        assertEquals(SkipSegments.Segment(SkipSegments.Type.CREDITS, 3_631_500L, 3_699_500L), s[2])
    }

    @Test fun aFilmKeepsOnlyItsCreditsAndTheSceneAfterThem() {
        // A film's intro times are junk (Batman Begins came back with an "intro" in its credits).
        val body = """{"imdb_id":"tt0372784","media_type":"movie","is_movie":true,"season":0,"episode":0,
            "intro":{"start_ms":7512000,"end_ms":7545000,"start_sec":7512,"end_sec":7545,"confidence":1,"submission_count":1},
            "recap":null,
            "outro":{"start_ms":7038000,"end_ms":7540000,"start_sec":7038,"end_sec":7540,"confidence":1,"submission_count":1},
            "post_credits":{"start_ms":7540000,"end_ms":7580000,"start_sec":7540,"end_sec":7580,"confidence":1,"submission_count":1}}"""
        val s = SkipSegments.parseIntroDb(body, movie = true)!!
        assertEquals(
            listOf(
                SkipSegments.Segment(SkipSegments.Type.CREDITS, 7_038_000L, 7_540_000L),
                SkipSegments.Segment(SkipSegments.Type.POST_CREDITS, 7_540_000L, 7_580_000L),
            ),
            s,
        )
    }

    @Test fun anAllNullAnswerIsAnswerWithNothingInIt() {
        val body = """{"imdb_id":"tt9999999","media_type":"tv","is_movie":false,"season":1,"episode":1,
            "intro":null,"recap":null,"outro":null,"post_credits":null,"no_intro":false,"no_recap":false,"no_outro":false}"""
        // Empty (a real answer, kept for a day), not null (no answer, asked again).
        assertEquals(emptyList<SkipSegments.Segment>(), SkipSegments.parseIntroDb(body, movie = false))
        assertNull(SkipSegments.parseIntroDb("<html>Bad gateway</html>", movie = false))
    }

    @Test fun introDbIsAskedForImdbEpisodesAndFilmsOnly() {
        assertEquals("https://api.introdb.app/segments?imdb_id=tt0944947&season=1&episode=1", SkipSegments.introDbUrl("tt0944947:1:1", movie = false))
        assertEquals("https://api.introdb.app/segments?imdb_id=tt0372784&is_movie=true", SkipSegments.introDbUrl("tt0372784", movie = true))
        // Specials (season 0), anime ids and odd ids aren't IntroDB's.
        assertNull(SkipSegments.introDbUrl("tt0944947:0:3", movie = false))
        assertNull(SkipSegments.introDbUrl("kitsu:1234:5", movie = false))
        assertNull(SkipSegments.introDbUrl("tmdb:1399:1:1", movie = false))
        assertNull(SkipSegments.introDbUrl("tt0944947:1:1", movie = true))
    }

    @Test fun timesPastTheEndAreForAnotherCut() {
        val segments = listOf(
            SkipSegments.Segment(SkipSegments.Type.INTRO, 60_000L, 90_000L),
            SkipSegments.Segment(SkipSegments.Type.CREDITS, 1_200_000L, 1_301_500L),
            SkipSegments.Segment(SkipSegments.Type.POST_CREDITS, 1_310_000L, 1_330_000L),
        )
        assertEquals(
            listOf(
                SkipSegments.Segment(SkipSegments.Type.INTRO, 60_000L, 90_000L),
                // A moment over: ends with the video.
                SkipSegments.Segment(SkipSegments.Type.CREDITS, 1_200_000L, 1_300_000L),
            ),
            SkipSegments.fit(segments, 1_300_000L),
        )
        // Length not known: all of them.
        assertEquals(segments, SkipSegments.fit(segments, 0L))
    }
}
