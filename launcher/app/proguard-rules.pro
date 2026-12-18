# PureTV keep rules. The app is plain framework calls plus org.json, so R8
# needs almost nothing kept; these are belt-and-braces for the manifest-referenced
# components (kept automatically) and crash-log readability.
-keep class com.puretv.launcher.** { *; }

# android.util.Html is deprecated but present; silence the warnings it pulls in.
-dontwarn android.text.Html
