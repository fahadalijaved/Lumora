package com.fahadali.lumora.ui.cine

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.fahadali.lumora.R

/**
 * Lumora's bundled face (docs/M3E_MIGRATION.md "Type"): Roboto Flex at 400 / 500 / 600 / 700
 * (res/font/roboto_flex.xml), for Compose ([family]) and for the View text that is left
 * ([typeface]: CineType, the cine_styles appearances, avatar letters, channel initials). Never
 * Samsung's One UI Sans.
 *
 * A Typeface from res/font needs a Context, and some callers have none (a drawable's draw, an
 * object's field): [init] is called with the first one that comes (every activity's create via
 * FocusRing.install, LumoraTheme, CineType.apply, ChannelLogo); until then the system sans stands
 * in, and nothing caches the stand-in.
 */
object LumoraFonts {

    @Volatile
    private var base: Typeface? = null

    /** Loads the face once (cheap after the first call). Safe on any thread. */
    fun init(context: Context) {
        if (base != null) return
        val face = try {
            ResourcesCompat.getFont(context.applicationContext ?: context, R.font.roboto_flex)
        } catch (_: Exception) {
            null
        }
        if (face != null) base = face
    }

    /** The Roboto Flex family, or null before [init]. */
    fun baseOrNull(): Typeface? = base

    /**
     * Roboto Flex at [weight] (100..900; the nearest of the four it has), or the system sans at that
     * weight before [init]. API 26-27 have no weights: 600 and up is bold.
     */
    fun typeface(weight: Int): Typeface {
        val w = weight.coerceIn(1, 1000)
        val family = base ?: Typeface.SANS_SERIF
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(family, w, false)
        } else {
            Typeface.create(family, if (w >= 600) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** The same face for Compose: the M3 type scale (LumoraTheme) and any text style of a page. */
    val family: FontFamily = FontFamily(
        Font(R.font.roboto_flex_regular, FontWeight.Normal),
        Font(R.font.roboto_flex_medium, FontWeight.Medium),
        Font(R.font.roboto_flex_semibold, FontWeight.SemiBold),
        Font(R.font.roboto_flex_bold, FontWeight.Bold),
    )

    /**
     * The display face of headers and titles (docs/M3E_MIGRATION.md "Type"): [face]'s bundled OFL
     * statics (SemiBold and Bold; licences in assets/licenses), or Roboto Flex for
     * [HeaderFace.ROBOTO_FLEX]. Compose only: View text stays on [typeface]. Which face the app uses
     * is `LumoraHeaders.FACE` (ui/m3e/LumoraTheme.kt), nothing here.
     */
    fun headerFamily(face: HeaderFace): FontFamily = when (face) {
        HeaderFace.BRICOLAGE -> bricolage
        HeaderFace.UNBOUNDED -> unbounded
        HeaderFace.SYNE -> syne
        HeaderFace.GOOGLE_SANS_ROUNDED -> googleSansRounded
        HeaderFace.ROBOTO_FLEX -> family
    }

    /**
     * [face] as a View Typeface at [weight] (600 and up: Bold, else SemiBold; Roboto Flex: [typeface]),
     * for View code that must measure exactly what a header shows (LumoraHeaders.rowHeaderPaint: the
     * Home mood titles fitted to one line). Null when the font can't be read (the caller falls back).
     */
    fun headerTypeface(context: Context, face: HeaderFace, weight: Int): Typeface? {
        if (face == HeaderFace.ROBOTO_FLEX) {
            init(context)
            return typeface(weight)
        }
        val bold = weight >= 700
        val key = face.ordinal * 2 + if (bold) 1 else 0
        headerFaces[key]?.let { return it }
        val res = when (face) {
            HeaderFace.BRICOLAGE -> if (bold) R.font.bricolage_grotesque_bold else R.font.bricolage_grotesque_semibold
            HeaderFace.UNBOUNDED -> if (bold) R.font.unbounded_bold else R.font.unbounded_semibold
            HeaderFace.SYNE -> if (bold) R.font.syne_bold else R.font.syne_semibold
            HeaderFace.GOOGLE_SANS_ROUNDED -> if (bold) R.font.google_sans_rounded_bold else R.font.google_sans_rounded_semibold
            HeaderFace.ROBOTO_FLEX -> return typeface(weight)
        }
        val loaded = try {
            ResourcesCompat.getFont(context.applicationContext ?: context, res)
        } catch (_: Exception) {
            null
        } ?: return null
        headerFaces[key] = loaded
        return loaded
    }

    private val headerFaces = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()

    /** The face [family] is the header family of (the same instance [headerFamily] hands out), else null. */
    fun headerFaceOf(family: FontFamily?): HeaderFace? = when {
        family == null -> null
        family === bricolage -> HeaderFace.BRICOLAGE
        family === unbounded -> HeaderFace.UNBOUNDED
        family === syne -> HeaderFace.SYNE
        family === googleSansRounded -> HeaderFace.GOOGLE_SANS_ROUNDED
        family === this.family -> HeaderFace.ROBOTO_FLEX
        else -> null
    }

    // Static instances from google/fonts ofl/ (variable fonts pinned at wght 600 / 700; Bricolage at
    // opsz 36, wdth 100), subset to Latin (Basic, Latin-1, Extended-A/B) and punctuation. Glyphs they
    // lack (Arabic, CJK) fall back to the system face per character.
    private val bricolage = FontFamily(
        Font(R.font.bricolage_grotesque_semibold, FontWeight.SemiBold),
        Font(R.font.bricolage_grotesque_bold, FontWeight.Bold),
    )
    private val unbounded = FontFamily(
        Font(R.font.unbounded_semibold, FontWeight.SemiBold),
        Font(R.font.unbounded_bold, FontWeight.Bold),
    )
    private val syne = FontFamily(
        Font(R.font.syne_semibold, FontWeight.SemiBold),
        Font(R.font.syne_bold, FontWeight.Bold),
    )
    // Google Sans Flex (OFL, google/fonts ofl/googlesansflex) pinned at ROND 100 = the rounded Google
    // Sans of Google's own apps; opsz 24, wdth 100, wght 600 / 700. The owner's pick (2026-11-01).
    private val googleSansRounded = FontFamily(
        Font(R.font.google_sans_rounded_semibold, FontWeight.SemiBold),
        Font(R.font.google_sans_rounded_bold, FontWeight.Bold),
    )
}

/**
 * The header face candidates (all SIL OFL 1.1, bundled): Bricolage Grotesque, Unbounded, Syne, and
 * Roboto Flex (the body face, the baseline). The app's pick is `LumoraHeaders.FACE`.
 */
enum class HeaderFace { BRICOLAGE, UNBOUNDED, SYNE, GOOGLE_SANS_ROUNDED, ROBOTO_FLEX }
