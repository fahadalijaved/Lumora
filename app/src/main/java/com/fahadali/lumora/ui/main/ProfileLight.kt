package com.fahadali.lumora.ui.main

import android.graphics.BitmapFactory
import com.fahadali.lumora.data.stremio.StremioProfiles
import com.fahadali.lumora.ui.lumen.ArtPalette
import com.fahadali.lumora.ui.lumen.Oklch
import com.fahadali.lumora.ui.lumen.PaletteQuantizer
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The light a profile gives off (2026-12-23, the owner, of a teal profile on a brown page: "the profile bg doesn't really go with rest of
 * the glow"): the colour it was given, or its photo's own. "Who's watching?" and the picture's editor wear it: the page, the halo and
 * what lights up on them are one colour.
 */
object ProfileLight {
    /** A photo's colour, by its file and when that was written. */
    private val photos = ConcurrentHashMap<String, Int>()
    private val palettes = ConcurrentHashMap<Int, ArtPalette>()

    /** Reads a photo the first time (a thumbnail of it: a few ms). */
    fun palette(look: StremioProfiles.Look): ArtPalette = of(colour(look))

    private fun of(c: Int): ArtPalette = palettes.getOrPut(c) { ArtPalette.fromSeed("profile:" + Integer.toHexString(c), c) }

    /** [look] in the colour of its light: with a photo the rim round it was the colour chosen before, in another one's glow (a teal edge, an amber halo). */
    fun worn(look: StremioProfiles.Look): StremioProfiles.Look = look.copy(color = colour(look))

    /** What its halo is drawn in: the glow a card of this colour has. */
    fun halo(look: StremioProfiles.Look): Int = palette(look).page(true).glow

    /** The app's roles for a profile's plain colour. */
    fun roles(colour: Int) = of(colour).page(true)

    private fun colour(look: StremioProfiles.Look): Int {
        val file = look.photo?.let(::File)?.takeIf { it.isFile } ?: return look.color
        return photos.getOrPut(file.path + "|" + file.lastModified()) { ofPhoto(file) ?: look.color }
    }

    /** Null: it has none (black and white), or it can't be read. */
    private fun ofPhoto(file: File): Int? = try {
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })?.let { b ->
            val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
            PaletteQuantizer.pick(PaletteQuantizer.quantize(px, b.width, b.height))?.takeIf { !it.neutral }?.let { Oklch.fromLab(it.vivid.lab) }
        }
    } catch (_: Exception) {
        null
    }
}
