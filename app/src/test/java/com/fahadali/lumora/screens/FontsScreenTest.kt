@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fahadali.lumora.screens

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fahadali.lumora.R
import com.fahadali.lumora.ui.cine.HeaderFace
import com.fahadali.lumora.ui.m3e.LumoraTheme
import com.fahadali.lumora.ui.m3e.LumoraTypography
import com.fahadali.lumora.ui.m3e.lumoraPage
import com.fahadali.lumora.ui.m3e.pageTitle
import com.fahadali.lumora.ui.m3e.rowHeader
import com.fahadali.lumora.ui.m3e.wordmark
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The header face candidates side by side (docs/M3E_MIGRATION.md "Type"): one specimen sheet per
 * face on the cover screen, dark, each built from the test-only `LumoraTypography(face)` (the app's
 * own pick, LumoraHeaders.FACE, is never edited here). Writes fonts_<face>.png to the screens folder
 * and, when the repo has one, to build-renders/ for the owner's pick.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = ScreensApp::class, qualifiers = Screens.COVER)
class FontsScreenTest {

    @Test fun bricolage() = sheet(HeaderFace.BRICOLAGE, "Bricolage Grotesque", "fonts_bricolage")

    @Test fun unbounded() = sheet(HeaderFace.UNBOUNDED, "Unbounded", "fonts_unbounded")

    @Test fun syne() = sheet(HeaderFace.SYNE, "Syne", "fonts_syne")

    @Test fun robotoFlex() = sheet(HeaderFace.ROBOTO_FLEX, "Roboto Flex (today, the baseline)", "fonts_roboto_flex")

    private fun sheet(face: HeaderFace, name: String, file: String) {
        Screens.watchdog(file, 180)
        val app = Screens.app()
        shadowOf(app.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                this.name = FontsHost::class.java.name
                packageName = app.packageName
                theme = R.style.Theme_Lumora
            },
        )
        FontsHost.face = face
        FontsHost.label = name
        val c = Robolectric.buildActivity(FontsHost::class.java).setup()
        try {
            Screens.settle(800)
            Screens.captureNow(c.get(), file)
            val png = File(Screens.out, "$file.png")
            File(System.getProperty("user.dir") ?: ".").parentFile?.let { File(it, "build-renders") }
                ?.takeIf { it.isDirectory }
                ?.let { png.copyTo(File(it, png.name), overwrite = true) }
        } finally {
            runCatching { c.pause().stop().destroy() }
            Screens.settle(200)
        }
    }
}

/** The specimen's host: one ComposeView with the sheet for [face]. */
class FontsHost : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Lumora)
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply { setContent { FontSheet(face, label) } })
    }

    companion object {
        var face = HeaderFace.ROBOTO_FLEX
        var label = ""
    }
}

@Composable
private fun FontSheet(face: HeaderFace, label: String) {
    LumoraTheme {
        // The app's colours, this face's type: the scale the app would have with FACE = [face].
        MaterialExpressiveTheme(
            colorScheme = MaterialTheme.colorScheme,
            motionScheme = MaterialTheme.motionScheme,
            shapes = MaterialTheme.shapes,
            typography = LumoraTypography(face),
        ) {
            val cs = MaterialTheme.colorScheme
            val type = MaterialTheme.typography
            Column(
                Modifier.fillMaxSize().background(cs.lumoraPage).padding(top = 48.dp),
                verticalArrangement = Arrangement.Top,
            ) {
                val inset = Modifier.padding(horizontal = 16.dp)
                Text(label, style = type.labelLarge, color = cs.onSurfaceVariant, modifier = inset)
                Spacer(Modifier.height(16.dp))
                Text("LUMORA", style = type.wordmark, color = cs.onSurface, maxLines = 1, modifier = inset)
                Spacer(Modifier.height(20.dp))
                Text("Welcome to Lumora", style = type.displaySmall, color = cs.onSurface, maxLines = 2, modifier = inset)
                Spacer(Modifier.height(12.dp))
                Text("Who's watching?", style = type.displaySmall, color = cs.onSurface, maxLines = 2, modifier = inset)
                Spacer(Modifier.height(16.dp))
                Text("Downloads", style = type.pageTitle, color = cs.onSurface, maxLines = 1, modifier = inset)
                Spacer(Modifier.height(4.dp))
                // The kit's large bar title (LumoraTopAppBar: displaySmall SemiBold).
                Text("Library", style = type.displaySmall, color = cs.onSurface, maxLines = 1, modifier = inset)
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = cs.outlineVariant)
                Spacer(Modifier.height(8.dp))
                for (h in listOf("Continue watching", "Because you watched Dune", "More tense thriller series like Person of Interest")) {
                    // As Home's RowHeader: the title, then a See all chevron.
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            h,
                            style = type.rowHeader,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(12.dp).size(24.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Body stays Roboto Flex: a mind-bending heist through layered dreams, 2h 28m, 2010.",
                    style = type.bodyMedium,
                    color = cs.onSurfaceVariant,
                    modifier = inset,
                )
                Spacer(Modifier.height(8.dp))
                Text("Dialog title (headlineSmall)", style = type.headlineSmall, color = cs.onSurface, maxLines = 1, modifier = inset)
                Text("Settings item title (titleLarge stays Roboto Flex)", style = type.titleLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = inset)
            }
        }
    }
}
