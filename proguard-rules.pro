# The framework loads the entry point by the name in META-INF/xposed/java_init.list,
# and the module's own classes are addressed by name in tests and from XML callbacks.
-keep class com.jy.notewatermark.Main { *; }
-keep class com.jy.notewatermark.** { *; }
-dontobfuscate
# Keep line-number context for crash logs without bloating with local variable tables.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# The device checks read a surface's fill colour through the drawable's public getter.
-keepclassmembers class com.google.android.material.shape.MaterialShapeDrawable {
    public android.content.res.ColorStateList getFillColor();
}
