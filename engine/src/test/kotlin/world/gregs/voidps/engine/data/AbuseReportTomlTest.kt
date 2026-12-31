package world.gregs.voidps.engine.data

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import world.gregs.config.Config
import world.gregs.voidps.engine.data.file.FileStorage
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AbuseReportTomlTest {

    private val report = AbuseReport(
        reporter = "reporter",
        reported = "accused",
        rule = 11,
        ruleName = "Advertising websites",
        mute = false,
        suggestion = "a \"quote\"\nand a \\ slash",
        time = 1234567890,
        evidence = listOf("2026-12-30T22:00:00Z public: accused: \"quoted\", \\ path\nnext"),
    )

    @Test
    fun `Both native report writers preserve escaped evidence on separate lines`(@TempDir directory: File) {
        val entries = report.evidence + listOf(
            "2026-12-30T22:00:01Z private: accused -> reporter: second entry",
            "2026-12-30T22:00:02Z public: reporter: third\tentry",
        )
        for ((name, storage) in storages(directory)) {
            storage.saveReport(report.copy(evidence = entries))
            val text = directory.resolve("$name/reports/1234567890-reporter.toml").readText()
            assertTrue(text.contains("""suggestion = "a \"quote\"\nand a \\ slash""""), text)
            assertEquals(
                """
                evidence = [
                    "2026-12-30T22:00:00Z public: accused: \"quoted\", \\ path\nnext",
                    "2026-12-30T22:00:01Z private: accused -> reporter: second entry",
                    "2026-12-30T22:00:02Z public: reporter: third\tentry"
                ]
                """.trimIndent(),
                text.substringAfter("\ntime = 1234567890\n").trimEnd(),
            )
        }
    }

    @Test
    fun `Empty evidence remains compact and plain evidence parses in original order`(@TempDir directory: File) {
        val entries = listOf("first, with comma", "second", "first, with comma")
        for ((name, storage) in storages(directory)) {
            val file = directory.resolve("$name/reports/1234567890-reporter.toml")
            storage.saveReport(report.copy(evidence = emptyList()))
            assertEquals("evidence = []", file.readText().lineSequence().last { it.isNotBlank() })

            storage.saveReport(report.copy(evidence = entries))
            val array = file.readText().substringAfter("\ntime = 1234567890\n")
            Config.stringReader(array) {
                assertEquals("evidence", key())
                assertEquals(entries, list())
            }
        }
    }

    private fun storages(directory: File) = listOf("primary" to FileStorage(directory.resolve("primary")), "fallback" to SafeStorage(directory.resolve("fallback")))
}
