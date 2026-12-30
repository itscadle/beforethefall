package content.entity.player.modal.book

import it.unimi.dsi.fastutil.Hash
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import world.gregs.config.Config
import world.gregs.voidps.engine.client.ui.open
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.timedLoad

class Books {

    private lateinit var types: Map<String, String>
    private lateinit var books: Map<String, List<List<String>>>
    private lateinit var titles: Map<String, String>
    private lateinit var pictures: Map<String, List<String>>

    fun type(name: String) = types[name] ?: "normal"

    fun get(name: String) = books.getOrDefault(name, emptyList())

    fun title(name: String) = titles.getOrDefault(name, "")

    /**
     * The item pictured at the top of a numbered page, only the "pictured" type has space for them.
     */
    fun picture(name: String, pageNumber: Int): String? = pictures[name]?.getOrNull(pageNumber - 1)?.ifBlank { null }

    fun load(paths: List<String>): Books {
        timedLoad("book") {
            val types = Object2ObjectOpenHashMap<String, String>(10, Hash.VERY_FAST_LOAD_FACTOR)
            val titles = Object2ObjectOpenHashMap<String, String>(10, Hash.VERY_FAST_LOAD_FACTOR)
            val books = Object2ObjectOpenHashMap<String, List<List<String>>>(10, Hash.VERY_FAST_LOAD_FACTOR)
            val pictures = Object2ObjectOpenHashMap<String, List<String>>(10, Hash.VERY_FAST_LOAD_FACTOR)
            for (path in paths) {
                Config.fileReader(path, 50) {
                    while (nextSection()) {
                        val book = section()
                        while (nextPair()) {
                            val key = key()
                            when (key) {
                                "type" -> types[book] = string()
                                "title" -> titles[book] = string()
                                "pictures" -> {
                                    val items = ObjectArrayList<String>(10)
                                    while (nextElement()) {
                                        items.add(string())
                                    }
                                    pictures[book] = items
                                }
                                "pages" -> {
                                    val pages = ObjectArrayList<List<String>>(4)
                                    while (nextElement()) {
                                        val lines = ObjectArrayList<String>(20)
                                        while (nextElement()) {
                                            lines.add(string())
                                        }
                                        pages.add(lines)
                                    }
                                    books[book] = pages
                                }
                            }
                        }
                    }
                }
            }
            this.types = types
            this.titles = titles
            this.books = books
            this.pictures = pictures
            titles.size
        }
        return this
    }
}

fun Player.openBook(name: String) {
    this["book"] = name
    this["book_page"] = 0
    val type = get<Books>().type(name)
    open(if (type == "normal") "book" else "book_$type")
    anim("human_read_book")
}
