package world.gregs.voidps.web.site

import world.gregs.voidps.engine.data.Settings
import java.io.File
import java.util.Properties

/** Presentation choice used only while generating static site pages. */
enum class SiteTheme(val setting: String) {
    MODERN("modern"),
    CLASSIC("classic"),
    ;

    companion object {
        const val SETTING = "web.site.theme"
        const val LOCAL_WORLD = "web.site.local.world"
        const val LOCAL_LOBBY = "web.site.local.lobby"
        const val LOCAL_NAME = "web.site.local.name"
        const val LOCAL_ADDRESS = "web.site.local.address"
        const val LOGIN_MODULUS = "security.game.modulus"
        const val JS5_MODULUS = "security.file.modulus"

        /** Only public hexadecimal moduli are allowed into static browser metadata. */
        fun publicModulus(value: String?): String? = value?.trim()?.takeIf {
            it.length in 128..1024 &&
                it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' } &&
                it.last().digitToInt(16) % 2 != 0
        }

        /** Only site presentation settings are read from the existing operator-local override. */
        fun localSettings(file: File): Map<String, String> {
            if (!file.isFile) return emptyMap()
            val props = Properties()
            try {
                file.inputStream().use { props.load(it) }
            } catch (ex: Exception) {
                System.err.println("Unable to read optional website settings; using defaults: ${ex.message}")
                return emptyMap()
            }
            return buildMap {
                props.getProperty(SETTING)?.trim()?.let { value ->
                    if (SiteTheme.entries.any { it.setting == value }) {
                        put(SETTING, value)
                    } else {
                        System.err.println("Unknown local website theme; using default.")
                    }
                }
                props.getProperty(ClassicArt.SETTING)?.trim()?.takeIf { it.isNotEmpty() }?.let { value ->
                    val folder = File(value)
                    if (folder.isDirectory && ClassicArt.files.all { File(folder, it).isFile }) {
                        put(ClassicArt.SETTING, value)
                    } else {
                        System.err.println("Optional classic artwork unavailable; using native artwork.")
                    }
                }
                props.getProperty(LOCAL_WORLD)?.trim()?.toBooleanStrictOrNull()?.let { put(LOCAL_WORLD, it.toString()) }
                props.getProperty(LOCAL_LOBBY)?.trim()?.toBooleanStrictOrNull()?.let { put(LOCAL_LOBBY, it.toString()) }
                props.getProperty("world.id")?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.let { put("world.id", it.toString()) }
                for (key in listOf(LOGIN_MODULUS, JS5_MODULUS)) {
                    publicModulus(props.getProperty(key))?.let { put(key, it) }
                }
                for (key in listOf(LOCAL_NAME, LOCAL_ADDRESS, SiteContent.SETTING)) {
                    props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }?.let { put(key, it) }
                }
            }
        }

        fun configured(): SiteTheme = parse(Settings[SETTING, "modern"])

        fun parse(value: String): SiteTheme = entries.firstOrNull { it.setting == value }
            ?: throw IllegalArgumentException("Unknown website theme: $value (modern or classic)")

        fun argument(args: Array<String>): SiteTheme? {
            require(args.all { it.startsWith("--theme=") || it.startsWith("--art=") }) {
                "Expected --theme=modern or --theme=classic, optionally --art=<folder>"
            }
            val themes = args.filter { it.startsWith("--theme=") }
            require(themes.size <= 1) { "Only one theme can be selected" }
            return themes.singleOrNull()?.substringAfter("=")?.let(::parse)
        }

        fun artArgument(args: Array<String>): String? {
            val art = args.filter { it.startsWith("--art=") }
            require(art.size <= 1) { "Only one artwork directory can be selected" }
            val path = art.singleOrNull()?.substringAfter("=")
            require(path == null || path.isNotBlank()) { "Artwork path cannot be blank" }
            return path
        }
    }
}
