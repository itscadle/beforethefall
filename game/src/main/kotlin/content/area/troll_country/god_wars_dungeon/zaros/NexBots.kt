package content.area.troll_country.god_wars_dungeon.zaros

import content.bot.Bot
import content.bot.BotCommands
import content.bot.BotManager
import content.bot.allocation.BotProvisioner
import content.bot.allocation.BotSpawns
import content.bot.behaviour.condition.BotEquipmentSetup
import content.bot.behaviour.condition.BotInventorySetup
import content.bot.behaviour.loadout.addBotItem
import content.bot.behaviour.loadout.botItem
import content.bot.bot
import content.bot.isBot
import content.bot.isStandIn
import content.entity.player.bank.BankDeposit
import content.skill.magic.jewellery.teleport
import content.skill.summoning.ensureBeastOfBurdenInventory
import content.skill.summoning.follower
import world.gregs.voidps.engine.GameLoop
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.command.adminCommand
import world.gregs.voidps.engine.client.ui.InterfaceApi
import world.gregs.voidps.engine.client.ui.ItemOption
import world.gregs.voidps.engine.data.AccountManager
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.beastOfBurden
import world.gregs.voidps.engine.inv.clear
import world.gregs.voidps.engine.inv.equipment
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.engine.inv.transact.operation.AddItemLimit.addToLimit
import world.gregs.voidps.engine.queue.queue
import world.gregs.voidps.engine.timer.Timer
import world.gregs.voidps.engine.timer.toTicks
import java.util.concurrent.TimeUnit

/** What the stand-ins need outside of the native Nex encounter action. */
class NexBots : Script {
    private var lastFilled = Int.MIN_VALUE / 2
    private val leaving = mutableListOf<Bot>()

    init {
        adminCommand("nex_loadout", desc = "Bank everything you have on you and get the gear, supplies and pack yak bots use against Nex", handler = ::loadout)
        worldTimerStart(TIMER) { TimeUnit.SECONDS.toTicks(1) }
        worldSpawn {
            manual = false
            lastFilled = Int.MIN_VALUE / 2
            leaving.clear()
            startIfEnabled()
        }
        settingsReload { startIfEnabled() }
        entered("zaros_chamber") {
            if (isStandIn && !dead && bot in get<BotManager>().bots) restock(this)
        }
        playerDeath {
            if (isStandIn && bot.allocation == ALLOCATION) {
                if (tile in Areas["nex_chamber"]) this["nex_bot_sit_out"] = true
                it.dropItems = false
                it.teleport = Areas["zaros_chamber_teleport"].random()
                beastOfBurden.clear()
                val account = accountName
                World.queue("nex_restock_$account", initialDelay = 10) {
                    val player = Players.findByAccount(account) ?: return@queue
                    if (player.isStandIn && !player.dead) restock(player)
                }
            }
        }
        worldTimerTick(TIMER) {
            maintain()
            Timer.CONTINUE
        }
    }

    private fun startIfEnabled() {
        if (manual || (BotSpawns.getOrNull(ALLOCATION)?.count ?: 0) > 0) {
            if (!World.timers.contains(TIMER)) World.timers.start(TIMER)
        }
    }

    private fun restock(player: Player) {
        val bot = player.bot
        if (bot.allocation != ALLOCATION) return
        val allocation = BotSpawns.getOrNull(ALLOCATION) ?: return
        val role = allocation.role(bot.role ?: return) ?: return
        val manager = get<BotManager>()
        BotProvisioner(manager::activity).restore(bot, role, allocation.config.starterItems)
    }

    private fun maintain() {
        val allocation = BotSpawns.getOrNull(ALLOCATION) ?: return
        val manager = get<BotManager>()
        val accounts = get<AccountManager>()
        leaving.removeIf { it.player["logged_out", false] || Players.indexed(it.player.index) != it.player }
        for (bot in leaving.toList()) {
            val player = bot.player
            if (player.dead || player.delayed) continue
            if (player.tile !in Areas["zaros_chamber"]) {
                player.teleport(Areas["zaros_chamber_teleport"].random(), "modern", force = true)
                continue
            }
            Script.launch { accounts.logout(player, true) }
        }
        val members = manager.bots.filter { it.allocation == ALLOCATION && it.standIn }
        if (manual) return
        val realPlayers = allocation.config.fillAreas.sumOf { id ->
            val area = Areas[id]
            area.toZones().sumOf { zone -> Players.at(zone).count { !it.isBot && it.tile in area } }
        }
        val desired = when {
            allocation.count <= 0 -> 0
            realPlayers > 0 -> {
                lastFilled = GameLoop.tick
                (allocation.count - realPlayers).coerceAtLeast(0)
            }
            GameLoop.tick - lastFilled < STAND_IN_TICKS -> members.size
            else -> 0
        }
        val pending = BotCommands.requested(ALLOCATION)
        val short = desired - members.size - pending
        if (short > 0) BotCommands.request(ALLOCATION, short)
        if (short < 0) BotCommands.cancelRequests(ALLOCATION)
        val bank = Areas["zaros_chamber"]
        members.sortedWith(compareBy({ it.tile !in bank }, { it.player.inventory.count }))
            .take((members.size - desired).coerceAtLeast(0))
            .forEach { bot ->
                if (manager.remove(bot)) {
                    bot.player.beastOfBurden.clear()
                    leaving.add(bot)
                }
            }
    }

    private suspend fun loadout(player: Player, @Suppress("UNUSED_PARAMETER") args: List<String>) {
        for (carried in listOf(player.inventory, player.equipment)) {
            for (index in carried.indices) {
                val item = carried[index]
                if (item.isNotEmpty()) BankDeposit.deposit(player, carried, item, item.amount, index, check = false)
            }
            if (!carried.isEmpty()) return
        }
        NexKit.equip(player)
        if (player.follower == null) {
            InterfaceApi.itemOption(player, ItemOption(Item("pack_yak_pouch"), player.inventory.indexOf("pack_yak_pouch"), "inventory", "Summon"))
        }
        player.queue("nex_loadout", 3) {
            if (follower?.id == "pack_yak_familiar") NexKit.fillFamiliar(this)
        }
    }

    companion object {
        private const val ALLOCATION = "nex"
        private const val TIMER = "nex_stand_ins"
        private const val STAND_IN_TICKS = 200
        private var manual = false

        fun manualSpawn(count: Int) {
            manual = true
            BotCommands.request(ALLOCATION, count.coerceAtLeast(0))
            if (!World.timers.contains(TIMER)) World.timers.start(TIMER)
        }

        fun clearManual() {
            manual = false
        }
    }
}

/** The same original 634 loadout is used by the allocation and the admin test command. */
object NexKit {
    fun equip(player: Player) {
        val setup = requireNotNull(get<BotManager>().activity("nex_team")).setup
        for (condition in setup) {
            when (condition) {
                is BotEquipmentSetup -> player.equipment.transaction {
                    for ((slot, item) in condition.items) {
                        set(slot.index, botItem(item.ids.first(), item.min ?: 1))
                    }
                }
                is BotInventorySetup -> player.inventory.transaction {
                    for (item in condition.items) addBotItem(item.ids.first(), item.min ?: 1)
                }
                else -> Unit
            }
        }
    }

    fun fillFamiliar(player: Player) {
        player.ensureBeastOfBurdenInventory()
        player.beastOfBurden.transaction {
            for ((id, amount) in listOf("super_restore_4" to 9, "saradomin_brew_4" to 21)) {
                val missing = amount - inventory.count(id)
                if (missing > 0) addToLimit(id, missing)
            }
        }
    }
}
