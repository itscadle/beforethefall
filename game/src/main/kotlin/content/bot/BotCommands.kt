@file:OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)

package content.bot

import content.activity.evil_tree.EvilTree
import content.area.troll_country.god_wars_dungeon.zaros.NexBots
import content.bot.allocation.BotProvisioner
import content.bot.allocation.BotRole
import content.bot.allocation.BotSpawnStrategy
import content.bot.allocation.BotSpawns
import content.bot.allocation.BotWeightedSpawn
import content.bot.behaviour.action.BotEvilTree
import content.entity.combat.killer
import content.minigame.castle_wars.CastleWars
import content.quest.questJournal
import kotlinx.coroutines.*
import org.rsmod.game.pathfinder.StepValidator
import org.rsmod.game.pathfinder.collision.CollisionStrategies
import world.gregs.voidps.engine.Contexts
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.PlayerAccountLoader
import world.gregs.voidps.engine.client.command.adminCommand
import world.gregs.voidps.engine.client.command.intArg
import world.gregs.voidps.engine.client.command.stringArg
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.variable.start
import world.gregs.voidps.engine.data.AccountManager
import world.gregs.voidps.engine.data.SaveQueue
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.Worlds
import world.gregs.voidps.engine.data.definition.AccountDefinitions
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.data.definition.EnumDefinitions
import world.gregs.voidps.engine.data.definition.StructDefinitions
import world.gregs.voidps.engine.entity.MAX_PLAYERS
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.character.move.running
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.appearance
import world.gregs.voidps.engine.entity.character.player.chat.ChatType
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.sex
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.map.Spiral
import world.gregs.voidps.engine.map.collision.canFit
import world.gregs.voidps.engine.timer.*
import world.gregs.voidps.network.client.DummyClient
import world.gregs.voidps.network.login.protocol.visual.update.player.BodyColour
import world.gregs.voidps.network.login.protocol.visual.update.player.BodyPart
import world.gregs.voidps.type.random
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.text.toIntOrNull
import kotlin.time.Duration.Companion.milliseconds

class BotCommands(
    val loader: PlayerAccountLoader,
    val manager: BotManager,
    val accounts: AccountManager,
    private val saveQueue: SaveQueue,
    private val accountDefinitions: AccountDefinitions,
    private val worlds: Worlds,
) : Script {

    val bots = mutableListOf<Player>()
    val names = mutableListOf<String>()
    private val allNames = mutableSetOf<String>()
    private val loading = mutableSetOf<String>()

    private data class EvilTreeHelper(val event: Int, val role: Int)
    private val evilTreeHelpers = mutableMapOf<Player, EvilTreeHelper>()
    private val evilTreeNames = mutableSetOf<String>()
    private var previousEvilTreeNames = emptySet<String>()
    private var evilTreeNameEvent = -1
    private var evilTreeSpawning = false

    var counter = 0
    private val provisioner = BotProvisioner(manager::activity)

    /**
     * Number of bots spawned per allocation, for allocations which don't refill
     */
    private val spawned = mutableMapOf<String, Int>()

    /**
     * Game tick each allocation can next spawn a bot
     */
    private val nextSpawn = mutableMapOf<String, Int>()

    /**
     * Bots which have been allocated but are still logging in
     */
    private val pending = mutableListOf<Bot>()

    /**
     * Allocations which aren't refilled because bots are being spawned for them by command
     */
    private val paused = mutableSetOf<String>()

    init {
        worldTimerStart("bot_allocations") { TimeUnit.SECONDS.toTicks(1) }

        worldTimerTick("bot_allocations") {
            if (spawnAllocations()) Timer.CONTINUE else Timer.CANCEL
        }

        worldTimerTick("evil_tree") {
            maintainEvilTreeHelpers()
            Timer.CONTINUE
        }
        worldTimerStop("evil_tree") { shutdown ->
            if (!shutdown) retireEvilTreeHelpers()
        }

        playerDespawn {
            if (isBot) {
                manager.remove(bot)
                if (bot.allocation != null && bot.allocation != "world") releaseAllocatedName(accountName)
                evilTreeHelpers.remove(this)
            }
        }

        playerDeath {
            if (this in evilTreeHelpers) it.dropItems = false
            if (!isBot) return@playerDeath
            val bot = bot
            val allocation = BotSpawns.getOrNull(bot.allocation ?: return@playerDeath) ?: return@playerDeath
            if (allocation.config.enabledSetting != null || allocation.id in CONTENT_MANAGED_ROLES) return@playerDeath
            val role = allocation.role(bot.role ?: return@playerDeath) ?: return@playerDeath
            if (allocation.id == "clan_wars_ffa_safe" || allocation.id == "clan_wars_ffa_dangerous") {
                if (allocation.id == "clan_wars_ffa_safe" && tile !in Areas["clan_wars_ffa_dangerous_arena"]) it.dropItems = false
                it.teleport = Areas[allocation.config.spawnAreas.random(random)].random()
            }
            val account = accountName
            World.queue("respawn_role_$account", initialDelay = 10) {
                val target = Players.findByAccount(account) ?: return@queue
                if (!target.isBot) return@queue
                refresh(target.bot, allocation, role, restock = allocation.config.restockOnDeath)
            }
        }

        entered("*") { area ->
            if (!isBot || dead) return@entered
            val bot = bot
            val allocation = BotSpawns.getOrNull(bot.allocation ?: return@entered) ?: return@entered
            if (allocation.config.enabledSetting != null || allocation.id in CONTENT_MANAGED_ROLES) return@entered
            if (area.name !in allocation.config.restockAreas) return@entered
            val role = allocation.role(bot.role ?: return@entered) ?: return@entered
            refresh(bot, allocation, role)
        }

        playerDeath {
            if (isBot) return@playerDeath
            val slayer = killer as? Player ?: return@playerDeath
            if (!slayer.isBot) return@playerDeath
            slayer.start("loot_pending", LOOT_PENDING_TICKS)
            slayer["loot_drop_tile"] = tile.id
        }

        worldSpawn {
            loadSettings()
        }

        settingsReload {
            loadSettings()
        }

        adminCommand("bots", intArg("count", optional = true), stringArg("spawn", optional = true, autofill = { BotSpawns.ids }), desc = "Spawn (count) number of bots into an spawn (default world)", handler = ::spawn)
        adminCommand(
            "castle_wars_match",
            stringArg("size", desc = "1v1, 2v2, 3v3 or 5v5, or off to go back to the normal bots", autofill = MATCH_SIZES.keys + "off"),
            stringArg("team", desc = "Team to play on, or the bots' difficulty (easy, mid, hard or elite, default a mix)", optional = true, autofill = setOf("saradomin", "zamorak") + DIFFICULTIES.keys),
            stringArg("difficulty", desc = "Bot difficulty: easy, mid, hard or elite (default a mix)", optional = true, autofill = DIFFICULTIES.keys),
            desc = "End the current castle wars game and set up a game against bots with you on a team",
            handler = ::castleWarsMatch,
        )
        adminCommand("clear_bots", intArg("count", optional = true), desc = "Clear all or some amount of bots", handler = ::clear)
        adminCommand("bot", stringArg("task", optional = true, autofill = manager.activityNames), desc = "Toggle yourself on/off as a bot player", handler = ::toggle)
        adminCommand("bot_info", stringArg("name", optional = true, desc = "Filter by bot name", autofill = accountDefinitions.displayNames.keys), desc = "Print bot info", handler = ::info)
        adminCommand("combatbots", stringArg("arena", autofill = { BotSpawns.ids.filter { it.startsWith("clan_wars_") }.toSet() }), intArg("count", optional = true), desc = "Spawn combat bots for a named arena", handler = ::combatBots)
        adminCommand("bot_stress", intArg("ticks", optional = true), intArg("warmup", optional = true), desc = "Measure BotManager perf for N ticks (default 500); optional warmup ticks delay measurement.", handler = ::botStress)
    }

    @Suppress("UNUSED_PARAMETER")
    fun botStress(player: Player, args: List<String>) {
        val ticks = args.getOrNull(0)?.toIntOrNull() ?: 500
        val warmup = args.getOrNull(1)?.toIntOrNull() ?: 0
        if (ticks <= 0) {
            player.message("bot_stress: ticks must be > 0.", ChatType.Console)
            return
        }
        if (BotMetrics.measuring) {
            player.message("bot_stress: a measurement is already running.", ChatType.Console)
            return
        }
        val invokerName = player.accountName
        val onComplete: (List<String>) -> Unit = { lines ->
            val target = Players.find(invokerName)
            if (target != null) {
                for (line in lines) {
                    target.message(line, ChatType.Console)
                }
            }
        }
        if (warmup > 0) {
            player.message("bot_stress: warmup=$warmup ticks, then measure ticks=$ticks.", ChatType.Console)
            World.queue("bot_stress_warmup", initialDelay = warmup) {
                BotMetrics.start(ticks, label = "bots=${manager.bots.size}", onComplete = onComplete)
            }
        } else {
            player.message("bot_stress: measuring ticks=$ticks (bots=${manager.bots.size}).", ChatType.Console)
            BotMetrics.start(ticks, label = "bots=${manager.bots.size}", onComplete = onComplete)
        }
    }

    /**
     * Use the existing bot account and activity lifecycle for at most two event specialists.
     * The Evil Tree's own timer drives attendance, not a second bot scheduler.
     */
    private fun maintainEvilTreeHelpers() {
        val count = Settings["events.evilTree.botCount", 2].coerceIn(0, 2)
        if (!EvilTree.active || EvilTree.dead || count == 0) {
            retireEvilTreeHelpers()
            return
        }
        for ((player, helper) in evilTreeHelpers.toMap()) {
            if (helper.event != EvilTree.spawnId || helper.role >= count || player.dead || player.bot !in manager.bots) {
                retireEvilTreeHelper(player)
            } else if (player.bot.activity?.id != BotEvilTree.ID) {
                manager.stop(player.bot)
                manager.assign(player.bot, BotEvilTree.activity(EvilTree.spawnId, helper.role))
            }
        }
        if (evilTreeSpawning || evilTreeHelpers.size >= count || !BotEvilTree.hasVisitor()) return
        val event = EvilTree.spawnId
        val role = (0 until count).firstOrNull { index -> evilTreeHelpers.values.none { it.role == index } } ?: return
        val preferred = EvilTree.centre.addX(if (role == 0) -5 else 5)
        val tiles = Spiral.spiral(preferred, 3).asSequence() + Spiral.spiral(EvilTree.centre, 7).asSequence()
        val tile = tiles.firstOrNull {
            it.distanceTo(EvilTree.centre) in 4..7 &&
                Players.at(it).isEmpty() &&
                get<StepValidator>().canFit(it, CollisionStrategies.Normal, 1, 0)
        } ?: return
        val name = evilTreeHelperName(event) ?: return
        evilTreeSpawning = true
        GlobalScope.launch(Contexts.Game) {
            try {
                val player = Player(tile = tile, accountName = name)
                val bot = player.initBot()
                loader.connect(player, DummyClient(), viewport = Settings["development.bots.live", false])
                if (Players.findByAccount(name) !== player) return@launch
                if (!EvilTree.active || EvilTree.dead || EvilTree.spawnId != event || Settings["events.evilTree.botCount", 2] <= 0) {
                    accounts.logout(player, safely = false)
                    return@launch
                }
                setAppearance(player)
                EvilTreeBotKit.equip(player, EvilTree.type)
                manager.add(bot)
                bot.pinned = BotEvilTree.ID
                bot.available.clear()
                manager.assign(bot, BotEvilTree.activity(event, role))
                evilTreeHelpers[player] = EvilTreeHelper(event, role)
                player.viewport?.loaded = true
                player.running = true
            } finally {
                evilTreeSpawning = false
            }
        }
    }

    private fun evilTreeHelperName(event: Int): String? {
        val onlineNames = Players.mapTo(hashSetOf()) { it.accountName.lowercase() }
        fun usable(name: String) = name.lowercase() !in onlineNames &&
            accountDefinitions.getByAccount(name) == null &&
            accountDefinitions.get(name) == null &&
            !saveQueue.saving(name)
        val saved = saveQueue.savedBotNames().map { it.lowercase() }.toSet()
        val prefix = Settings["bots.namePrefix", ""].trim('"')
        val numbered = Settings["bots.numberedNames", false]
        if (evilTreeNameEvent != event) {
            // Reuse the ordinary name pool between events, but avoid the most recent group.
            // Never return a name still in use or belonging to an existing account.
            if (!numbered) {
                for (name in evilTreeNames) {
                    if (!name.startsWith(prefix) || !usable(name) || name.lowercase() in saved) continue
                    val original = name.substring(prefix.length)
                    if (original.lowercase() in allNames && original !in names) names.add(original)
                }
            }
            previousEvilTreeNames = evilTreeNames.toSet()
            evilTreeNames.clear()
            evilTreeNameEvent = event
        }
        fun eligible(name: String) = usable(name) && name.lowercase() !in saved && evilTreeNames.none { it.equals(name, true) }
        fun newName(name: String) = previousEvilTreeNames.none { it.equals(name, true) }
        val name = if (numbered) {
            val candidates = (1..999).map { "Tree Bot $it" }.filter(::eligible)
            candidates.filter(::newName).ifEmpty { candidates }.randomOrNull(random)
        } else {
            val candidates = names.filter { prefix.length + it.length <= 12 && eligible("$prefix$it") }
            val selected = candidates.filter { newName("$prefix$it") }.ifEmpty { candidates }.randomOrNull(random) ?: return null
            names.remove(selected)
            "$prefix$selected"
        } ?: return null
        evilTreeNames.add(name)
        return name
    }

    private fun retireEvilTreeHelpers() {
        for (player in evilTreeHelpers.keys.toList()) retireEvilTreeHelper(player)
    }

    private fun retireEvilTreeHelper(player: Player) {
        if (evilTreeHelpers.remove(player) == null) return
        manager.remove(player.bot)
        Script.launch {
            accounts.logout(player, safely = false)
        }
    }

    private fun loadSettings() {
        BotSpawns.load { manager.activity(it) != null }
        var start = false
        for (allocation in BotSpawns.all) {
            if (allocation.count <= 0 || allocation.config.enabledSetting != null) {
                continue
            }
            // First spawn after one interval, as with a regular timer
            nextSpawn.putIfAbsent(allocation.id, GameLoop.tick + TimeUnit.SECONDS.toTicks(allocation.spawnSeconds))
            start = true
        }
        if (start) {
            World.timers.start("bot_allocations")
        }
        if (!Settings["bots.numberedNames", false]) {
            names.clear()
            names.addAll(File(Settings["bots.names"]).readLines())
            allNames.clear()
            allNames.addAll(names.map { it.lowercase() })
            val prefix = Settings["bots.namePrefix", ""].trim('"')
            names.removeIf { name -> evilTreeNames.any { it.equals("$prefix$name", ignoreCase = true) } }
        }
    }

    fun spawn(player: Player, args: List<String>) {
        val count = args.getOrNull(0)?.toIntOrNull() ?: 1
        val id = args.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "world"
        if (id == "nex") {
            NexBots.manualSpawn(count)
            return
        }
        val allocation = BotSpawns.getOrNull(id)
        if (allocation == null) {
            player.message("Unknown bot allocation '$id'. Options: ${BotSpawns.ids.joinToString()}.", ChatType.Console)
            return
        }
        GlobalScope.launch {
            repeat(count) {
                if (it % Settings["network.maxLoginsPerTick", 25] == 0) {
                    suspendCancellableCoroutine { cont ->
                        World.queue("bot_$counter") {
                            cont.resume(Unit)
                        }
                    }
                }
                spawnBot(allocation)
            }
        }
    }

    /** Keep the existing named Clan Wars arena command as an alias for allocation spawning. */
    fun combatBots(player: Player, args: List<String>) {
        val arena = args[0]
        val arenas = BotSpawns.ids.filter { it.startsWith("clan_wars_ffa_") }
        if (arena !in arenas) {
            player.message("Unknown arena '$arena'. Options: ${arenas.joinToString()}.", ChatType.Console)
            return
        }
        spawn(player, listOf(args.getOrNull(1) ?: "14", arena))
    }

    /**
     * Ends any castle wars game, removes its bots and spawns bots to fill both teams to the requested size, leaving a place for [player].
     */
    fun castleWarsMatch(player: Player, args: List<String>) {
        val allocation = BotSpawns.getOrNull(CASTLE_WARS) as? BotWeightedSpawn
        if (allocation == null) {
            player.message("No '$CASTLE_WARS' bot allocation found.", ChatType.Console)
            return
        }
        val option = args[0].lowercase()
        if (option == "off") {
            paused.remove(CASTLE_WARS)
            player.message("Castle wars bots are back to normal.", ChatType.Console)
            return
        }
        val size = MATCH_SIZES[option]
        if (size == null) {
            player.message("Unknown size '$option', options: ${MATCH_SIZES.keys.joinToString()}.", ChatType.Console)
            return
        }
        // Team and difficulty can be given in either order
        var team = "saradomin"
        var difficulty: String? = null
        for (arg in args.drop(1).map { it.lowercase() }.filter { it.isNotBlank() }) {
            when (arg) {
                "saradomin", "zamorak" -> team = arg
                in DIFFICULTIES -> difficulty = DIFFICULTIES.getValue(arg)
                else -> {
                    player.message("Unknown option '$arg', options: saradomin, zamorak, ${DIFFICULTIES.keys.joinToString()}.", ChatType.Console)
                    return
                }
            }
        }
        CastleWars.end()
        paused.add(CASTLE_WARS)
        removeBots { it.allocation == CASTLE_WARS }
        val accountName = player.accountName
        // Wait for the old bots to leave so they don't count towards the teams
        World.queue("castle_wars_match", initialDelay = 5) {
            val target = Players.findByAccount(accountName) ?: return@queue
            CastleWars.startMatch(size)
            target.tele(CastleWars.lobbyTile(team))
            target.message("Enter the ${team.replaceFirstChar { it.uppercase() }} portal to start the $option game.")
            GlobalScope.launch {
                var spawned = 0
                for (side in listOf("saradomin", "zamorak")) {
                    val roles = allocation.roles.filter { "_${side}_" in it.id }
                    val teamAllocation = BotWeightedSpawn(allocation.config, roles)
                    val counts = roles.associate { it.id to 0 }.toMutableMap()
                    repeat(if (side == team) size - 1 else size) {
                        val role = teamAllocation.allocate(counts) ?: return@repeat
                        counts[role.id] = counts.getValue(role.id) + 1
                        val tiered = if (difficulty == null) role else role.copy(builds = role.builds.filter { (build, _) -> build.id.endsWith("_$difficulty") }.ifEmpty { role.builds })
                        if (spawned++ % Settings["network.maxLoginsPerTick", 25] == 0) {
                            suspendCancellableCoroutine { cont ->
                                World.queue("bot_$counter") {
                                    cont.resume(Unit)
                                }
                            }
                        }
                        spawnBot(allocation, tiered)
                    }
                }
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun clear(player: Player, args: List<String>) {
        cancelRequests()
        NexBots.clearManual()
        val count = args.getOrNull(0)?.toIntOrNull() ?: MAX_PLAYERS
        removeBots(count) { true }
    }

    private fun removeBots(count: Int = MAX_PLAYERS, filter: (Bot) -> Boolean) {
        World.queue("bot_clear") {
            runBlocking {
                var removed = 0
                for (bot in manager.bots.toList()) {
                    if (bot.player.client != null && bot.player.client !is DummyClient || !filter(bot)) {
                        continue
                    }
                    manager.remove(bot)
                    Script.launch {
                        accounts.logout(bot.player, true)
                    }
                    if (++removed >= count) {
                        break
                    }
                }
            }
        }
    }

    fun info(player: Player, args: List<String>) {
        if (player.isBot) {
            player.message("Available activities:", ChatType.Console)
            for (activity in player.bot.available) {
                player.message("  $activity", ChatType.Console)
            }
        }
        val filter = args.getOrNull(0)
        val info = mutableListOf<String>()
        for (bot in manager.bots) {
            if (filter != null && !filter.equals(bot.player.name, ignoreCase = true)) {
                continue
            }
            info.add(bot.player.name)
            for (frame in bot.frames) {
                info.add("<blue>${frame.behaviour.id} - ${frame.state}")
            }
        }
        player.questJournal("Bots List", info.take(300))
    }

    fun toggle(player: Player, args: List<String>) {
        if (player.isBot) {
            manager.remove(player.bot)
            player.clear("bot")
            player.message("Bot disabled.")
        } else {
            val bot = player.initBot()
            manager.add(bot)
            if (args.getOrNull(0)?.isNotBlank() == true) {
                bot.available.clear()
                val name = args[0]
                bot.blocked.remove(name)
                bot.available.add(name)
                manager.assign(bot, name)
            }
            player.message("Bot enabled.")
        }
    }

    /**
     * Spawn all [BotSpawns] which are due and below their target count.
     * @return whether any allocation still needs spawning
     */
    private fun spawnAllocations(): Boolean {
        var active = requests.values.any { it > 0 }
        val next = requests.entries.firstOrNull { it.value > 0 && (connecting[it.key] ?: 0) == 0 }
        if (next != null) {
            val allocation = BotSpawns.getOrNull(next.key)
            if (allocation == null) {
                requests.remove(next.key)
            } else {
                requests[next.key] = next.value - 1
                spawnBot(allocation)
            }
        }
        for (allocation in BotSpawns.all) {
            val count = allocation.count
            if (count <= 0 || allocation.config.enabledSetting != null) {
                continue
            }
            if (allocation.id in paused) {
                active = true
                continue
            }
            if (allocation.config.refill) {
                active = true
                if (members(allocation.id).size >= count) {
                    continue
                }
            } else if ((spawned[allocation.id] ?: 0) >= count) {
                continue
            } else {
                active = true
            }
            if (GameLoop.tick < (nextSpawn[allocation.id] ?: 0)) {
                continue
            }
            nextSpawn[allocation.id] = GameLoop.tick + TimeUnit.SECONDS.toTicks(allocation.spawnSeconds)
            spawnBot(allocation)
        }
        return active
    }

    private fun members(allocation: String): List<Bot> = manager.bots.filter { it.allocation == allocation } + pending.filter { it.allocation == allocation }

    /**
     * Spawn a bot into [allocation], giving it a role and the levels and items it needs if the allocation assigns one.
     */
    fun spawnBot(allocation: BotSpawnStrategy, forced: BotRole? = null) {
        connecting[allocation.id] = (connecting[allocation.id] ?: 0) + 1
        spawned[allocation.id] = (spawned[allocation.id] ?: 0) + 1
        GlobalScope.launch(Contexts.Game) {
            counter++
            val name = (if (allocation.config.saved) pickSavedBot() else null) ?: pickBotName()
            val tile = Areas[allocation.config.spawnAreas.random(random)].random()
            val saved = if (allocation.config.saved) saveQueue.loadBot(worlds.botAccount(name))?.toPlayer() else null
            val player = saved ?: Player(tile = tile, accountName = worlds.botAccount(name))
            if (player.name != name) {
                player["display_name"] = name
            }
            val bot = player.initBot()
            bot.allocation = allocation.id
            player["bot_allocation"] = allocation.id
            bot.standIn = allocation.config.fillAreas.isNotEmpty()
            // Allocate before suspending so bots spawned together are counted
            val role = forced ?: allocation.allocate(members(allocation.id))
            if (allocation is content.bot.allocation.BotWeightedSpawn && role == null) {
                releaseAllocatedName(name)
                val remaining = (connecting[allocation.id] ?: 1) - 1
                if (remaining <= 0) connecting.remove(allocation.id) else connecting[allocation.id] = remaining
                return@launch
            }
            bot.role = role?.id
            if (role != null) {
                player.tile = tile
            }
            pending.add(bot)
            try {
                loader.connect(player, DummyClient(), viewport = Settings["development.bots.live", false])
                if (Players.findByAccount(name) !== player) return@launch
                if (saved == null) {
                    setAppearance(player)
                    if (role == null) {
                        for ((id, amount) in allocation.config.starterItems) {
                            player.inventory.add(id, amount)
                        }
                    }
                }
                player.viewport?.loaded = true
                delay(3.milliseconds)
                if (role != null) {
                    provisioner.provision(bot, role, allocation.config.starterItems)
                }
                manager.add(bot)
                if (role != null) {
                    bot.pinned = role.activity
                    bot.available.clear()
                    bot.available.add(role.activity)
                    bot.blocked.remove(role.activity)
                    manager.assign(bot, role.activity)
                }
                player.running = true
            } finally {
                pending.remove(bot)
                val remaining = (connecting[allocation.id] ?: 1) - 1
                if (remaining <= 0) connecting.remove(allocation.id) else connecting[allocation.id] = remaining
                loading.remove(name)
            }
        }
    }

    /**
     * Restock a role [bot] after death or on entering one of its allocation's restock areas and restart its role.
     */
    private fun refresh(bot: Bot, allocation: BotSpawnStrategy, role: BotRole, restock: Boolean = true) {
        if (restock) {
            provisioner.restore(bot, role, allocation.config.starterItems)
        }
        manager.stop(bot)
        bot.blocked.remove(role.activity)
        bot.evaluate.clear()
        bot.previous = null
    }

    /**
     * Has a `bots.spawnSavedChance` of returning username of a saved bots which isn't already online.
     */
    private fun pickSavedBot(): String? {
        val chance = Settings["bots.spawnSavedChance", 0]
        if (chance <= 0 || random.nextInt(100) >= chance) {
            return null
        }
        val prefix = worlds.botAccount("")
        val name = saveQueue.savedBotNames()
            .filter { it.startsWith(prefix) && Players.findByAccount(it) == null }
            .map { it.removePrefix(prefix) }
            .filter { isBotName(it) && it !in loading }
            .randomOrNull(random) ?: return null
        loading.add(name)
        // Stop the same name being picked randomly
        val namePrefix = Settings["bots.namePrefix", ""].trim('"')
        names.removeIf { "$namePrefix$it".equals(name, ignoreCase = true) }
        return name
    }

    /**
     * Checks if a saved account is a bot account or not.
     */
    private fun isBotName(name: String): Boolean {
        if (Settings["storage.bots.save", false] && Settings["storage.bots.separate", false] && Settings["storage.type", "files"] == "files") {
            return true
        }
        if (Settings["bots.numberedNames", false]) {
            return name.matches(NUMBERED_NAME)
        }
        val prefix = Settings["bots.namePrefix", ""].trim('"')
        return name.startsWith(prefix, ignoreCase = true) && allNames.contains(name.substring(prefix.length).lowercase())
    }

    fun Player.initBot(): Bot {
        val bot = Bot(this)
        this["bot"] = bot
        return bot
    }

    private fun releaseAllocatedName(accountName: String) {
        val name = accountName.removePrefix(Settings["bots.namePrefix", ""].trim('"'))
        if (!Settings["bots.numberedNames", false] && name.lowercase() in allNames && names.none { it.equals(name, true) }) {
            names.add(name)
        }
    }

    private fun pickBotName(): String {
        if (Settings["bots.numberedNames", false]) return "Bot $counter"
        val prefix = Settings["bots.namePrefix", ""].trim('"')
        val length = 12 - prefix.length
        val short = names.filter { it.length < length && !(worlds.shared && accountDefinitions.get("$prefix$it") != null) }
        val selected = short.randomOrNull(random) ?: names.removeAt(random.nextInt(names.size))
        names.remove(selected)
        return "$prefix$selected"
    }

    fun setAppearance(player: Player): Player {
        val male = random.nextBoolean()
        player.body.male = male
        val key = "look_hair_${if (male) "male" else "female"}"
        player.body.setLook(BodyPart.Hair, EnumDefinitions.getStruct(key, random.nextInt(0, EnumDefinitions.get(key).length), "body_look_id"))
        player.body.setLook(BodyPart.Beard, if (male) EnumDefinitions.get("look_beard_male").randomInt() else -1)
        val size = EnumDefinitions.get("character_styles").length
        val style = EnumDefinitions.getStruct("character_styles", (0 until size).random(), "character_creation_sub_style_${player.sex}_0", -1)
        val struct = StructDefinitions.get(style)
        player.body.setLook(BodyPart.Chest, struct["character_style_top"])
        player.body.setLook(BodyPart.Arms, struct["character_style_arms"])
        player.body.setLook(BodyPart.Hands, struct["character_style_wrists"])
        player.body.setLook(BodyPart.Legs, struct["character_style_legs"])
        player.body.setLook(BodyPart.Feet, struct["character_style_shoes"])
        val offset = random.nextInt(0, 8)
        player.body.setColour(BodyColour.Hair, EnumDefinitions.get("colour_hair").randomInt())
        player.body.setColour(BodyColour.Top, struct["character_style_colour_top_$offset"])
        player.body.setColour(BodyColour.Legs, struct["character_style_colour_legs_$offset"])
        player.body.setColour(BodyColour.Feet, struct["character_style_colour_shoes_$offset"])
        player.body.setColour(BodyColour.Skin, EnumDefinitions.get("character_skin").randomInt())
        player.appearance.emote = 1426
        return player
    }

    companion object {
        private const val LOOT_PENDING_TICKS = 60
        private const val CASTLE_WARS = "castle_wars"
        private val CONTENT_MANAGED_ROLES = setOf("stealing_creation", "stealing_creation_hard", "barbarian_assault")
        private val DIFFICULTIES = mapOf("easy" to "low", "mid" to "mid", "hard" to "high", "elite" to "elite")
        private val MATCH_SIZES = mapOf("1v1" to 1, "2v2" to 2, "3v3" to 3, "5v5" to 5)

        private val requests = mutableMapOf<String, Int>()
        private val connecting = mutableMapOf<String, Int>()

        /**
         * Spawns [count] more bots into [allocation], one a second, for content which decides for itself how many it needs
         */
        fun request(allocation: String, count: Int) {
            if (count <= 0) {
                return
            }
            requests[allocation] = (requests[allocation] ?: 0) + count
            if (!World.timers.contains("bot_allocations")) {
                World.timers.start("bot_allocations")
            }
        }

        /**
         * Bots of [allocation] still waiting to be spawned
         */
        fun requested(allocation: String): Int = (requests[allocation] ?: 0) + (connecting[allocation] ?: 0)

        fun cancelRequests() = requests.clear()

        fun cancelRequests(allocation: String) {
            requests.remove(allocation)
        }

        private val NUMBERED_NAME = Regex("Bot \\d+")
    }
}
