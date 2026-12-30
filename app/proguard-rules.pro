# AndroidX and Room provide consumer rules for their generated database code.
# Keep application model and database classes available to generated mappings.
-keep class com.example.expensetracker.data.** { *; }

# ML Kit loads component registrars and their dependency types reflectively at startup.
-keep class com.google.mlkit.** { *; }
-keep interface com.google.mlkit.** { *; }
-keep class com.google.mlkit.common.internal.MlKitInitProvider { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
