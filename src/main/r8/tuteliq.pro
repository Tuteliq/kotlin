# Consumer R8 rules, shipped in the jar for Android apps that minify.
# The networking stack references these JVM classes; Android has none of them and never loads them.
-dontwarn java.lang.management.**
-dontwarn org.slf4j.impl.StaticLoggerBinder
