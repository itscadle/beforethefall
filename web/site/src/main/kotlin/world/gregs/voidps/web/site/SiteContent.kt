package world.gregs.voidps.web.site

import kotlinx.html.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import world.gregs.voidps.engine.data.Settings
import java.io.File
import java.net.URI

@Serializable
data class WebsiteSlide(val title: String, val description: String, val image: String, val link: String)

@Serializable
data class WebsitePost(
    val id: String,
    val title: String,
    val summary: String,
    val body: String = "",
    val date: String = "",
    val image: String? = null,
    val category: String = "news",
    val link: String? = null,
)

@Serializable
data class WebsiteTopic(val title: String, val link: String, val description: String = "", val image: String? = null)

@Serializable
data class WebsitePoll(val question: String, val choices: List<String>, val voteLink: String)

@Serializable
data class WebsiteContent(
    val name: String = "Void",
    val tagline: String = "An independent recreation of the 2011 era",
    val description: String? = null,
    val favicon: String? = null,
    val logo: String? = null,
    val links: Map<String, String> = emptyMap(),
    val slides: List<WebsiteSlide> = emptyList(),
    val posts: List<WebsitePost> = emptyList(),
    val topics: List<WebsiteTopic> = emptyList(),
    val poll: WebsitePoll? = null,
)

/** Operator-owned presentation data; read once by the static site generator, never by the game. */
object SiteContent {
    const val SETTING = "web.site.content.path"
    private val imageName = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}\\.(png|jpg|jpeg|gif|webp|ico)", RegexOption.IGNORE_CASE)
    private val postId = Regex("[a-z0-9][a-z0-9-]{0,63}")
    private var imageDirectory: File? = null
    var current = WebsiteContent()
        private set

    fun configure() = configure(Settings[SETTING, ""].takeIf { it.isNotBlank() }?.let(::File))

    internal fun configure(file: File?) {
        current = WebsiteContent()
        imageDirectory = null
        if (file == null) return
        try {
            current = load(file)
            imageDirectory = File(file.absoluteFile.parentFile, "images")
        } catch (ex: Exception) {
            System.err.println("Optional website content is unavailable; using stock content: ${ex.message}")
        }
    }

    fun load(file: File): WebsiteContent {
        require(file.isFile && file.length() <= 1_048_576) { "Invalid website content file" }
        return Json.decodeFromString<WebsiteContent>(file.readText()).also(::validate)
    }

    fun validate(content: WebsiteContent) {
        require(content.name.isNotBlank() && content.name.length <= 80)
        require(content.tagline.length <= 160)
        require(content.slides.size <= 10 && content.posts.size <= 100 && content.topics.size <= 5)
        require(content.posts.map { it.id }.distinct().size == content.posts.size)
        require(content.links.values.all(::safeLink))
        require(content.slides.all { it.title.isNotBlank() && it.title.length <= 120 && it.description.length <= 240 && safeLink(it.link) })
        require(content.posts.all { postId.matches(it.id) && it.title.isNotBlank() && it.title.length <= 160 && it.summary.length <= 600 && it.body.length <= 20000 && it.date.length <= 40 && it.category in listOf("news", "dev", "articles") && (it.link == null || safeLink(it.link)) })
        require(content.topics.all { it.title.isNotBlank() && it.title.length <= 120 && safeLink(it.link) })
        require(content.poll == null || (content.poll.question.isNotBlank() && content.poll.question.length <= 200 && content.poll.choices.size in 2..8 && content.poll.choices.all { it.isNotBlank() && it.length <= 100 } && safeLink(content.poll.voteLink)))
        require(images(content).all(imageName::matches)) { "Image references must be plain image filenames" }
    }

    fun safeLink(value: String): Boolean {
        if (value.isBlank() || value.any { it.isISOControl() || it == '\\' } || value.startsWith("//")) return false
        return try {
            val uri = URI(value)
            if (uri.isAbsolute) {
                uri.scheme in listOf("https", "http") && uri.host != null && uri.userInfo == null
            } else {
                uri.rawAuthority == null && uri.path != null && !uri.path.split('/').contains("..")
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun images(content: WebsiteContent): Set<String> = buildSet {
        content.favicon?.let(::add)
        content.logo?.let(::add)
        content.slides.forEach { add(it.image) }
        content.posts.forEach { it.image?.let(::add) }
        content.topics.forEach { it.image?.let(::add) }
    }

    private fun source(name: String): File? {
        if (!imageName.matches(name)) return null
        val dir = imageDirectory ?: return null
        val file = File(dir, name)
        return runCatching {
            file.takeIf {
                it.isFile && it.length() in 1..10_485_760 && it.canonicalFile.parentFile == dir.canonicalFile
            }
        }.getOrNull()
    }

    fun image(name: String?, fallback: String = ""): String = if (name != null && source(name) != null) "custom-content/$name" else fallback

    fun copyImages(output: File) {
        for (name in images(current)) {
            val file = source(name) ?: continue
            val target = File(output, "custom-content/$name")
            try {
                target.parentFile.mkdirs()
                file.copyTo(target, overwrite = true)
            } catch (_: Exception) {
                System.err.println("Unable to copy optional website image: $name")
            }
        }
    }

    fun title(original: String): String = when {
        original.startsWith("Void") -> current.name + original.removePrefix("Void")
        else -> original
    }

    fun link(original: String): String = current.links[original] ?: original

    fun href(original: String, prefix: String = ""): String {
        val value = link(original)
        return if (value.startsWith("/")) "$prefix${value.removePrefix("/")}" else value
    }

    fun postHref(post: WebsitePost): String = post.link?.let(::link) ?: "posts.html#${post.id}"

    fun writePosts(output: File) {
        val posts = current.posts.filter { it.link == null }
        File(output, "posts.html").writeText(
            voidPage("Void - Articles", theme = SiteTheme.CLASSIC) {
                main(classes = "classic-shell classic-post-page") {
                    a(href = "index.html") { +"Back to homepage" }
                    if (posts.isEmpty()) p { +"No posts yet." }
                    for (post in posts) {
                        article(classes = "classic-parchment classic-post") {
                            id = post.id
                            h1 { +post.title }
                            if (post.date.isNotBlank()) p(classes = "classic-post-date") { +post.date }
                            image(post.image).takeIf { it.isNotBlank() }?.let { img(src = it, alt = "") {} }
                            p { +post.summary }
                            for (paragraph in post.body.split(Regex("\\r?\\n\\s*\\r?\\n"))) {
                                if (paragraph.isNotBlank()) p { +paragraph }
                            }
                        }
                    }
                }
            },
        )
    }
}
