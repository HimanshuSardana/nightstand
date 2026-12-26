# PDFBox references an optional JPEG2000 decoder that is not bundled.
-dontwarn com.gemalto.jp2.**

# PDFBox loads cmap/font resources by name at runtime.
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**

# Flexmark's EnumBitSet resolves enum constants reflectively from field names.
# R8 renames enum fields unless they are kept, which causes startup crashes
# with "No enum constant ..." in release builds.
-keep enum com.vladsch.flexmark.** { *; }
