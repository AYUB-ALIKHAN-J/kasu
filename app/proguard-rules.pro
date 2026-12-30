# AndroidX and Room provide consumer rules for their generated database code.
# Keep application model and database classes available to generated mappings.
-keep class com.example.expensetracker.data.** { *; }

# ML Kit text recognition discovers implementation details reflectively at runtime.
-keep class com.google.mlkit.vision.text.** { *; }
-keep interface com.google.mlkit.vision.text.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep interface com.google.android.gms.internal.mlkit_vision_text_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
-keep interface com.google.android.gms.internal.mlkit_vision_text_bundled_common.** { *; }
