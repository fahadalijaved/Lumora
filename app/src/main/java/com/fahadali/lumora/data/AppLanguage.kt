package com.fahadali.lumora.data

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * The app's own language (Settings > Appearance > App language). Nothing picked = the phone's language,
 * and English where Lumora doesn't speak it. It is Android's per-app language: on Android 13 and newer the
 * phone's own Settings > Apps > Lumora > Language shows and changes the same choice; before that AppCompat
 * keeps it (AppLocalesMetadataHolderService in the manifest). The texts are res/values-<language>/strings.xml,
 * written by tools/i18n/strings.py; TranslationsTest holds this list to those folders.
 */
object AppLanguage {
    /** [tag] is the language tag, [name] the language in its own words: people look for their own. */
    data class Language(val tag: String, val name: String)

    val ALL = listOf(
        Language("en", "English"),
        Language("ar", "العربية"),
        Language("bn", "বাংলা"),
        Language("de", "Deutsch"),
        Language("es", "Español"),
        Language("fr", "Français"),
        Language("hi", "हिन्दी"),
        Language("id", "Bahasa Indonesia"),
        Language("it", "Italiano"),
        Language("ko", "한국어"),
        Language("ms", "Bahasa Melayu"),
        Language("nl", "Nederlands"),
        Language("pl", "Polski"),
        Language("pt-BR", "Português (Brasil)"),
        Language("ro", "Română"),
        Language("ru", "Русский"),
        Language("sv", "Svenska"),
        Language("tr", "Türkçe"),
        Language("ur", "اردو"),
        Language("zh-CN", "简体中文"),
    )

    /** The picked language, null for the phone's. */
    fun current(): Language? = AppCompatDelegate.getApplicationLocales()[0]?.let(::of)

    /** The entry [locale] stands for ("in" and "id" are one language; "zh-Hans-CN" is "zh-CN"), null if there is none. */
    fun of(locale: Locale): Language? {
        val wanted = Locale.forLanguageTag(locale.toLanguageTag()).language
        return ALL.firstOrNull { Locale.forLanguageTag(it.tag).language == wanted }
    }

    /** Null goes back to the phone's language. The open screens are made again in the new one. */
    fun set(language: Language?) {
        AppCompatDelegate.setApplicationLocales(
            if (language == null) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(withDigits(language.tag)),
        )
    }

    /**
     * Arabic and Bengali count with 0-9 here: ratings, sizes, "1080p" and "4K" come that way from everywhere, and one
     * line said "٢٧" beside "900 MB". (On "Same as the phone" the phone's own choice of digits stays.)
     */
    internal fun withDigits(tag: String): String = if (tag == "ar" || tag == "bn") "$tag-u-nu-latn" else tag

    /** The language's name in the app's language ("German"), for the line under its own name. */
    fun translated(language: Language): String =
        Locale.forLanguageTag(language.tag).let { it.getDisplayName(Locale.getDefault()) }.replaceFirstChar { it.uppercase() }
}
