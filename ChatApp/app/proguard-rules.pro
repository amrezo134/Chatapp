# قواعد R8 للـ release build.
# مكتبة تشفير سيجنال (libsignal) بتتنادى من كود جافا ومكتباتها الأصلية بتتنادى بالاسم،
# فبنمنع R8 إنه يشيل كلاساتها أو يغيّر أسماءها.
-keep class org.signal.libsignal.** { *; }
-keepclassmembers class org.signal.libsignal.** { *; }
