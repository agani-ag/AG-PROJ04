# Keep any future @JavascriptInterface methods (WebView bridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ---- App data models (Gson (de)serialization) ----
-keep class com.agani.syncup.data.** { *; }
# Station files: AudioSync's replies and the saved recents / uploads, read with Gson.
-keep class com.agani.syncup.stationfiles.** { *; }
# Cloud (Cloudinary): the server's replies (CloudAccess, CloudCreds, CloudStats, …) read with Gson — many fields
# have no @SerializedName, so renaming them would break Cloud in release builds only.
-keep class com.agani.syncup.cloud.** { *; }
-keepattributes Signature, RuntimeVisibleAnnotations, AnnotationDefault, EnclosingMethod, InnerClasses

# ---- Gson ----
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.TypeAdapter
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers enum * { *; }

# ---- Retrofit / OkHttp (ship their own rules; these are safe extras) ----
-keepattributes Exceptions
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response

# ---- Media3 radio player (service is manifest-kept; keep our package + silence lib warnings) ----
-keep class com.agani.syncup.radio.** { *; }
-dontwarn androidx.media3.**

# ---- Tink / androidx.security-crypto (EncryptedSharedPreferences) ----
# Compile-only annotations not present at runtime — safe to ignore.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Chat with admin (code 16): Gson DTOs in the chat package (field names must survive R8).
-keep class com.agani.syncup.chat.** { *; }
# Pesu (anonymous chat): Gson reads its server answers into these classes.
-keep class com.agani.syncup.pesu.** { *; }
# Share over the internet (drops) and SyncUp Live's ticket: Gson DTOs whose field names must survive R8 —
# without these, Share codes and the whole live engine (chats, remote, Decide together) break in release only.
-keep class com.agani.syncup.devices.DropDto { *; }
-keep class com.agani.syncup.devices.Drop*Dto { *; }
-keep class com.agani.syncup.live.LiveTicketDto { *; }
# Talk calls: the server's answers about a call are read with Gson.
-keep class com.agani.syncup.calls.*Dto { *; }
# The WebRTC library (calls, straight-to-the-computer files): its native side looks these up by name. Without the second
# line the release app crashes at the first call, a debug build doesn't.
-keep class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; }
-dontwarn org.webrtc.**
# Named by JniZero.setJniClassLoader, which nothing calls; the library doesn't ship it, and R8 stops without this line.
-dontwarn org.jni_zero.JniZeroJni
# ---- People (Settings → People): its server answers are read with Gson — keep the DTOs whole. ----
-keep class com.agani.syncup.people.** { *; }
# Own Songs' play reports waiting to be sent (music/SongPlays.kt) are saved with Gson: field names must stay the same
# across releases, or an update would lose the plays heard offline.
-keep class com.agani.syncup.music.SongPlays$Kept { *; }
