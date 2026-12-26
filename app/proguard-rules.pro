# ProGuard / R8 rules for Dawarich Car Tracker

-keep class com.mobulum.dawarichcartracker.data.** { *; }
-keep class com.mobulum.dawarichcartracker.tracking.** { *; }
-keep class com.mobulum.dawarichcartracker.network.** { *; }

# Kotlin coroutines
-dontwarn kotlinx.coroutines.**
