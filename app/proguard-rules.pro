# Room, Media3, OkHttp and Coil ship their own consumer rules.
# Add app-specific keep rules here.

# Gson reads and writes the app's models by FIELD NAME (addon lists, downloads, stream memory,
# watch history, Xtream / Stremio / Trakt JSON...), and creates them by reflection. R8 (full mode)
# would rename the fields (stored JSON written under new names, unreadable by any other build) and
# treat classes only Gson creates as never instantiated. Keep the app's own fields and constructors.
-keepclassmembers class com.fahadali.lumora.** { <fields>; <init>(...); }
-keep class com.fahadali.lumora.data.** { <fields>; <init>(...); }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
# Play a link's Recent links (PlayLinks.Saved, read by PlayLinksDialog): stored JSON, keyed by field name.
-keep class com.fahadali.lumora.ui.links.PlayLinks$Saved { <fields>; <init>(...); }

# libtorrent4j (torrent streaming) ships no R8 rules. Its native code calls back into Java
# (libtorrent_jni.SwigDirector_*: every torrent alert) and SWIG looks those methods up when the
# library loads: R8 removed them as unused, and the first torrent stream crashed the app
# (2026-10-28, the first "fast" build: "playing anything is crashing"). Keep the whole binding.
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**

# QuickJS (plugins, quickjs-kt): its native library calls back into the binding classes by name
# (host functions, async bindings, errors). The library ships rules for the classes it knows of;
# the whole binding is kept as well, so an R8 change can never cost a plugin run (libtorrent4j's lesson).
-keep class com.dokar.quickjs.** { *; }
-dontwarn com.dokar.quickjs.**

# Media3's FFmpeg audio decoder (Jellyfin build): JNI on both sides, keep it whole.
-keep class androidx.media3.decoder.ffmpeg.** { *; }

# The Chromecast options provider is named ONLY as a string in the manifest's meta-data
# (com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME). Nothing in the code
# references it, and no library keeps it, so R8 would rename or remove it and casting would be
# dead in a release build while it worked in every debug one. Keep it whole, under its own name.
-keep class com.fahadali.lumora.player.cast.CastOptionsProvider { *; }

# WorkManager instantiates a worker from the class name it wrote into its database when the work
# was scheduled. androidx.work's own rules -keepnames every ListenableWorker, which is what makes
# a name survive an update; this states the app's own workers so a rule change elsewhere can't
# quietly strand the playlist refresh, the expiry check or the episode reminders.
-keepnames class com.fahadali.lumora.work.** extends androidx.work.ListenableWorker
-keepnames class com.fahadali.lumora.ui.widget.** extends androidx.work.ListenableWorker

# libass-android: its native side calls these by name, and it reads two fields of Media3's MKV reader by theirs.
-keep class io.github.peerless2012.ass.** { *; }
-keepclassmembers class androidx.media3.extractor.mkv.MatroskaExtractor {
    androidx.media3.extractor.ExtractorOutput extractorOutput;
    androidx.media3.common.util.ParsableByteArray subtitleSample;
}
