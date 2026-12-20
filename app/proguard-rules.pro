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

# Media3's FFmpeg audio decoder (Jellyfin build): JNI on both sides, keep it whole.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
