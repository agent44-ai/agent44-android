# agent44: kept for apps that minify with R8.
# The SDK parses JSON by hand (no reflection), so only its public API and its activities
# (named in the manifest) need to survive; R8 keeps those on its own. These rules cover
# OkHttp's optional platform classes, which aren't on Android.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
