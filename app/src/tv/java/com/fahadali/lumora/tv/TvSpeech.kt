package com.fahadali.lumora.tv

/**
 * What was said to the TV, understood (2026-12-23, the owner: "understands all the languages hindi, english, urdu ... the most
 * killer feature"). Speech becomes words in Google's recogniser ([TvVoice]); this reads what those words want: a title, a
 * person's films, a genre, a channel, a page. On the TV itself, no service asked, nothing sent.
 *
 * The verbs are known in the languages below, before the title (English, Arabic, Spanish...) or after it (Hindi, Urdu, Turkish:
 * "John Wick chalao"), in their own script and in Latin letters. In a language without verbs here everything is taken as the
 * title, which is what people mostly say anyway. Pure; TvSpeechTest.
 */
internal object TvSpeech {
    enum class Place { HOME, MOVIES, SERIES, LIVE, LIBRARY, SETTINGS, IPTV, STREMIO }

    sealed interface Ask {
        data class Go(val place: Place) : Ask
        /** Pick for me. */
        data object Pick : Ask
        /** [series]: series, films, or null when it wasn't said. [genre]: as Cinemeta names them. */
        data class Genre(val genre: String, val series: Boolean?) : Ask
        data class Person(val name: String, val series: Boolean?) : Ask
        data class Channel(val name: String) : Ask
        data class Play(val title: String) : Ask
        data class Find(val title: String) : Ask
        data object Nothing : Ask
    }

    private val PLAY = verbs(
        "play|watch|start|put on|i want to watch|i wanna watch|let's watch|lets watch|can you play|please play|" +
            "شغل|شغلي|شغل لي|ابي اشوف|ابغى اشوف|اريد مشاهدة|اريد ان اشاهد|عايز اشوف|" +
            "reproduce|reproducir|pon|quiero ver|mets|lance|joue|je veux regarder|spiele|spiel|starte|ich will|riproduci|metti|voglio vedere|" +
            "reproduzir|coloca|quero ver|assistir|включи|запусти|поставь|хочу посмотреть|putar|mainkan|speel|włącz",
        "chalao|chala do|chalado|chala de|lagao|laga do|lagado|laga de|play karo|play kar do|play kardo|dekhna hai|dekhni hai|dekhna he|" +
            "चलाओ|चला दो|चलाइए|लगाओ|लगा दो|लगाइए|प्ले करो|प्ले कर दो|देखना है|देखनी है|" +
            "چلاؤ|چلا دو|چلائیں|لگاؤ|لگا دو|لگائیں|پلے کرو|پلے کر دو|دیکھنا ہے|دیکھنی ہے|" +
            "oynat|izle|izlemek istiyorum|چلائو|پخش کن|দেখাও|চালাও",
    )
    private val FIND = verbs(
        "search for|search|find me|find|look for|show me|show|give me|i want|" +
            "ابحث عن|ابحث|دور على|دور|اعرض لي|اعرض|ورني|وريني|" +
            "busca|buscar|muestrame|muéstrame|cherche|recherche|montre-moi|montre moi|suche nach|suche|zeig mir|zeige mir|zeige|cerca|mostrami|" +
            "procura|procurar|mostra|найди|покажи|cari|tampilkan|zoek|szukaj|pokaż",
        "dhoondo|dhundo|dhoond do|search karo|search kar do|dikhao|dikha do|dikhado|dikhaiye|khojo|chahiye|" +
            "खोजो|खोजिए|ढूंढो|ढूँढो|ढूंढ दो|दिखाओ|दिखा दो|दिखाइए|सर्च करो|चाहिए|" +
            "ڈھونڈو|ڈھونڈ دو|دکھاؤ|دکھا دو|دکھائیں|سرچ کرو|تلاش کرو|چاہیے|" +
            "ara|bul|göster|جستجو کن|নিয়ে আসো",
    )
    private val OPEN = verbs(
        "open|go to|take me to|switch to|change to|افتح|روح|اذهب الى|abre|ir a|ouvre|va a|öffne|geh zu|apri|открой|перейди",
        "kholo|khol do|kholdo|par jao|pe jao|खोलो|खोल दो|पर जाओ|کھولو|کھول دو|پر جاؤ|aç|git",
    )

    private val PICK = words(
        "surprise me|pick something|pick something for me|pick for me|pick a movie|what should i watch|what to watch|something good|anything good|" +
            "kuch bhi|kuch acha|kuch accha|kuch|koi achi movie|कुछ|कुछ भी|कुछ अच्छा|کچھ|کچھ بھی|کچھ اچھا|فاجئني|اقترح لي|اقترح|شيء حلو|sorpréndeme|surprends-moi|überrasch mich|удиви меня|bir şey öner",
    )

    private val PLACES: Map<String, Place> = buildMap {
        fun put(p: Place, list: String) = words(list).forEach { put(it, p) }
        put(Place.HOME, "home|home page|home screen|होम|ہوم|الرئيسية|الصفحة الرئيسية|inicio|accueil|startseite|ana sayfa|главная")
        put(Place.MOVIES, "movies|films|the movies|filmein|filmen|filme|movie page|फिल्में|मूवीज|मूवीज़|فلمیں|موویز|افلام|الافلام|peliculas|películas|filmler|фильмы|filmes|film page")
        put(Place.SERIES, "series|shows|tv shows|web series|dramas|drame|dramay|सीरीज|सीरीज़|वेब सीरीज|सीरियल|ड्रामे|سیریز|ویب سیریز|ڈرامے|مسلسلات|المسلسلات|séries|serien|diziler|сериалы")
        put(Place.LIVE, "live tv|live|channels|tv channels|the channels|tv guide|guide|लाइव टीवी|लाइव|चैनल|चैनल्स|لائیو ٹی وی|لائیو|چینل|چینلز|القنوات|قنوات|البث المباشر|televisión en vivo|canales|canlı tv|kanallar|прямой эфир|каналы")
        put(Place.LIBRARY, "library|my library|my list|watchlist|my watchlist|लाइब्रेरी|मेरी लिस्ट|لائبریری|میری لسٹ|المكتبة|قائمتي|biblioteca|mi lista|bibliothèque|ma liste|bibliothek|meine liste|kütüphane|listem|библиотека")
        put(Place.SETTINGS, "settings|the settings|सेटिंग्स|सेटिंग|سیٹنگز|سیٹنگ|الاعدادات|ajustes|configuración|paramètres|réglages|einstellungen|ayarlar|настройки")
        put(Place.IPTV, "iptv|i p t v|आईपीटीवी|آئی پی ٹی وی")
        put(Place.STREMIO, "stremio|स्ट्रेमियो|اسٹریمیو")
    }

    private val GENRES: Map<String, String> = buildMap {
        fun put(name: String, list: String) = words(list).forEach { put(it, name) }
        put("Action", "action|एक्शन|ایکشن|اكشن|acción|aksiyon|боевик|боевики")
        put("Adventure", "adventure|एडवेंचर|ایڈونچر|مغامرات|مغامرة|aventura|aventure|abenteuer|macera|приключения")
        put("Animation", "animation|animated|cartoon|cartoons|कार्टून|एनिमेशन|एनिमेटेड|کارٹون|اینیمیشن|كرتون|انيميشن|animación|animazione|zeichentrick|çizgi film|мультфильм|мультфильмы")
        put("Biography", "biography|biopic|true story|बायोपिक|بائیوپک|سيرة ذاتية")
        put("Comedy", "comedy|comedies|funny|mazahiya|mazakiya|mazedar|कॉमेडी|कॉमिडी|मजेदार|मज़ेदार|کامیڈی|مزاحیہ|مزیدار|كوميدي|كوميديا|كوميدية|مضحك|مضحكة|comedia|comédie|komödie|komödien|commedia|comédia|komedi|комедия|комедии|комедию")
        put("Crime", "crime|gangster|क्राइम|کرائم|جريمة|جرائم|crimen|krimi|suç|криминал")
        put("Documentary", "documentary|documentaries|डॉक्यूमेंट्री|ڈاکومنٹری|دستاویزی|وثائقي|وثائقية|documental|documentaire|dokumentation|belgesel|документальный")
        put("Drama", "drama|ड्रामा|ڈرامہ|ڈراما|دراما|drame|dram|драма")
        put("Family", "family|kids|children|children's|for kids|bachon|bachon ki|bachon wali|फैमिली|बच्चों|बच्चों की|बच्चों वाली|فیملی|بچوں|بچوں کی|بچوں والی|عائلي|عائلية|اطفال|familia|famille|familie|aile|семейный")
        put("Fantasy", "fantasy|magic|फैंटेसी|فینٹسی|فانتازيا|خيال|fantasía|fantastique|fantastik|фэнтези")
        put("History", "history|historical|हिस्ट्री|ऐतिहासिक|تاریخی|تاريخي|تاريخية|historia|histoire|tarih|исторический")
        put("Horror", "horror|scary|darawni|darawani|dar wali|हॉरर|डरावनी|डरावना|भूतिया|ہارر|ڈراؤنی|ڈراؤنا|رعب|مرعب|مرعبة|terror|horreur|orrore|korku|ужасы|ужастик")
        put("Mystery", "mystery|मिस्ट्री|مسٹری|غموض|misterio|mystère|gizem|детектив")
        put("Romance", "romance|romantic|love story|love stories|रोमांटिक|रोमांस|लव स्टोरी|رومانٹک|رومانوی|رومینٹک|لو اسٹوری|رومانسي|رومانسية|romantico|romántica|romantique|romantisch|romantik|мелодрама")
        put("Sci-Fi", "sci fi|sci-fi|scifi|science fiction|साइंस फिक्शन|साई फाई|سائنس فکشن|خيال علمي|ciencia ficción|bilim kurgu|фантастика")
        put("Sport", "sport|sports|स्पोर्ट्स|سپورٹس|اسپورٹس|رياضة|رياضي|deportes|spor|спорт")
        put("Thriller", "thriller|thrillers|suspense|थ्रिलर|सस्पेंस|تھرلر|سسپنس|اثارة|تشويق|gerilim|триллер")
        put("War", "war|वॉर|युद्ध|جنگ|جنگی|حرب|حربي|guerra|guerre|krieg|savaş|военный")
        put("Western", "western|westerns|cowboy|वेस्टर्न|ویسٹرن|غرب")
    }

    private val FILM_WORDS = words("movie|movies|film|films|filmein|filmen|filme|picture|picturein|फिल्म|फ़िल्म|फिल्में|फ़िल्में|मूवी|मूवीज|मूवीज़|فلم|فلمیں|فلمز|مووی|موویز|فيلم|افلام|película|películas|peliculas|pelicula|filmler|filmi|фильм|фильмы|filmes|cinema")
    private val SERIES_WORDS = words("series|show|shows|tv show|tv shows|tv series|web series|serial|serials|dramas|dramay|drame|सीरीज|सीरीज़|वेब सीरीज|शो|सीरियल|ड्रामे|سیریز|ویب سیریز|شو|سیریل|ڈرامے|مسلسل|مسلسلات|serie|séries|serien|dizi|diziler|сериал|сериалы")
    private val CHANNEL_WORDS = words("channel|चैनल|چینل|قناة|canal|kanal|kanalı|chaîne|sender|канал")
    /** What says nothing about what is wanted. */
    private val SMALL = words("a|an|the|some|any|good|best|nice|new|please|pls|me|for|of|to|koi|achi|acchi|acha|accha|si|wali|vali|wala|ek|zara|mujhe|कोई|अच्छी|अच्छा|सी|वाली|वाला|एक|ज़रा|जरा|मुझे|प्लीज|प्लीज़|की|کوئی|اچھی|اچھا|سی|والی|والا|ایک|ذرا|مجھے|پلیز|کی|من فضلك|لو سمحت|una|un|une|eine|ein|uns|bir|какой-нибудь|какую-нибудь")

    private val OF_BEFORE = words("with|of|by|starring|featuring|from|mit|avec|con|com|لـ|مع|с")
    private val OF_AFTER = words("ki|ke|ka|की|के|का|کی|کے|کا")

    fun parse(heard: String): Ask {
        var t = clean(heard)
        listOf("ok lumora ", "okay lumora ", "hey lumora ", "lumora ").firstOrNull { t.startsWith(it) }?.let { t = t.removePrefix(it) }
        t = t.removeSuffix(" on lumora").removeSuffix(" in lumora").removeSuffix(" please").trim()
        if (t.isEmpty()) return Ask.Nothing
        if (t in PICK) return Ask.Pick

        val play = PLAY.strip(t)
        val find = if (play == null) FIND.strip(t) else null
        val open = if (play == null && find == null) OPEN.strip(t) else null
        val rest = (play ?: find ?: open ?: t).trim()
        // "Show me something", "kuch dikhao".
        if (rest.isEmpty()) return if (play != null || find != null) Ask.Pick else Ask.Nothing
        if (rest in PICK) return Ask.Pick
        if (play == null) PLACES[rest]?.let { return Ask.Go(it) }

        channel(rest)?.let { return it }
        genre(rest)?.let { return it }
        person(rest)?.let { return it }
        val title = title(rest)
        return if (play != null) Ask.Play(title) else Ask.Find(title)
    }

    /** "channel Geo News", "geo news channel". */
    private fun channel(t: String): Ask? {
        val w = t.split(' ')
        if (w.size < 2) return null
        return when {
            w.first() in CHANNEL_WORDS -> Ask.Channel(w.drop(1).joinToString(" "))
            w.last() in CHANNEL_WORDS -> Ask.Channel(w.dropLast(1).joinToString(" "))
            else -> null
        }
    }

    private fun kindOf(t: String): Boolean? = when {
        SERIES_WORDS.any { holds(t, it) } -> true
        FILM_WORDS.any { holds(t, it) } -> false
        else -> null
    }

    /** Nothing but a genre and small words ("a good comedy film", "koi achi si comedy film"). A bare genre counts too. */
    private fun genre(t: String): Ask? {
        val series = kindOf(t)
        var core = without(t, if (series == true) SERIES_WORDS else FILM_WORDS)
        // The longest wording first: "bachon ki", then "bachon".
        GENRES[core]?.let { return Ask.Genre(it, series) }
        core = without(core, SMALL)
        return GENRES[core]?.let { Ask.Genre(it, series) }
    }

    /** "Tom Cruise movies", "movies with Tom Cruise", "Shah Rukh Khan ki filmein", "شاہ رخ خان کی فلمیں". */
    private fun person(t: String): Ask? {
        val w = t.split(' ')
        val at = w.indexOfFirst { it in FILM_WORDS || it in SERIES_WORDS }
        if (at < 0 || w.size < 2) return null
        val series = kindOf(t)
        if (at == 0) {
            val after = w.drop(1)
            // Arabic says "films Adel Imam", the others need their "with" or "of".
            val name = if (after.first() in OF_BEFORE) after.drop(1) else if (arabic(w[0])) after else return null
            return name.takeIf { it.isNotEmpty() }?.let { Ask.Person(it.joinToString(" "), series) }
        }
        if (at != w.lastIndex) return null
        var name = w.take(at)
        val linked = name.last() in OF_AFTER
        if (linked) name = name.dropLast(1)
        name = name.dropWhile { it in SMALL }
        // "Iron Man film" is a title: one film of someone isn't asked for like this, several are.
        val many = w[at] in MANY
        return if (name.isNotEmpty() && (linked || many)) Ask.Person(name.joinToString(" "), series) else null
    }

    private val MANY = words("movies|films|filmein|filmen|picturein|फिल्में|फ़िल्में|मूवीज|मूवीज़|فلمیں|فلمز|موویز|افلام|películas|peliculas|filmler|фильмы|filmes|shows|tv shows|dramas|dramay|drame|ड्रामे|ڈرامے|مسلسلات|séries|serien|diziler|сериалы")

    /** The title without the "movie" people put after (or before) it. */
    private fun title(t: String): String {
        var w = t.split(' ')
        if (w.size > 1 && (w.last() in FILM_WORDS || w.last() in SERIES_WORDS)) w = w.dropLast(1)
        if (w.size > 1 && (w.first() in FILM_WORDS || w.first() in SERIES_WORDS) && w.first() !in MANY) w = w.drop(1)
        if (w.size > 2 && w[0] == "the" && (w[1] in FILM_WORDS || w[1] in SERIES_WORDS)) w = w.drop(2)
        return w.joinToString(" ")
    }

    private fun arabic(w: String) = w.any { it in '؀'..'ۿ' }

    private fun holds(t: String, w: String) = t == w || t.startsWith("$w ") || t.endsWith(" $w") || t.contains(" $w ")

    private fun without(t: String, drop: Set<String>): String = t.split(' ').filter { it !in drop }.joinToString(" ")

    /** Lower case, one space between words, no punctuation, no Arabic vowel marks, one form of each Arabic letter. */
    fun clean(s: String): String = buildString {
        for (c in s.lowercase()) when {
            c == 'ـ' || c in 'ً'..'ٟ' -> Unit
            c == 'أ' || c == 'إ' -> append('ا')
            c == '’' || c == '`' -> append('\'')
            c == '-' || c == '\'' -> append(c)
            c.isLetterOrDigit() || Character.getType(c) == Character.NON_SPACING_MARK.toInt() || Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt() || c == '‍' || c == '‌' -> append(c)
            else -> append(' ')
        }
    }.replace(Regex(" +"), " ").trim()

    private fun words(list: String): Set<String> = list.split('|').map(::clean).filter { it.isNotEmpty() }.toSet()

    private class Verbs(val before: List<String>, val after: List<String>) {
        /** [t] without its verb, or null when it has none. The longest one counts ("search for" before "search"). */
        fun strip(t: String): String? {
            before.firstOrNull { t == it || t.startsWith("$it ") }?.let { return t.removePrefix(it).trim() }
            after.firstOrNull { t == it || t.endsWith(" $it") }?.let { return t.removeSuffix(it).trim() }
            return null
        }
    }

    private fun verbs(before: String, after: String) = Verbs(words(before).sortedByDescending { it.length }, words(after).sortedByDescending { it.length })

    // ── Is this result the one that was meant? ──

    /** 1: the same name; 0: nothing in common. Small words, punctuation and "the" at the front don't count. */
    fun alike(said: String, name: String): Float {
        fun key(s: String) = clean(s).replace("'", "").replace('-', ' ').split(' ').filter { it.isNotEmpty() && it != "the" && it != "a" }
        val a = key(said)
        val b = key(name)
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b || a.joinToString("") == b.joinToString("")) return 1f
        val common = a.count { it in b }.toFloat()
        val share = 2f * common / (a.size + b.size)
        // "Dune part two" for "Dune: Part Two": said in full at the start of a longer name.
        return if (b.size > a.size && b.take(a.size) == a) maxOf(share, 0.8f) else share
    }
}
