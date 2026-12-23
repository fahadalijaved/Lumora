package com.fahadali.lumora.tv

import com.fahadali.lumora.tv.TvSpeech.Ask
import com.fahadali.lumora.tv.TvSpeech.Place
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What people say to a TV, in their own languages ([TvSpeech]). */
class TvSpeechTest {
    private fun check(ask: Ask, vararg said: String) = said.forEach { assertEquals("\"$it\"", ask, TvSpeech.parse(it)) }

    @Test
    fun aTitleIsPlayedInAnyWordOrder() {
        check(Ask.Play("john wick"), "Play John Wick", "I want to watch John Wick", "John Wick chalao", "john wick laga do", "Play John Wick on Lumora", "John Wick movie chala do", "شغل John Wick", "John Wick oynat", "quiero ver John Wick")
        check(Ask.Play("जॉन विक"), "जॉन विक चलाओ", "जॉन विक लगा दो", "जॉन विक फिल्म चला दो")
        check(Ask.Play("جان وک"), "جان وک چلاؤ", "جان وک لگا دو", "جان وک فلم لگاؤ")
        check(Ask.Play("مولا جٹ"), "مولا جٹ دیکھنی ہے")
    }

    @Test
    fun aBareTitleIsLookedFor() {
        check(Ask.Find("breaking bad"), "Breaking Bad", "search for Breaking Bad", "find breaking bad", "Breaking Bad dikhao", "Breaking Bad series")
        check(Ask.Find("शोले"), "शोले", "शोले दिखाओ", "शोले ढूंढो")
        check(Ask.Find("شعلے"), "شعلے", "شعلے دکھاؤ")
        check(Ask.Find("الجوكر"), "الجوكر", "ابحث عن الجوكر")
        check(Ask.Find("iron man"), "Iron Man film", "the movie Iron Man")
    }

    @Test
    fun titlesThatSoundLikeCommandsStayTitles() {
        // A genre word, a place word or a verb inside a longer name is part of the name.
        check(Ask.Find("horror express"), "Horror Express")
        check(Ask.Find("home alone"), "Home Alone")
        check(Ask.Find("war horse"), "War Horse")
        check(Ask.Play("home alone"), "play Home Alone")
        check(Ask.Find("the family man"), "The Family Man")
    }

    @Test
    fun genres() {
        check(Ask.Genre("Comedy", false), "comedy movies", "show me a good comedy movie", "funny movies", "koi achi si comedy film dikhao", "कॉमेडी फिल्में दिखाओ", "कोई मजेदार फिल्म दिखाओ", "کامیڈی فلمیں دکھاؤ", "کوئی مزاحیہ فلم لگاؤ", "افلام كوميدية")
        check(Ask.Genre("Horror", null), "horror", "डरावनी", "ڈراؤنی")
        check(Ask.Genre("Crime", true), "crime series", "crime shows dikhao", "کرائم سیریز دکھاؤ")
        check(Ask.Genre("Family", false), "movies for kids", "बच्चों की फिल्में", "بچوں کی فلمیں")
        check(Ask.Genre("Sci-Fi", false), "sci-fi movies", "science fiction films")
    }

    @Test
    fun someonesFilms() {
        check(Ask.Person("tom cruise", false), "Tom Cruise movies", "show me movies with Tom Cruise", "films starring Tom Cruise", "Tom Cruise ki filmein")
        check(Ask.Person("शाहरुख खान", false), "शाहरुख खान की फिल्में", "शाहरुख खान की फिल्में दिखाओ")
        check(Ask.Person("شاہ رخ خان", false), "شاہ رخ خان کی فلمیں", "شاہ رخ خان کی فلمیں دکھاؤ")
        check(Ask.Person("عادل امام", false), "افلام عادل امام")
    }

    @Test
    fun placesAndPicks() {
        check(Ask.Go(Place.LIVE), "live tv", "open live TV", "go to channels", "लाइव टीवी खोलो", "لائیو ٹی وی کھولو")
        check(Ask.Go(Place.IPTV), "switch to IPTV", "iptv kholo")
        check(Ask.Go(Place.SETTINGS), "settings", "open settings", "سیٹنگز کھولو")
        check(Ask.Go(Place.LIBRARY), "my list", "go to my library")
        check(Ask.Pick, "surprise me", "what should I watch", "kuch dikhao", "कुछ अच्छा दिखाओ", "کچھ دکھاؤ", "show me something good", "کچھ بھی چلا دو")
    }

    @Test
    fun channels() {
        check(Ask.Channel("geo news"), "Geo News channel", "channel Geo News", "Geo News channel lagao")
        check(Ask.Channel("जियो न्यूज"), "जियो न्यूज चैनल लगाओ")
        check(Ask.Channel("جیو نیوز"), "جیو نیوز چینل لگاؤ")
    }

    @Test
    fun nothingWasSaid() = check(Ask.Nothing, "", "  ", "?")

    @Test
    fun theRightResult() {
        assertEquals(1f, TvSpeech.alike("the dark knight", "The Dark Knight"), 0f)
        assertEquals(1f, TvSpeech.alike("spider man", "Spider-Man"), 0f)
        assertTrue(TvSpeech.alike("john wick", "John Wick: Chapter 4") in 0.7f..0.95f)
        assertTrue(TvSpeech.alike("john wick", "John Carter") < 0.6f)
    }

    @Test
    fun oneLanguageForAllOfThem() {
        assertEquals("en-IN", TvVoice.main(listOf("en-US", "hi-IN", "ur-PK")))
        assertEquals("en-US", TvVoice.main(listOf("en-US", "de-DE")))
        assertEquals("ur-PK", TvVoice.main(listOf("ur-PK", "en-US")))
    }
}
