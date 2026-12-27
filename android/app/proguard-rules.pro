# Smaller without renaming anything
-dontobfuscate

# The pages call these by name
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
