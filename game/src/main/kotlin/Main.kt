import com.github.michaelbull.logging.InlineLogger
import content.entity.obj.ObjectTeleports
import kotlinx.coroutines.CancellationException
import content.social.trade.exchange.GrandExchange
import content.social.trade.exchange.SharedGrandExchange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.core.context.startKoin
import org.koin.core.logger.Level
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.logger.slf4jLogger
import world.gregs.voidps.cache.Cache
import world.gregs.voidps.cache.Index
import world.gregs.voidps.cache.config.decoder.InventoryDecoder
import world.gregs.voidps.cache.config.decoder.StructDecoder
import world.gregs.voidps.cache.definition.decoder.*
import world.gregs.voidps.cache.secure.Huffman
import world.gregs.voidps.engine.*
import world.gregs.voidps.engine.client.PlayerAccountLoader
import world.gregs.voidps.engine.data.*
import world.gregs.voidps.engine.data.definition.*
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.item.drop.DropTables
import world.gregs.voidps.engine.event.AuditLog
import world.gregs.voidps.engine.event.Wildcards
import world.gregs.voidps.engine.map.collision.CollisionDecoder
import world.gregs.voidps.network.GameServer
import world.gregs.voidps.network.LoginServer
import world.gregs.voidps.network.RegistrationServer
import world.gregs.voidps.network.login.protocol.decoders
import world.gregs.voidps.network.login.registration.RegistrationLimiter
import world.gregs.voidps.web.WebServer
import world.gregs.voidps.web.account.AccountService
import java.nio.file.Paths
import java.util.*
import kotlin.concurrent.thread
import kotlin.io.path.isRegularFile
import kotlin.system.exitProcess

/**
 * @author GregHib <greg@gregs.world>
 * @since April 18, 2020
 */
object Main {

    private val logger = InlineLogger()
    private const val MIN_API_KEY_LENGTH = 32
    lateinit var server: GameServer
        private set

    @JvmStatic
    fun main(args: Array<String>) {
        AuditLog.info("startup")
        val startTime = System.currentTimeMillis()
        val settings = settings()

        // File server
        val cache = timed("cache") { Cache.load(settings) }
        server = GameServer.load(cache, settings)
        val port = Settings["network.port"].toInt()
        val job = server.start(port)
        AuditLog.info("login online")

        // Content
        val configFiles = configFiles()
        try {
            preload(cache, configFiles)
        } catch (ex: Exception) {
            logger.error(ex) { "Error loading files." }
            server.stop()
            exitProcess(1)
        }

        // Other worlds, before the web server as accounts can't be changed until this world has joined
        val worlds: Worlds = get()
        try {
            (get<GrandExchange>() as? SharedGrandExchange)?.let { worlds.exchange()?.start(it) }
            worlds.start()
        } catch (ex: Exception) {
            logger.error(ex) { "Error joining other worlds." }
            server.stop()
            exitProcess(1)
        }

        // Web server
        val site = startOptionalWebsite(Settings["web.server.enabled", false]) {
            webServer(port, cache)
        }

        // Login server
        val decoders = decoders(get<Huffman>())
        val accountLoader: PlayerAccountLoader = get()
        val loginServer = LoginServer.load(settings, decoders, accountLoader, worlds.loginAttempts())
        val registrationServer = RegistrationServer.load(settings, accountLoader)

        // Game world
        val stages = getTickStages()
        World.start(configFiles)
        val scope = CoroutineScope(Contexts.Game)
        val engine = GameLoop(stages).start(scope)
        server.loginServer = loginServer
        server.registrationServer = registrationServer
        logger.info { "${Settings["server.name"]} loaded in ${System.currentTimeMillis() - startTime}ms" }
        AuditLog.info("game online")
        runBlocking {
            try {
                job.join()
            } finally {
                engine.cancel()
                server.stop()
                site?.cancel()
                AuditLog.info("game offline")
            }
        }
    }

    /**
     * The website is optional: configuration or listener failures must not prevent gameplay.
     * Cancellation is still propagated normally when the existing shutdown path cancels the job.
     */
    internal fun <T> startOptionalWebsite(enabled: Boolean, start: () -> T?): T? {
        if (!enabled) {
            return null
        }
        return try {
            start()
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            logger.error(ex) { "Error starting optional webserver; game server will continue." }
            null
        }
    }

    private fun settings(): Properties = timed("properties") {
        val properties = Settings.load()
        properties.putAll(System.getenv())
        return@timed properties
    }

    private fun preload(cache: Cache, configFiles: ConfigFiles) {
        configFiles.update()
        startKoin {
            slf4jLogger(level = Level.ERROR)
            modules(
                engineModule(configFiles),
                gameModule(configFiles),
                cache(cache, configFiles),
            )
        }
        engineLoad(configFiles)
        Wildcards.load(Settings["storage.wildcards"])
        ContentLoader().load()
        Wildcards.update(Settings["storage.wildcards"])
        Runtime.getRuntime().addShutdownHook(
            thread(start = false) {
                World.shutdown()
                AuditLog.save()
            },
        )
    }

    private fun cache(cache: Cache, files: ConfigFiles): Module {
        val members = Settings["world.members", false]
        val module = module {
            single(createdAtStart = true) {
                get<ObjectDefinitions>()
                MapDefinitions(CollisionDecoder(), cache).load(files)
            }
            single(createdAtStart = true) { Huffman().load(cache.data(Index.HUFFMAN, 1)!!) }
            single(createdAtStart = true) { ObjectDefinitions.init(ObjectDecoder(members, lowDetail = false).load(cache)).load(files.list(Settings["definitions.objects"])) }
            single(createdAtStart = true) { NPCDefinitions.init(NPCDecoder(members).load(cache)).load(files.list(Settings["definitions.npcs"]), get()) }
            single(createdAtStart = true) { ItemDefinitions.init(ItemDecoder().load(cache)).load(files.list(Settings["definitions.items"])) }
            single(createdAtStart = true) { AnimationDefinitions.init(AnimationDecoder().load(cache)).load(files.list(Settings["definitions.animations"])) }
            single(createdAtStart = true) {
                get<AnimationDefinitions>()
                get<GraphicDefinitions>()
                get<ItemDefinitions>()
                get<InterfaceDefinitions>()
                get<InventoryDefinitions>()
                get<NPCDefinitions>()
                get<StructDefinitions>()
                get<ObjectDefinitions>()
                get<Tables>()
                EnumDefinitions.init(EnumDecoder().load(cache)).load(files.list(Settings["definitions.enums"]))
            }
            single(createdAtStart = true) {
                get<AnimationDefinitions>()
                get<GraphicDefinitions>()
                get<ItemDefinitions>()
                get<NPCDefinitions>()
                get<ObjectDefinitions>()
                get<VariableDefinitions>()
                Tables.load(files.list(Settings["definitions.tables"]))
            }
            single(createdAtStart = true) { GraphicDefinitions.init(GraphicDecoder().load(cache)).load(files.list(Settings["definitions.graphics"])) }
            single(createdAtStart = true) { InterfaceDefinitions.init(InterfaceDecoder().load(cache)).load(files.list(Settings["definitions.interfaces"]), files.find(Settings["definitions.interfaces.types"])) }
            single(createdAtStart = true) {
                get<ItemDefinitions>()
                InventoryDefinitions.init(InventoryDecoder().load(cache)).load(files.list(Settings["definitions.inventories"]), files.list(Settings["definitions.shops"]))
            }
            single(createdAtStart = true) { StructDefinitions.init(StructDecoder().load(cache)).load(files.find(Settings["definitions.structs"])) }
            single(createdAtStart = true) { QuickChatPhraseDefinitions(QuickChatPhraseDecoder().load(cache)).load() }
            single(createdAtStart = true) { WeaponStyleDefinitions().load(files.find(Settings["definitions.weapons.styles"])) }
            single(createdAtStart = true) { WeaponAnimationDefinitions().load(files.find(Settings["definitions.weapons.animations"])) }
            single(createdAtStart = true) { AmmoDefinitions().load(files.find(Settings["definitions.ammoGroups"])) }
            single(createdAtStart = true) { FontDefinitions(FontDecoder().load(cache)).load(files.find(Settings["definitions.fonts"])) }
            single(createdAtStart = true) {
                get<ItemDefinitions>()
                ItemOnItemDefinitions().load(files.list(Settings["definitions.itemOnItem"]))
            }
            single(createdAtStart = true) {
                VariableDefinitions.load(files)
            }
            single(createdAtStart = true) {
                get<ItemDefinitions>()
                DropTables().load(files.list(Settings["spawns.drops"]))
            }
            single(createdAtStart = true) { ObjectTeleports().load(files.list(Settings["map.teleports"])) }
        }
        return module
    }

    @Suppress("HttpUrlsUsage")
    private fun webServer(port: Int, cache: Cache): Job? {
        val path = Paths.get(Settings["web.client.path", ""])
        val webclient = if (path.isRegularFile()) {
            path
        } else {
            logger.warn { "No webclient file found at path: $path; webclient disabled." }
            null
        }
        val apiKey = if (Settings["web.api.enabled", false]) Settings["web.api.token", ""] else null
        if (apiKey != null && apiKey.length < MIN_API_KEY_LENGTH) {
            logger.error { "web.api.token must be at least $MIN_API_KEY_LENGTH characters when web.api.enabled is true." }
            return null
        }
        val accounts = apiKey?.let { accountService() }
        val webPort = Settings["web.server.port"].toInt()
        val address = "localhost"
        val webServer = WebServer(webclient, webPort, address, port, get<Storage>(), get<QuestDefinitions>(), cache, apiKey, accounts, get())
        val scope = CoroutineScope(Dispatchers.IO)
        return scope.launch {
            startOptionalWebsite(true) {
                webServer.start {
                    logger.info { "Webserver online at http://$address:$webPort/" }
                    AuditLog.info("web online")
                }
            }
        }
    }

    private fun accountService(): AccountService {
        val limit = Settings["web.api.registration.maxPerIP", 3]
        val minutes = Settings["web.api.registration.windowMinutes", 60L]
        return AccountService(get(), get(), get(), get(), RegistrationLimiter(limit, minutes * 60_000L), get(), get())
    }
}
