package world.gregs.voidps.web.site

import world.gregs.voidps.engine.data.Settings
import java.io.File

/**
 * Optional locally supplied archival imagery. Only the known image files may be copied
 * into generated pages; no HTML, scripts, remote fetches or additional services.
 */
object ClassicArt {
    const val SETTING = "web.site.classic.art"

    val files = listOf(
        "head.jpg", "body.png", "play.jpg", "menu.png", "menu-buttons.png",
        "news.jpg", "news-tabs.png", "news-item.jpg", "feature.jpg", "features.jpg", "hot.jpg", "page-body.jpg", "page-head.png", "search.jpg",
    )

    fun configured(): File? = Settings.getOrNull(SETTING)?.takeIf { it.isNotBlank() }?.let(::File)

    fun validate(source: File) {
        require(source.isDirectory) { "Classic artwork folder not found: $source" }
        require(files.all { File(source, it).isFile }) { "Classic artwork folder is missing expected image files" }
    }

    fun copy(source: File, output: File) {
        validate(source)
        val target = File(output, "classic-art")
        target.mkdirs()
        for (name in files) {
            File(source, name).copyTo(File(target, name), overwrite = true)
        }
    }
}
