package world.gregs.voidps.engine.data

/**
 * A player submitted report about another player breaking a rule
 * @param reporter Account name of the player filing the report
 * @param reported Display name of the accused player as submitted
 * @param rule Identifier of the rule broken
 * @param ruleName Readable name of the rule broken
 * @param mute Whether a moderator requested the accused be muted
 * @param suggestion Additional text submitted with the report
 * @param time Epoch second timestamp the report was received
 * @param evidence Recent chat evidence witnessed by the reporter
 */
data class AbuseReport(
    val reporter: String,
    val reported: String,
    val rule: Int,
    val ruleName: String,
    val mute: Boolean,
    val suggestion: String,
    val time: Int,
    val evidence: List<String>,
)

/** Escape report strings for TOML basic string literals, without changing stored evidence. */
internal fun String.reportTomlText(): String = buildString {
    for (char in this@reportTomlText) {
        when (char) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\b' -> append("\\b")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\u000C' -> append("\\f")
            '\r' -> append("\\r")
            else -> if (char.code < 32 || char.code == 127) {
                append("\\u")
                append(char.code.toString(16).padStart(4, '0'))
            } else {
                append(char)
            }
        }
    }
}

/** Format report evidence as a readable TOML array, preserving each original entry. */
internal fun List<String>.reportTomlArray(): String {
    if (isEmpty()) {
        return "[]"
    }
    return joinToString(separator = ",\n", prefix = "[\n", postfix = "\n]") { "    \"${it.reportTomlText()}\"" }
}
