# Media3 and Coil ship their own consumer rules.

# Весь код приложения оставляем как есть: в нём есть рефлексия к системным
# сервисам магнитол (FYT/SYU, Topway) и сериализация настроек по именам полей.
-keep class com.neondrive.player.** { *; }
-keepclassmembers class com.neondrive.player.** { *; }

# Рефлексия к внешним SDK/сервисам магнитол.
-keep class com.syu.** { *; }
-keep class com.tw.** { *; }
-dontwarn com.syu.**
-dontwarn com.tw.**

# Compose-инструментарию и рантайму правила не нужны, но сохраняем метаданные.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
