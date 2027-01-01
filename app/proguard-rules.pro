# AndroidX and Room provide consumer rules for their generated database code.
# Keep application model and database classes available to generated mappings.
-keep class com.example.expensetracker.data.** { *; }

