package com.fahadali.lumora.ui.main

import android.graphics.Path
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Anchor
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath

/**
 * What can stand on a profile's light ([AvatarDrawable]): Material Symbols, solid, as the tab icons are. The first twelve take the
 * places of the characters there were before (2026-12-23), so a profile keeps the one nearest to what it had: the robot is a
 * robot, the fox a flame, the astronaut a rocket. Never reorder: a profile is saved with its number.
 */
internal object ProfileSigns {
    /** The profile's first letter instead of a sign: what every profile starts with. */
    const val INITIAL = -1

    /** The light alone (a colour to choose). */
    const val NONE = -2

    private val ICONS: List<ImageVector> by lazy {
        with(Icons.Rounded) {
            listOf(
                TheaterComedy, SmartToy, Pets, LocalFireDepartment, AutoAwesome, NightsStay, RocketLaunch, Terrain, Headphones, Spa, Waves, Movie,
                Bolt, Favorite, Star, WbSunny, SportsEsports, MusicNote, Diamond, SportsSoccer, Anchor, LocalCafe,
            )
        }
    }

    const val COUNT = 22

    private val paths = arrayOfNulls<Path>(COUNT)

    /** Sign [i] on its own 24 x 24 grid. */
    fun path(i: Int): Path {
        val n = i.mod(COUNT)
        return paths[n] ?: Path().also { out ->
            fun walk(g: VectorGroup) {
                for (node in g) when (node) {
                    is VectorPath -> out.addPath(node.pathData.toPath().asAndroidPath().apply { if (node.pathFillType == PathFillType.EvenOdd) fillType = Path.FillType.EVEN_ODD })
                    is VectorGroup -> walk(node)
                }
            }
            walk(ICONS[n].root)
            paths[n] = out
        }
    }

    /** What stands for [name]: its first letter, or its first two marks where a letter needs them (an emoji). */
    fun initial(name: String?): String {
        val t = name.orEmpty().trim()
        if (t.isEmpty()) return "?"
        val it = java.text.BreakIterator.getCharacterInstance().apply { setText(t) }
        return t.substring(0, it.next().coerceIn(1, t.length)).uppercase()
    }
}
