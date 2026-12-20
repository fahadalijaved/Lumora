package com.fahadali.lumora.work

import com.fahadali.lumora.ui.lumen.ArtPalette

/**
 * How Lumora's notifications look (docs/M3E_MIGRATION.md): app-owned Material Symbols Rounded
 * small icons (res/drawable/ic_notify_*: monochrome, 24dp) and one neutral colour for the icon's
 * circle and the header, Lumora's graphite ([ArtPalette.NEUTRAL_SEED]), never One UI blue.
 */
object NotificationLook {
    /** The notification colour (NotificationCompat.Builder.setColor). */
    const val COLOR: Int = ArtPalette.NEUTRAL_SEED
}
