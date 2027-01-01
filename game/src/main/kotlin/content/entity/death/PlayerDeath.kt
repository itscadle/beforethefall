package content.entity.death

import content.area.misthalin.lumbridge.church.Gravestone
import content.area.wilderness.inFullPvp
import content.area.wilderness.inMultiCombat
import content.bot.isBot
import content.entity.combat.*
import content.entity.combat.Target
import content.entity.combat.hit.directHit
import content.entity.gfx.areaGfx
import content.entity.player.combat.special.MAX_SPECIAL_ATTACK
import content.entity.player.combat.special.specialAttackEnergy
import content.entity.player.effect.energy.MAX_RUN_ENERGY
import content.entity.player.effect.energy.runEnergy
import content.entity.player.equip.DragonfireShield
import content.entity.player.inv.item.tradeable
import content.entity.player.kept.ItemsKeptOnDeath
import content.entity.player.logEvent
import content.entity.proj.shoot
import content.minigame.castle_wars.CastleWars
import content.quest.instance
import content.quest.instanceLogout
import content.skill.prayer.getActivePrayerVarKey
import content.skill.prayer.praying
import content.skill.summoning.dismissFamiliar
import content.skill.summoning.follower
import content.skill.summoning.updateFamiliarInterface
import content.social.trade.lend.Loan
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.clearHinted
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.data.definition.ItemDefinitions
import world.gregs.voidps.engine.data.definition.NPCDefinitions
import world.gregs.voidps.engine.entity.character.Character
import world.gregs.voidps.engine.entity.character.Death
import world.gregs.voidps.engine.entity.character.jingle
import world.gregs.voidps.engine.entity.character.mode.Follow
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.isAdmin
import world.gregs.voidps.engine.entity.character.player.name
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.engine.entity.item.floor.FloorItems
import world.gregs.voidps.engine.event.AuditLog
import world.gregs.voidps.engine.inv.*
import world.gregs.voidps.engine.map.Spiral
import world.gregs.voidps.engine.queue.strongQueue
import world.gregs.voidps.engine.timer.toTicks
import world.gregs.voidps.type.Direction
import world.gregs.voidps.type.Distance
import world.gregs.voidps.type.Tile
import world.gregs.voidps.type.Zone
import world.gregs.voidps.type.random
import java.util.concurrent.TimeUnit

class PlayerDeath : Script {
    private val maxNpcSize by lazy { NPCDefinitions.definitions.maxOf { it.size } }

    val respawnTile: Tile
        get() = Tile(Settings["world.home.x", 0], Settings["world.home.y", 0], Settings["world.home.level", 0])

    init {
        levelChanged(Skill.Constitution) { _, _, to ->
            if (to > 0 || queue.contains("death")) {
                return@levelChanged
            }
            // The queued death action runs after combat cleanup, which can clear the target.
            val deathOpponent = attacker.takeIf { underAttack } ?: target
            dead = true
            // Timer cleanup clears the skull and active prayer book before loot is dropped.
            val protectedCount = ItemsKeptOnDeath.protectedCount(this)
            val onDeath = Death.killed(this@levelChanged)
            val inCastleWars = !onDeath.dropItems && CastleWars.playingTeam(this) != null
            strongQueue("death") {
                steps.clear()
                val dealer = damageDealers.maxByOrNull { it.value }
                val killer = dealer?.key
                AuditLog.event(this, "died", tile, killer)
                if (killer is Player) {
                    killer.logEvent("I killed $name.", "I killed the player $name.")
                }
                while (true) {
                    instructions.tryReceive().getOrNull() ?: break
                }
                val tile = tile.copy()
                set("death_tile", tile)
                deathPrayers(this, deathOpponent)
                message("Oh dear, you are dead!")
                anim("human_death")
                queue.clear()
                clearHinted()
                delay(5)
                clearAnim()
                attackers.clear()
                damageDealers.clear()
                jingle("death")
                val borrowed: String? = get("borrowed_item")
                if (borrowed != null && beastOfBurden.contains(borrowed)) {
                    Loan.returnLoan(this)
                }
                val retainedFamiliar = if (inCastleWars) follower else null
                if (retainedFamiliar != null) {
                    timers.stopAllExcept(setOf("familiar_timer", "summoning_drain", "forage", "familiar_heal"))
                } else {
                    timers.stopAll()
                }
                softTimers.stopAll()
                clear(getActivePrayerVarKey())
                if (!inCastleWars) {
                    dismissFamiliar()
                }
                if (onDeath.dropItems) {
                    // Instance exit tile only applies while actually inside one; a leftover
                    // value would send the grave and every dropped item to that old tile.
                    val tile = if (instance() != null) instanceLogout() ?: tile else tile
                    dropItems(this, killer, tile, protectedCount)
                }
                if (contains("borrowed_item")) {
                    softTimers.start("borrow_message", true)
                }
                if (contains("lend_timeout")) {
                    softTimers.start("loan_message", true)
                }
                levels.clear()
                runEnergy = MAX_RUN_ENERGY
                if (onDeath.teleport != null) {
                    tele(onDeath.teleport!!)
                } else {
                    tele(respawnTile)
                }
                if (inCastleWars) {
                    specialAttackEnergy = MAX_SPECIAL_ATTACK
                    if (retainedFamiliar != null && follower === retainedFamiliar && !retainedFamiliar.dead) {
                        retainedFamiliar.tele(tile, clearMode = false)
                        retainedFamiliar.clearWatch()
                        retainedFamiliar.mode = Follow(retainedFamiliar, this)
                        updateFamiliarInterface()
                    }
                    if (CastleWars.playingTeam(this) != null) {
                        softTimers.startIfAbsent("castle_wars_start_room")
                    }
                }
                face(Direction.SOUTH, update = false)
                dead = false
            }
        }
    }

    fun dropItems(player: Player, killer: Character?, tile: Tile, protectedCount: Int = ItemsKeptOnDeath.protectedCount(player)) {
        if (player.isAdmin()) {
            return
        }
        if (!Settings["combat.dropItemsOnDeath", true]) {
            return
        }
        val items = ItemsKeptOnDeath.getAllOrdered(player)
        val kept = ItemsKeptOnDeath.kept(player, items, protectedCount)

        // Remove kept so they aren't dropped
        for (item in kept) {
            if (player.inventory.remove(item.id, item.amount) || player.equipment.remove(item.id, item.amount)) {
                continue
            }
        }

        // A protected loan is already out of the drop inventories. Never drop or cash out a lost copy.
        val borrowed: String? = player["borrowed_item"]
        if (borrowed != null && (player.inventory.contains(borrowed) || player.equipment.contains(borrowed))) {
            Loan.returnLoan(player)
        }

        // Only the shields being dropped lose their charges, a protected one stays charged
        DragonfireShield.releaseCharges(player)

        // Only a player kill in full PvP bypasses the grave and assigns loot to the killer.
        val pvpDrop = player.inFullPvp
        val time = when {
            pvpDrop && killer is Player -> 0
            tile in Areas["corporeal_beasts_lair"] -> TimeUnit.SECONDS.toTicks(210)
            else -> Gravestone.spawn(player, tile)
        }
        // Drop everything
        drop(player, Item("bones"), tile, pvpDrop, killer, time)
        drop(player, player.inventory, tile, pvpDrop, killer, time)
        drop(player, player.equipment, tile, pvpDrop, killer, time)
        // Clear everything
        player.inventory.clear()
        player.equipment.clear()

        // Return kept items
        for (item in kept) {
            AuditLog.event(player, "kept", item)
            if (item.rawValue() != item.amount) {
                player.inventory.transaction { set(player.inventory.freeIndex(), item) }
            } else {
                player.inventory.add(item.id, item.amount)
            }
        }
    }

    fun drop(player: Player, inventory: Inventory, tile: Tile, inWilderness: Boolean, killer: Character?, time: Int) {
        for (item in inventory.items) {
            if (item.isEmpty() || item.def.lent) {
                continue
            }
            drop(player, item, tile, inWilderness, killer, time)
        }
    }

    fun drop(
        player: Player,
        item: Item,
        tile: Tile,
        inWilderness: Boolean,
        killer: Character?,
        time: Int,
    ) {
        AuditLog.event(player, "lost", item)
        if (inWilderness && killer is Player) {
            // PvP bot kills: drops stay private to the killer until despawn — never revealed to others.
            // Real players keep the standard 180-tick private window before becoming public loot.
            val reveal = if (player.isBot) FloorItems.NEVER else 180
            if (item.tradeable) {
                FloorItems.add(tile, item.id, item.amount, charges = charges(item) ?: 0, revealTicks = reveal, disappearTicks = 240, owner = killer)
            } else {
                FloorItems.add(tile, "coins", item.amount * item.def.cost, revealTicks = reveal, disappearTicks = 240, owner = killer)
            }
        } else {
            FloorItems.add(tile, item.id, item.amount, charges = charges(item) ?: 0, revealTicks = time, disappearTicks = time + 60, owner = player)
        }
    }

    /**
     * The charges [item] holds in its amount, which would be lost if only its id and amount were carried over
     */
    private fun charges(item: Item): Int? = if (ItemDefinitions.chargeable(item.def)) item.charges() else null

    // TODO get correct graphic heights, delays and curves

    /**
     * Death prayers use the explicit deathPrayer combat exception without reviving the source.
     */
    fun deathPrayers(source: Player, opponent: Character?) {
        if (!source.praying("retribution") && !source.praying("wrath")) {
            return
        }
        retribution(source, opponent)
        wrath(source, opponent)
    }

    fun retribution(source: Player, opponent: Character?) {
        if (!source.praying("retribution")) {
            return
        }
        source.gfx("retribution")
        val maxHit = (source.levels.getMax(Skill.Prayer) * 2.5).toInt()
        for (direction in Direction.all) {
            val tile = source.tile.add(direction)
            if (source.inMultiCombat) {
                hitCharacters(tile, source, maxHit)
            } else if (opponent?.tile == tile && Target.attackable(source, opponent, message = false, deathPrayer = true)) {
                opponent.directHit(source, random.nextInt(maxHit), deathPrayer = true)
            }
            source.shoot("retribution_splash", tile, height = 30, endHeight = 30)
        }
    }

    fun wrath(source: Player, opponent: Character?) {
        if (!source.praying("wrath")) {
            return
        }
        source.gfx("wrath")
        for (direction in Direction.all) {
            val inner = source.tile.add(direction)
            val outer = inner.add(direction)
            source.shoot("wrath_shoot", outer, height = 10, endHeight = 0)
            if (direction.isDiagonal()) {
                areaGfx("wrath_splash", inner, delay = 30)
            }
            areaGfx("wrath_splash", outer, delay = 10)
        }
        val maxHit = (source.levels.getMax(Skill.Prayer) * 2.5).toInt()
        if (source.inMultiCombat) {
            for (tile in Spiral.spiral(source.tile, 2)) {
                hitPlayers(tile, source, maxHit)
            }
            // NPC zone membership uses the south-west anchor, not the whole footprint.
            val min = source.tile.copy(x = (source.tile.x - maxNpcSize - 1).coerceAtLeast(0), y = (source.tile.y - maxNpcSize - 1).coerceAtLeast(0)).zone
            val max = source.tile.copy(x = (source.tile.x + 2).coerceAtMost(0x3fff), y = (source.tile.y + 2).coerceAtMost(0x3fff)).zone
            for (x in min.x..max.x) {
                for (y in min.y..max.y) {
                    for (npc in NPCs.at(Zone(x, y, source.tile.level))) {
                        if (withinWrath(source, npc) && Target.attackable(source, npc, message = false, deathPrayer = true)) {
                            npc.directHit(source, Target.damageLimitModifiers(source, npc, random.nextInt(maxHit)), deathPrayer = true)
                        }
                    }
                }
            }
        } else {
            if (opponent == null) return
            if (withinWrath(source, opponent) && Target.attackable(source, opponent, message = false, deathPrayer = true)) {
                opponent.directHit(source, Target.damageLimitModifiers(source, opponent, random.nextInt(maxHit)), deathPrayer = true)
            }
        }
    }

    private fun withinWrath(source: Player, target: Character): Boolean = source.tile.within(Distance.nearest(target.tile, target.size, target.size, source.tile), 2)

    private fun hitPlayers(tile: Tile, source: Player, maxHit: Int) {
        for (player in Players.at(tile)) {
            if (Target.attackable(source, player, message = false, deathPrayer = true)) {
                player.directHit(source, random.nextInt(maxHit), deathPrayer = true)
            }
        }
    }

    fun hitCharacters(tile: Tile, source: Player, maxHit: Int) {
        hitPlayers(tile, source, maxHit)
        for (npc in NPCs.at(tile)) {
            if (Target.attackable(source, npc, message = false, deathPrayer = true)) {
                npc.directHit(source, Target.damageLimitModifiers(source, npc, random.nextInt(maxHit)), deathPrayer = true)
            }
        }
    }
}
