package world.gregs.voidps.engine.data

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.voidps.engine.data.file.FileStorage
import java.io.File
import kotlin.test.assertTrue

class AbuseReportTomlTest {

    @Test
    fun `Both native report writers escape quotes backslashes and line breaks`(@TempDir directory: File) {
        val report = AbuseReport(
            reporter = "reporter",
            reported = "accused",
            rule = 11,
            ruleName = "Advertising websites",
            mute = false,
            suggestion = "a \"quote\"\nand a \\ slash",
            time = 1234567890,
            evidence = listOf("public: accused: \"quoted\" \\ path\nnext"),
        )
        for ((name, storage) in listOf("primary" to FileStorage(directory.resolve("primary")), "fallback" to SafeStorage(directory.resolve("fallback")))) {
            storage.saveReport(report)
            val text = directory.resolve("$name/reports/1234567890-reporter.toml").readText()
            assertTrue(text.contains("""suggestion = "a \"quote\"\nand a \\ slash""""), text)
            assertTrue(text.contains("""evidence = ["public: accused: \"quoted\" \\ path\nnext"]"""), text)
        }
    }
}
