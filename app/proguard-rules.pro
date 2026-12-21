# Faros keeps its data as plain JSON with org.json, no reflection needed.
-dontwarn org.osmdroid.**

# pdfbox-android: JPEG 2000 images are not needed (only text is read from the police bulletins)
-dontwarn com.gemalto.jp2.JP2Decoder
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
