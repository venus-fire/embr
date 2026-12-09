# Ember keeps its own code only. Nothing here obfuscates third-party trackers
# because none are bundled.
-keep class dev.venus.ember.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
