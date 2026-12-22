package com.fahadali.lumora.ui.m3e.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fahadali.lumora.ui.cine.LumoraFonts

/**
 * A streaming service's mark (2026-12-22, the owner: "little icons ... for differentiation"): its letters on a tile of
 * its colour, beside its rows, its titles' hero cards and its switch. Drawn by us on purpose: the services' own logos
 * are their trademarks and Lumora has nothing to do with them (the README's disclaimer). The name is always said next to
 * it, so it is nothing to TalkBack.
 */
object ServiceMarks {
    class Mark(val letters: String, val tile: Color, val ink: Color = Color.White)

    /** By the service's code (StreamingServices.ALL). */
    val ALL: Map<String, Mark> = mapOf(
        "nfx" to Mark("N", Color(0xFFC11119)),
        "amp" to Mark("P", Color(0xFF0F6FC5)),
        "dnp" to Mark("D+", Color(0xFF14328C)),
        "atp" to Mark("tv", Color(0xFF2B2B2E)),
        "hbm" to Mark("H", Color(0xFF6B2FB8)),
        "hlu" to Mark("H", Color(0xFF1CE783), Color(0xFF06331C)),
        "pmp" to Mark("P+", Color(0xFF0B5CE0)),
        "pcp" to Mark("P", Color(0xFFF2C230), Color(0xFF2E2300)),
        "cru" to Mark("C", Color(0xFFF47521), Color(0xFF2F1300)),
        "jhs" to Mark("J", Color(0xFF9A1E6B)),
        "zee" to Mark("Z5", Color(0xFF7A2BC0)),
        "sonyliv" to Mark("S", Color(0xFF2F3B8F)),
        "sha" to Mark("S", Color(0xFF17705F)),
    )
}

@Composable
fun ServiceMark(code: String, size: Dp, modifier: Modifier = Modifier) {
    val mark = ServiceMarks.ALL[code] ?: return
    // A mark, not text to read: it keeps its size whatever the font scale.
    val sp = with(LocalDensity.current) { (size * if (mark.letters.length > 1) 0.46f else 0.6f).toSp() }
    Box(
        modifier.size(size).background(mark.tile, RoundedCornerShape(size * 0.28f)).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(mark.letters, color = mark.ink, style = TextStyle(fontFamily = LumoraFonts.family, fontWeight = FontWeight.Bold, fontSize = sp, lineHeight = sp), maxLines = 1, softWrap = false)
    }
}
