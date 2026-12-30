package world.gregs.voidps.web.site

import kotlinx.html.*

/** The 2011 front page structure, using only stock Void features and public API routes. */
object ClassicWebsite {
    private data class Feature(val image: String, val title: String, val text: String, val href: String, val artOffset: Int)

    private val features = listOf(
        Feature("images/content/world.png", "Play Now", "Enter the world or choose a server.", "play.html", 188),
        Feature("images/bg/logs.jpg", "Adventurer's Log", "See recent adventures and achievements.", "log.html", 376),
        Feature("images/content/quest.png", "Game Guide", "Browse guides and discover the game.", "docs/index.html", 564),
        Feature("images/bg/hiscores.jpg", "Hiscores", "Compare your skills and progress.", "hiscores.html", 752),
        Feature("images/bg/ge.jpg", "Grand Exchange", "Browse the market and item prices.", "exchange.html", 940),
        Feature("images/content/world-map.png", "World Map", "Explore the world and its locations.", "world-map.html", 0),
    )

    private val defaultSlides = listOf(
        Feature("images/repository-bg.png", "Adventures await", "Explore the world of 2011.", "play.html", 0),
        Feature("images/content/boss.png", "Bosses", "Challenge familiar foes.", "docs/index.html", 0),
        Feature("images/content/skill.png", "Skills", "Train your skills and compare progress.", "hiscores.html", 0),
        Feature("images/content/world.png", "Explore the world", "Discover towns, dungeons and landscapes.", "world-map.html", 0),
    )

    fun homePage(): String {
        val content = SiteContent.current
        val slides = content.slides.map {
            Feature(SiteContent.image(it.image, "images/repository-bg.png"), it.title, it.description, it.link, 0)
        }.ifEmpty { defaultSlides }
        return voidPage(
            title = "Void - 2011",
            description = "Explore the 2011 era with Void.",
            theme = SiteTheme.CLASSIC,
            data = "{ info: null, checking: true, slide: 0, tab: 0 }",
        ) {
            attributes["x-init"] = "voidFetchInfo(window.location.origin).then(result => { info = result; checking = false })"
            main(classes = "classic-shell") {
                header(classes = "classic-masthead") {
                    div(classes = if (SiteContent.image(content.logo).isNotBlank()) "classic-wordmark classic-custom-logo" else "classic-wordmark") {
                        val logo = SiteContent.image(content.logo)
                        img(src = logo.ifBlank { "void-mark-glyph-gold.svg" }, alt = content.name) {}
                        if (logo.isBlank()) span { +content.name.uppercase() }
                    }
                    h1(classes = "classic-tagline") { +content.tagline }
                    div(classes = "classic-actionbar") {
                        a(href = "worlds.html", classes = "classic-count") {
                            attributes["aria-live"] = "polite"
                            attributes["x-text"] = "checking ? 'Checking world...' : (info ? voidFormatNumber(info.players) + ' players currently online' : 'World status unavailable')"
                            +"Checking world..."
                        }
                        a(href = "play.html", classes = "classic-play") {
                            span { +"Play Now" }
                        }
                        form(action = "docs/index.html", classes = "classic-search") {
                            attributes["method"] = "get"
                            input(type = InputType.text, name = "q") {
                                placeholder = "Search game guide..."
                                attributes["aria-label"] = "Search the game guide"
                            }
                            button {
                                type = ButtonType.submit
                                attributes["aria-label"] = "Search"
                                +"⌕"
                            }
                        }
                    }
                }
                nav(classes = "classic-menu") {
                    attributes["aria-label"] = "Main navigation"
                    attributes["x-data"] = "{ openMenu: -1 }"
                    attributes["@click.outside"] = "openMenu = -1"
                    attributes["@keydown.escape.window"] = "openMenu = -1"
                    val menus = listOf(
                        Triple("Home", "index.html", emptyList()),
                        Triple("Play Now", "play.html", listOf("Play online" to "play.html", "Choose a world" to "worlds.html", "Download client" to "https://github.com/GregHib/void/releases")),
                        Triple("Worlds", "worlds.html", listOf("World list" to "worlds.html", "Play online" to "play.html")),
                        Triple("Game Guide", "docs/index.html", listOf("Game guide" to "docs/index.html", "World Map" to "world-map.html", "Grand Exchange" to "exchange.html")),
                        Triple("Community", "hiscores.html", listOf("Hiscores" to "hiscores.html", "Adventurer's Log" to "log.html", "Project updates" to "https://github.com/GregHib/void/releases")),
                        Triple("Help", "docs/installation-guide.html", listOf("Installation guide" to "docs/installation-guide.html", "Documentation" to "docs/index.html", "Report an issue" to "https://github.com/GregHib/void/issues")),
                        Triple("Download", "https://github.com/GregHib/void/releases", listOf("Client and releases" to "https://github.com/GregHib/void/releases", "Installation guide" to "docs/installation-guide.html")),
                    )
                    menus.forEachIndexed { index, (label, href, links) ->
                        div(classes = "classic-menu-item") {
                            a(href = SiteContent.href(href), classes = if (links.isEmpty()) "classic-menu-link" else "classic-menu-link classic-desktop-menu-trigger") { +label }
                            if (links.isNotEmpty()) {
                                button(classes = "classic-menu-link classic-touch-menu-trigger") {
                                    type = ButtonType.button
                                    attributes["aria-controls"] = "classic-menu-$index"
                                    attributes["aria-expanded"] = "false"
                                    attributes[":aria-expanded"] = "openMenu === $index"
                                    attributes["@click"] = "openMenu = openMenu === $index ? -1 : $index"
                                    +label
                                    span(classes = "classic-menu-chevron") {
                                        attributes["aria-hidden"] = "true"
                                        +"\u25BE"
                                    }
                                }
                                div(classes = "classic-submenu") {
                                    id = "classic-menu-$index"
                                    attributes["aria-label"] = "$label links"
                                    attributes[":class"] = "openMenu === $index ? 'classic-submenu-open' : ''"
                                    for ((name, target) in links) {
                                        a(href = SiteContent.href(target)) {
                                            attributes["@click"] = "openMenu = -1"
                                            +name
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                div(classes = "classic-parchment") {
                    div(classes = "classic-grid") {
                        div(classes = "classic-content") {
                            section(classes = "classic-slider") {
                                attributes["aria-label"] = "Featured content"
                                slides.forEachIndexed { index, slide ->
                                    a(href = SiteContent.href(slide.href), classes = "classic-slide") {
                                        attributes["x-show"] = "slide === $index"
                                        if (index != 0) {
                                            attributes["x-cloak"] = ""
                                        }
                                        img(src = slide.image, alt = "") {}
                                        div(classes = "classic-caption") {
                                            h2 { +slide.title }
                                            p { +slide.text }
                                        }
                                    }
                                }
                                div(classes = "classic-slide-controls") {
                                    button {
                                        type = ButtonType.button
                                        attributes["aria-label"] = "Previous feature"
                                        attributes["@click"] = "slide = (slide + ${slides.size - 1}) % ${slides.size}"
                                        +"‹"
                                    }
                                    slides.indices.forEach { index ->
                                        button {
                                            type = ButtonType.button
                                            attributes["aria-label"] = "Feature ${index + 1}"
                                            attributes[":aria-pressed"] = "slide === $index"
                                            attributes["@click"] = "slide = $index"
                                            +"${index + 1}"
                                        }
                                    }
                                    button {
                                        type = ButtonType.button
                                        attributes["aria-label"] = "Next feature"
                                        attributes["@click"] = "slide = (slide + 1) % ${slides.size}"
                                        +"›"
                                    }
                                }
                            }
                            section(classes = "classic-news") {
                                div(classes = "classic-tabs") {
                                    listOf("Latest News", "Dev Blogs", "Articles").forEachIndexed { index, label ->
                                        button {
                                            type = ButtonType.button
                                            attributes[":aria-pressed"] = "tab === $index"
                                            attributes["@click"] = "tab = $index"
                                            +label
                                        }
                                    }
                                }
                                div(classes = "classic-news-body") {
                                    val groups = listOf(
                                        listOf(
                                            WebsitePost("project-updates", "Project updates", "Read the latest releases and improvements from the project.", link = "https://github.com/GregHib/void/releases"),
                                            WebsitePost("roadmap", "Development roadmap", "See what is being worked on.", link = "docs/roadmap.html"),
                                        ),
                                        listOf(
                                            WebsitePost("development-contributions", "Development contributions", "Explore the changes proposed by the community.", link = "https://github.com/GregHib/void/pulls"),
                                            WebsitePost("content-development", "Content development", "Learn how content is created.", link = "docs/content-creation.html"),
                                        ),
                                        listOf(
                                            WebsitePost("game-guide", "Game guide", "Browse the documentation and guides.", link = "docs/index.html"),
                                            WebsitePost("world-map", "Explore the map", "Discover the locations of the game.", link = "world-map.html"),
                                        ),
                                    )
                                    listOf("news", "dev", "articles").forEachIndexed { index, category ->
                                        val entries = if (content.posts.isEmpty()) groups[index] else content.posts.filter { it.category == category }
                                        div {
                                            attributes["x-show"] = "tab === $index"
                                            if (index != 0) attributes["x-cloak"] = ""
                                            if (entries.isEmpty()) p { +"No posts yet." }
                                            entries.forEachIndexed { row, post ->
                                                article(classes = if (row == 0) "classic-story classic-story-featured" else "classic-story") {
                                                    val href = SiteContent.postHref(post)
                                                    h3 { a(href = SiteContent.href(href)) { +post.title } }
                                                    if (post.date.isNotBlank()) span(classes = "classic-story-date") { +post.date }
                                                    val image = SiteContent.image(post.image, if (row == 0 && content.posts.isEmpty()) "images/content/quest.png" else "")
                                                    if (image.isNotBlank()) img(src = image, alt = "") {}
                                                    p { +post.summary }
                                                    a(href = SiteContent.href(href), classes = "classic-more") { +"More >" }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            div(classes = "classic-bottom-panels") {
                                section(classes = "classic-small-panel") {
                                    h2 { +"Hot Forum Topics" }
                                    if (content.topics.isEmpty()) {
                                        p(classes = "classic-panel-empty") { +"No featured discussions yet." }
                                        a(href = SiteContent.href("https://github.com/GregHib/void/issues")) { +"Community discussions" }
                                    }
                                    for (topic in content.topics) {
                                        a(href = SiteContent.href(topic.link), classes = "classic-topic") {
                                            SiteContent.image(topic.image).takeIf { it.isNotBlank() }?.let { img(src = it, alt = "") {} }
                                            span {
                                                strong { +topic.title }
                                                if (topic.description.isNotBlank()) small { +topic.description }
                                            }
                                        }
                                    }
                                }
                                section(classes = "classic-small-panel classic-poll") {
                                    h2 { +"Quick Poll" }
                                    val poll = content.poll
                                    if (poll == null) {
                                        p(classes = "classic-panel-empty") { +"No active poll." }
                                    } else {
                                        h3 { +poll.question }
                                        ul {
                                            for (choice in poll.choices) li { +choice }
                                        }
                                        a(href = SiteContent.href(poll.voteLink), classes = "classic-vote") { +"Vote in poll" }
                                    }
                                }
                            }
                        }
                        aside(classes = "classic-features") {
                            for (feature in features) {
                                a(href = SiteContent.href(feature.href), classes = "classic-feature") {
                                    style = "--feature-offset: -${feature.artOffset}px"
                                    span(classes = "classic-feature-image") {
                                        img(src = feature.image, alt = "") {}
                                    }
                                    div(classes = "classic-feature-copy") {
                                        h2 { +feature.title }
                                        p { +feature.text }
                                    }
                                }
                            }
                        }
                    }
                    footer(classes = "classic-footer") {
                        a(href = SiteContent.href("https://github.com/GregHib/void")) { +"Source code" }
                        +" | "
                        a(href = SiteContent.href("https://github.com/GregHib/void/issues")) { +"Report an issue" }
                        p { +"${SiteContent.current.name} is an independent preservation project and is not affiliated with Jagex." }
                    }
                }
            }
        }
    }
}
