package content.entity.combat

import content.area.troll_country.god_wars_dungeon.zaros.Nex
import content.area.wilderness.Wilderness
import content.area.wilderness.inPvp
import content.area.wilderness.inSingleCombat
import content.area.wilderness.inWilderness
import content.bot.isStandIn
import content.entity.combat.hit.Hit
import content.entity.combat.hit.directHit
import content.entity.player.equip.Equipment
import content.minigame.barbarian_assault.PenanceAttackers
import content.minigame.castle_wars.CastleWars
import content.minigame.duel_arena.Duel
import content.minigame.duel_arena.DuelStage
import content.minigame.duel_arena.duel
import content.minigame.stealing_creation.StealingCreation
import content.skill.construction.HouseOubliette.Companion.familiarMayAttackTentacle
import content.skill.magic.spell.spell
import content.skill.melee.weapon.combatStyle
import content.skill.ranged.ammo
import content.skill.slayer.categories
import content.skill.summoning.isFamiliar
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import net.pearx.kasechange.toTitleCase
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.variable.hasClock
import world.gregs.voidps.engine.data.Settings
import world.gregs.voidps.engine.data.definition.NPCDefinitions
import world.gregs.voidps.engine.entity.character.Character
import world.gregs.voidps.engine.entity.character.mode.PauseMode
import world.gregs.voidps.engine.entity.character.mode.combat.CombatApi
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.mode.interact.InteractOption
import world.gregs.voidps.engine.entity.character.npc.NPC
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.Players
import world.gregs.voidps.engine.entity.character.player.combatLevel
import world.gregs.voidps.engine.entity.character.player.equip.equipped
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.item.Item
import world.gregs.voidps.network.login.protocol.visual.update.player.EquipSlot

object Target {
    fun attackable(source: Character, target: Character, message: Boolean = true, deathPrayer: Boolean = false): Boolean {
        if (target is NPC) {
            val tentacle = target.id == "poh_tentacle"
            if (tentacle && !familiarMayAttackTentacle(source, target)) return false
            if (target.id.startsWith("door_support") && NPCDefinitions.get(target.id).options[1] == "Destroy") {
                return true
            }
            if (source is Player && !CombatApi.canAttack(source, target)) {
                return false
            }
            // The guild's ownership, defender and paid-entry checks apply to a
            // controlled familiar too; otherwise it could bypass a player-only check.
            if (source is NPC &&
                source.ownerIndex != -1 &&
                (target.id.startsWith("animated_") && target.id.endsWith("_armour") || target.id.startsWith("cyclopse_") || target.id == "cyclossus")
            ) {
                val owner = Players.indexed(source.ownerIndex) ?: return false
                if (!CombatApi.canAttack(owner, target)) return false
            }
            if (source is Player && target.ownerIndex == source.index) {
                if (message) source.message("You can't attack your own familiar.")
                return false
            }
            if (source is Player && target.contains("owner")) {
                val owner = target.get<String>("owner")
                if (source.accountName != owner) {
                    source.message("Someone else is fighting that.")
                    return false
                }
            }
            if (source is Player && target.isFamiliar) {
                val team = CastleWars.playingTeam(source)
                val owner = Players.indexed(target.ownerIndex)
                if (team != null && owner != null && CastleWars.playingTeam(owner) == team) {
                    // https://youtu.be/yWkyD0WOJK8?t=254
                    if (message) source.message("${team.toTitleCase()} wants you to kill your enemies' familiars instead!")
                    return false
                }
            }
            if ((source.spell == "bind" || source.spell == "snare" || source.spell == "entangle") && target.id.endsWith("_impling")) {
                return true
            }
            if (source is Player) {
                if (!target.def(source).options.contains("Attack")) {
                    return false
                }
            } else if (target.ownerIndex == -1 && !target.def.options.contains("Attack") && !tentacle) {
                // A familiar's base form deliberately has no "Attack" option (its owner can't click
                // it) yet npcs must still fight back against one - combat() re-validates every tick.
                return false
            }
            if (target.mode == PauseMode) {
                return false
            }
            if (target.index == -1) {
                return false
            }
            if (NPCs.indexed(target.index) == null) {
                return false
            }
        }
        if (source.tile.level != target.tile.level) {
            return false
        }
        if ((source.dead && !deathPrayer) || target.dead || source["logged_out", false] || target["logged_out", false]) {
            return false
        }
        val duel = duel(source) ?: duel(target)
        if (duel != null) {
            return duelAttackable(duel, source, target, message)
        }
        if (source is NPC && target is Player && StealingCreation.controller(target) != null && (target.hasClock("stealing_creation_kiln_protection") || StealingCreation.safe(target) || target["stealing_creation_fog", false])) return false
        // A clay familiar follows its owner's team and arena restrictions.
        val sourcePlayer = if (source is Player) source else (source as? NPC)?.let { Players.indexed(it.ownerIndex) }
        val targetPlayer = if (target is Player) target else (target as? NPC)?.let { Players.indexed(it.ownerIndex) }
        if (sourcePlayer != null &&
            targetPlayer != null &&
            (StealingCreation.controller(sourcePlayer) != null || StealingCreation.controller(targetPlayer) != null)
        ) {
            return stealingCreationAttackable(sourcePlayer, targetPlayer, message)
        }
        if (source is Player && target is Player) {
            val sourceTeam = CastleWars.playingTeam(source)
            val targetTeam = CastleWars.playingTeam(target)
            if (sourceTeam != null || targetTeam != null) {
                return castleWarsAttackable(source, sourceTeam, targetTeam, message)
            }
            if (!Settings["combat.pvp", true]) {
                if (message) source.message("Player-vs-player has been disabled in this world.")
                return false
            }
            if (!source.inPvp && !source.inWilderness) {
                if (message) source.message("You can only attack players in a player-vs-player area.")
                return false
            }
            if (!target.inPvp && !target.inWilderness) {
                if (message) source.message("That player is not in the wilderness.")
                return false
            }
            if (target.inWilderness) {
                val range = Wilderness.combatRange(source)
                if (target.combatLevel !in range) {
                    if (message) {
                        source.message("Your level difference is too great!")
                        source.message("You need to move deeper into the Wilderness.")
                    }
                    return false
                }
            }
        }
        if ((isNechryael(target.attacker) && target.attacker == this) || isDeathSpawn(source) || isDeathSpawn(target.attacker) || isDeathSpawn(source.attacker)) {
            return true
        }
        // If the target I'm trying to attack is already in combat and I am not the attacker
        if (target.inSingleCombat && target.underAttack && target.attacker != source) {
            if (message) {
                if (target is NPC) {
                    (source as? Player)?.message("Someone else is fighting that.")
                } else {
                    (source as? Player)?.message("That player is already under attack.")
                }
            }
            return false
        }
        // If I am already in combat and my attempted target is not my attacker
        if (source.inSingleCombat && source.underAttack && source.attacker != target) {
            if (message) (source as? Player)?.message("You are already in combat.")
            return false
        }
        // PVP area, slayer requirements, in combat etc..
        return true
    }

    /**
     * Only the other team can be attacked, and not while they're safe in their own base or barriers, using a kiln, or hidden in fog from range
     * https://runescape.wiki/w/Stealing_Creation?oldid=5087110#Combat
     */
    private fun stealingCreationAttackable(source: Player, target: Player, message: Boolean): Boolean {
        val sourceTeam = StealingCreation.team(source)
        val targetTeam = StealingCreation.team(target)
        if (sourceTeam == null || targetTeam == null || StealingCreation.controller(source) != StealingCreation.controller(target)) {
            if (message) source.message("You can only attack players taking part in the game.") // TODO proper message
            return false
        }
        if (sourceTeam == targetTeam) {
            if (message) source.message("That player is on your side. Don't attack them!")
            return false
        }
        if (target.hasClock("stealing_creation_kiln_protection")) {
            if (message) source.message("The magic of the creation kiln is protecting that player for the moment.")
            return false
        }
        if (StealingCreation.safe(target)) {
            if (message) source.message("That player is protected at the moment.") // TODO proper message
            return false
        }
        if (source["stealing_creation_fog", false]) {
            if (message) source.message("You can't attack from a hiding area. It would give your position away.")
            return false
        }
        if (target["stealing_creation_fog", false]) {
            if (message) source.message("You can't see your target through the fog.") // TODO proper message
            return false
        }
        return true
    }

    private fun duel(character: Character): Duel? = dueller(character)?.duel

    /**
     * The player, or the familiar's owner
     */
    private fun dueller(character: Character): Player? {
        if (character is Player) {
            return character
        }
        val owner = (character as? NPC)?.ownerIndex ?: return null
        if (owner < 0) {
            return null
        }
        return Players.indexed(owner)
    }

    /**
     * Duellers and their familiars can only fight each other, and only once the countdown has finished
     */
    private fun duelAttackable(duel: Duel, source: Character, target: Character, message: Boolean): Boolean {
        val attacker = dueller(source)
        val defender = dueller(target)
        if (attacker == null || defender == null || duel.opponent(attacker) != defender || attacker.duel != duel) {
            if (message) (source as? Player)?.message("You can only attack your opponent!")
            return false
        }
        if (duel.stage != DuelStage.Fighting) {
            if (message) (source as? Player)?.message("The duel hasn't started yet.")
            return false
        }
        if ((source is NPC || target is NPC) && !duel.hasRule("summoning")) {
            return false
        }
        return true
    }

    /**
     * Cheap pre-check for scanning many players: false when [attackable] would reject [source] attacking
     * every other player, so callers can skip the per-candidate checks entirely (e.g. idle bots in a lobby).
     * Must stay in step with the player-vs-player rules in [attackable].
     */
    fun canAttackPlayers(source: Player): Boolean {
        if (source.dead || source["logged_out", false]) {
            return false
        }
        // Castle wars games have their own rules per target
        if (CastleWars.playingTeam(source) != null || StealingCreation.controller(source) != null || source.duel != null) {
            return true
        }
        if (!Settings["combat.pvp", true]) {
            return false
        }
        return source.inPvp || source.inWilderness
    }

    /**
     * The castle wars team [source] is playing for, [attackable] is always false for players on it.
     * Lets scans skip team-mates without the full check.
     */
    fun alliedTeam(source: Player): String? = CastleWars.playingTeam(source)

    /**
     * Players in a Castle Wars game can only fight the opposing team
     */
    private fun castleWarsAttackable(source: Player, sourceTeam: String?, targetTeam: String?, message: Boolean): Boolean {
        if (sourceTeam == null || targetTeam == null) {
            if (message) {
                source.message("You can only attack players taking part in the game.") // TODO proper message
            }
            return false
        }
        if (sourceTeam == targetTeam) {
            if (message) {
                // https://youtu.be/UUiSohxhRuw?t=94
                source.message("${sourceTeam.toTitleCase()} wants you to kill your enemies!")
            }
            return false
        }
        return true
    }

    fun isDeathSpawn(target: Character?) = target is NPC && target.id == "death_spawn"

    fun isNechryael(target: Character?) = target is NPC && target.id == "nechryael"

    fun isDemon(target: Character) = target is NPC && target.categories.contains("demons")

    fun isVampyre(target: Character) = target is NPC && target.categories.contains("vampyres")

    fun isShade(target: Character): Boolean = target is NPC && target.categories.contains("shades")

    fun isKalphite(target: Character): Boolean = target is NPC && target.categories.contains("kalphites")

    fun isDragon(target: Character): Boolean = target is NPC && target.categories.contains("dragons")

    fun isMetalDragon(target: Character): Boolean = target is NPC && (target.id == "bronze_dragon" || target.id == "iron_dragon" || target.id == "steel_dragon")

    // TODO other staves and npcs
    fun isFirey(target: Character): Boolean {
        if (target is Player) {
            return target.equipped(EquipSlot.Weapon).id == "staff_of_fire"
        } else if (target is NPC) {
            return target.categories.contains("dragons") || target.id.startsWith("fire_elemental") || target.id.startsWith("fire_giant") || target.id.startsWith("pyrefiend")
        }
        return false
    }

    /**
     * Damage caps which Guthans doesn't work on
     * E.g. Kurask & Turoth
     */
    fun damageModifiers(source: Character, target: Character, type: String, weapon: Item, damage: Int): Int {
        if (source is NPC) {
            if (target is Player) {
                val hat = target.equipped(EquipSlot.Hat).id
                if (source.id == "banshee" && !Equipment.isEarmuffs(hat)) {
                    return 80
                } else if (source.id == "aberrant_spectre" && !Equipment.isNosePeg(hat)) {
                    return 160
                }
            }
            if (source.id == "corporeal_beast" && (Hit.meleeType(type) || type == "magic")) {
                if (target is Player && Equipment.isCorpbaneWeapon(weapon.id) && target.combatStyle == "stab") {
                    return damage
                }
                return damage / 2
            }
        }
        return damage
    }

    /**
     * Limits maximum amount of damage on NPCs (while still allowing Guthans to work)
     */
    fun damageLimitModifiers(source: Character, target: Character, damage: Int, type: String = "", weapon: Item = Item.EMPTY, spell: String = ""): Int = when (target) {
        is NPC if (target.id == "nex" || target.def["combat_def", ""] == "nex_mage") -> Nex.damage(source, target, damage, type)
        is NPC if source is Player && (target.id.startsWith("penance_fighter_wave_") || target.id.startsWith("penance_ranger_wave_")) -> PenanceAttackers.damage(source, damage, type, spell)
        is NPC if (target.id.startsWith("turoth") || target.id.startsWith("kurask")) -> when {
            type == "magic" && spell != "magic_dart" -> 0
            type == "range" && source.ammo != "broad_tipped_bolts" && source.ammo != "broad_arrows" -> 0
            Hit.meleeType(type) && !weapon.id.startsWith("leaf_bladed") -> 0
            else -> damage
        }
        is NPC if target.id.startsWith("frost_dragon") && target.hasClock("orb_protection") && type != "deflect" -> {
            source.directHit(damage, "deflect", source = target)
            0
        }
        is NPC if target.id == "harpie_bug_swarm" && source is Player && source.equipped(EquipSlot.Shield).id != "lit_bug_lantern" -> 0
        is NPC if target.id.startsWith("pheasant") -> target.levels.get(Skill.Constitution)
        is NPC if target.def.contains("damage_cap") -> damage.coerceAtMost(target.def["damage_cap"])
        is NPC if target.def.contains("immune_death") -> damage.coerceAtMost(target.levels.get(Skill.Constitution) - 10)
        is NPC if target.id.endsWith("_impling") -> 0
        is NPC if (target.id == "spined_larupia" || target.id == "horned_graahk" || target.id == "sabre_toothed_kyatt") -> 0
        else -> damage
    }
}

internal var Character.target: Character?
    get() = get("target")
    set(value) {
        if (value != null) {
            set("target", value)
        } else {
            clear("target")
        }
    }

val Character.inCombat: Boolean
    get() = attacking || underAttack

val Character.attacking: Boolean
    get() = mode is CombatMovement || mode is InteractOption && (mode as InteractOption).option == "Attack"

val Character.underAttack: Boolean
    get() = hasClock("under_attack")

var Character.attacker: Character?
    get() = get("attacker")
    set(value) {
        if (value == null) {
            clear("attacker")
        } else {
            set("attacker", value)
        }
    }

var Character.attackers: MutableList<Character>
    get() = getOrPut("attackers") { ObjectArrayList() }
    set(value) = set("attackers", value)

var Character.damageDealers: MutableMap<Character, Int>
    get() = getOrPut("damage_dealers") { Object2IntOpenHashMap() }
    set(value) = set("damage_dealers", value)

val Character.killer: Character?
    get() = damageDealers.filterKeys { !standIn(it) }.maxByOrNull { it.value }?.key

/**
 * Bots making up the numbers and their familiars don't take kills from real players
 */
private fun standIn(character: Character): Boolean = when (character) {
    is Player -> character.isStandIn
    is NPC -> character.ownerIndex != -1 && Players.indexed(character.ownerIndex)?.isStandIn == true
    else -> false
}
