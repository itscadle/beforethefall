package world.gregs.voidps.web.site

import kotlinx.html.*
import kotlinx.html.stream.appendHTML

/**
 * Renders a full HTML document using the Void design system: fonts/token stylesheets,
 * Alpine.js and the shared page reset. [data] seeds the root `x-data` state object that
 * every component on the page reads and writes.
 */
fun voidPage(
    title: String,
    description: String? = null,
    assetPrefix: String = "",
    cssPath: String = "${assetPrefix}style/base.css",
    alpineVersion: String = "3.14.1",
    data: String = "{}",
    theme: SiteTheme = SiteTheme.configured(),
    head: HEAD.() -> Unit = {},
    body: DIV.() -> Unit,
): String = StringBuilder().appendHTML().html {
    lang = "en"
    if (theme == SiteTheme.CLASSIC) {
        attributes["data-theme"] = "classic"
    }
    head {
        meta(charset = "utf-8")
        meta(name = "viewport", content = "width=device-width, initial-scale=1")
        if (theme == SiteTheme.CLASSIC) {
            meta(name = "color-scheme", content = "light")
        }
        title(SiteContent.title(title))
        if (description != null) {
            meta(name = "description", content = if (title == "Void" || title == "Void - 2011") SiteContent.current.description ?: description else description)
        }
        link(rel = "icon", href = assetPrefix + SiteContent.image(SiteContent.current.favicon, "void-mark-dark.svg"))
        link(rel = "stylesheet", href = cssPath)
        script(src = "${assetPrefix}js/void.js") {}
        script(src = "${assetPrefix}js/worlds.js") {}
        script(src = "https://cdn.jsdelivr.net/npm/alpinejs@$alpineVersion/dist/cdn.min.js") {
            attributes["defer"] = ""
        }
        head()
        if (theme == SiteTheme.CLASSIC) {
            link(rel = "stylesheet", href = "${assetPrefix}style/classic.css")
            if (ClassicArt.configured() != null) {
                link(rel = "stylesheet", href = "${assetPrefix}style/classic-art.css")
            }
        }
    }
    body {
        div {
            attributes["x-data"] = data
            style = "min-height:100vh;display:flex;flex-direction:column;background:var(--surface-app);" +
                "font:var(--type-body);color:var(--text-body)"
            body()
        }
    }
}.toString()
