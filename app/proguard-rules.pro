# Room and Compose ship their own consumer rules. We only need to keep the
# astronomical library's model classes (it uses plain fields, safe by default) and
# silence warnings about the optional desugaring we do not enable.
-keep class com.batoulapps.adhan.** { *; }
-dontwarn java.time.**
