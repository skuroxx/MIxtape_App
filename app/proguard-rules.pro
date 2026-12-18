# Mixtape Release R8 / ProGuard Rules
# Strictly preserves all streaming engines, audio decoders, JS ciphering, Media3, and serialization.

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

## 0. Explicit @Keep annotations
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

## 1. Media3 / ExoPlayer (Audio, DASH, HLS, Session, TrackSelector, OkHttp DataSource, AudioProcessors)
-keep class androidx.media3.** { *; }
-keep class * extends androidx.media3.common.audio.BaseAudioProcessor { *; }
-keep class * implements androidx.media3.common.audio.AudioProcessor { *; }
-dontwarn androidx.media3.**

## 2. InnerTubeX + QuackJS (JS signature & n-param deciphering)
-keep class com.metrolist.innertubex.** { *; }
-keep class com.metrolist.quackjs.** { *; }
-keep class com.koushikdutta.quack.** { *; }
-dontwarn com.metrolist.**
-dontwarn com.koushikdutta.**

## 3. Vendored :innertune InnerTube client & models
-keep class com.zionhuang.innertube.** { *; }
-keep,includedescriptorclasses class com.zionhuang.innertube.**$$serializer { *; }
-keepclassmembers class com.zionhuang.innertube.** {
    *** Companion;
}
-keepclasseswithmembers class com.zionhuang.innertube.** {
    kotlinx.serialization.KSerializer serializer(...);
}

## 4. App InnerTube JSON Parsers, Canvas/Lyrics Models, Audio Selector, Stream Resolvers, Queue & Playlists
-keep class com.example.audio.** { *; }
-keep class com.example.data.innertube.** { *; }
-keep class com.example.data.plugin.** { *; }
-keep class com.example.data.music.** { *; }
-keep class com.example.data.model.** { *; }
-keep class com.example.data.playlist.** { *; }
-keep class com.example.data.search.** { *; }
-keep class com.example.canvas.** { *; }
-keep class com.example.lyrics.model.** { *; }
-keep class com.example.queue.** { *; }
-keep class com.example.player.** { *; }

## 5. Kotlinx Serialization (Navigation routes, Queue JSON, Playlists, InnerTube/InnerTune models)
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.metrolist.**$$serializer { *; }
-keepclasseswithmembers class com.metrolist.** {
    kotlinx.serialization.KSerializer serializer(...);
}

## 7. Discord Social SDK (v1.10+ local RPC & JNI native callbacks)
-keep class com.discord.socialsdk.** { *; }
-keep class com.discord.org.webrtc.** { *; }
-keep class org.webrtc.** { *; }
-keep class com.example.integrations.discord.** { *; }
-dontwarn com.discord.**
-dontwarn org.webrtc.**

## 6. Ktor + OkHttp + Room + Coroutines + Org.JSON
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn java.lang.invoke.**
-dontwarn org.slf4j.**

## Direct USB audio driver (JNI: native method names must survive R8)
-keep class com.decent.usbaudio.** { *; }

## PipePipeExtractor (same rules as SimpMusic androidApp/proguard-rules.pro)
-keep class dev.maxrave.pipepipe.extractor.timeago.patterns.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
