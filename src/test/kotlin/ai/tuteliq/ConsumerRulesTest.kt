package ai.tuteliq

import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The built jar ships the R8 rules an Android app that minifies needs for this SDK's dependencies. */
class ConsumerRulesTest {

    private val rules = listOf("-dontwarn java.lang.management.**", "-dontwarn org.slf4j.impl.StaticLoggerBinder")

    @Test
    fun `the jar ships the consumer rules where R8 reads them`() {
        val path = assertNotNull(System.getProperty("tuteliq.jar"), "run through Gradle, which builds the jar first")
        ZipFile(path).use { jar ->
            for (entry in listOf("META-INF/proguard/tuteliq.pro", "META-INF/com.android.tools/r8/tuteliq.pro")) {
                val file = assertNotNull(jar.getEntry(entry), "$entry is missing from the jar")
                val lines = jar.getInputStream(file).bufferedReader().readLines().map(String::trim)
                for (rule in rules) assertTrue(rule in lines, "$entry lacks $rule")
            }
        }
    }
}
