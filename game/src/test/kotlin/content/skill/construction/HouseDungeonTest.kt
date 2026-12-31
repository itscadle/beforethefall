package content.skill.construction

import FakeRandom
import WorldTest
import containsMessage
import content.entity.combat.Target
import content.entity.obj.door.Door
import content.quest.instance
import content.quest.joinInstance
import content.skill.construction.House.Companion.leaveHouse
import content.skill.construction.HouseChallenge.Companion.guarded
import content.skill.construction.HouseChallenge.Companion.startChallenge
import content.skill.construction.HouseChallenge.Companion.stopChallenge
import content.skill.construction.HouseGrid.DUNGEON_LEVEL
import content.skill.construction.HouseGrid.GROUND_LEVEL
import content.skill.construction.HouseGrid.START_ROOM
import content.skill.construction.HouseGrid.roomPosition
import content.skill.construction.HouseGrid.roomZone
import content.skill.construction.HouseHotspots.addHouseFurniture
import content.skill.construction.HouseRooms.addHouseRoom
import content.skill.construction.HouseRooms.removeHouseRoom
import content.skill.summoning.follower
import content.skill.summoning.summonFamiliar
import dialogueContinue
import dialogueOption
import intEntry
import objectOption
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import world.gregs.voidps.engine.client.ui.dialogue
import world.gregs.voidps.engine.client.ui.hasOpen
import world.gregs.voidps.engine.data.definition.AnimationDefinitions
import world.gregs.voidps.engine.data.definition.NPCDefinitions
import world.gregs.voidps.engine.data.definition.RenderEmoteDefinitions
import world.gregs.voidps.engine.data.definition.Tables
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.mode.interact.Interact
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.npc.NPC
import world.gregs.voidps.engine.entity.character.npc.NPCs
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.appearance
import world.gregs.voidps.engine.entity.character.player.skill.Skill
import world.gregs.voidps.engine.entity.character.player.skill.level.Level
import world.gregs.voidps.engine.entity.item.floor.FloorItems
import world.gregs.voidps.engine.entity.obj.GameObject
import world.gregs.voidps.engine.entity.obj.GameObjects
import world.gregs.voidps.engine.get
import world.gregs.voidps.engine.inv.add
import world.gregs.voidps.engine.inv.inventory
import world.gregs.voidps.type.Tile
import world.gregs.voidps.type.setRandom
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HouseDungeonTest : WorldTest() {

    private val portal = Tile(2951, 3222)
    private val exit = Tile(2953, 3224)
    private val throne = roomPosition(4, 3, GROUND_LEVEL)
    private val below = roomPosition(4, 3, DUNGEON_LEVEL)

    private fun createOwner(room: String, vararg furniture: Pair<String, String>): Player {
        val player = createPlayer(exit, "owner")
        player["house_location"] = "rimmington"
        player.addHouseRoom("garden", START_ROOM)
        player.addHouseFurniture(START_ROOM, "garden_centrepiece_space", "exit_portal")
        player.addHouseRoom(room, below)
        for ((hotspot, id) in furniture) {
            player.addHouseFurniture(below, hotspot, id)
        }
        return player
    }

    private fun Player.enterPortal(option: Int = 1) {
        objectOption(GameObjects.find(portal, "house_portal_rimmington"), "Enter")
        tickIf { dialogue == null }
        dialogueOption("line$option")
        tickIf { hasOpen("house_loading") }
    }

    private fun Player.zone(position: Int) = roomZone(instance()!!.tile.zone, position)

    private fun Player.objects(position: Int, id: String): List<GameObject> = zone(position).toCuboid().mapNotNull { GameObjects.findOrNull(it, id) }

    private fun guards(id: String): List<NPC> = NPCs.filter { it.id == id && it.contains("house_owner") }

    private fun guest(owner: Player, tile: Tile, name: String = "guest"): Player {
        val guest = createPlayer(exit, name)
        guest.experience.set(Skill.Constitution, Level.experience(99))
        guest.levels.set(Skill.Constitution, 990)
        guest.joinInstance(owner.instance()!!)
        guest["house_owner"] = owner.accountName
        guest.tele(tile)
        return guest
    }

    /**
     * Rolls the [value] for chances out of 256, highest is always a failure
     */
    private fun roll(value: Int) = setRandom(object : FakeRandom() {
        override fun nextInt(until: Int) = if (until == 256) value else 0
        override fun nextInt(from: Int, until: Int) = from
    })

    @Test
    fun `Only the trapped player's combat familiar can kill a 200 LP tentacle for bones`() {
        val owner = createOwner("oubliette", "oubliette_prison" to "bone_cage", "oubliette_floor" to "tentacle_pool")
        owner.enterPortal()
        val center = owner.zone(below).tile.add(3, 3)
        val guest = guest(owner, center)
        val spectator = guest(owner, center.addX(1), "spectator")
        guest.levels.set(Skill.Summoning, 99)
        assertTrue(guest.summonFamiliar(NPCDefinitions.get("spirit_kyatt_familiar"), restart = false))
        tick(3)
        val familiar = assertNotNull(guest.follower)
        familiar.tele(center.addY(1))
        val other = createNPC("giant_rat", center.addX(1))
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int) = if (until == 3) 0 else until - 1
            override fun nextInt(from: Int, until: Int) = if (from == 0 && until == 41) 0 else until - 1
        })
        owner.startChallenge(pvp = false)
        tickIf(10) { guest.get<NPC>("poh_active_tentacle") == null }
        val tentacle = assertNotNull(guest.get<NPC>("poh_active_tentacle"))
        tickIf(5) { NPCs.indexed(tentacle.index) !== tentacle }
        assertEquals(200, tentacle.levels.getMax(Skill.Constitution))
        assertFalse(Target.attackable(guest, tentacle, message = false))
        assertFalse(Target.attackable(spectator, tentacle, message = false))
        assertFalse(Target.attackable(other, tentacle, message = false))
        assertTrue(Target.attackable(familiar, tentacle, message = false))
        val tile = tentacle.tile
        val initial = tentacle.levels.get(Skill.Constitution)
        tickIf(12) { tentacle.levels.get(Skill.Constitution) == initial }
        assertTrue(tentacle.levels.get(Skill.Constitution) < initial, "The familiar must land ordinary combat damage.")
        tickIf(35) { FloorItems.at(tile).none { it.id == "bones" } }
        assertTrue(FloorItems.at(tile).any { it.id == "bones" }, "A real familiar kill drops bones via the normal NPC death code.")
        owner.stopChallenge()
        tick(5)
        assertTrue(NPCs.none { it.id == "poh_tentacle" && it.get<String>("poh_tentacle_victim") == guest.accountName && !it.dead })
    }

    @Test
    fun `Challenge mode swaps guards with monsters`() {
        val owner = createOwner("dungeon_corridor", "dungeon_guard_space_3" to "skeleton_guard")
        owner.enterPortal()
        assertEquals(1, owner.objects(below, "skeleton_guard").size)

        owner.startChallenge(pvp = false)
        tick()

        assertTrue(owner.objects(below, "skeleton_guard").isEmpty())
        assertTrue(owner.objects(below, "dungeon_guard_space_3").isEmpty())
        assertEquals(1, guards("poh_skeleton").size)
        assertTrue(owner.guarded(below))

        owner.stopChallenge()
        tick(2)

        assertEquals(1, owner.objects(below, "skeleton_guard").size)
        assertTrue(guards("poh_skeleton").isEmpty())
        assertFalse(owner.guarded(below))

        owner.startChallenge(pvp = false)
        tick()
        assertTrue(owner.objects(below, "skeleton_guard").isEmpty())
        assertTrue(owner.objects(below, "dungeon_guard_space_3").isEmpty())
        assertEquals(1, guards("poh_skeleton").size)
        owner.stopChallenge()
        assertEquals(1, owner.objects(below, "skeleton_guard").size)
    }

    @Test
    fun `Every guard has a monster and hidden traps come back`() {
        for (row in Tables.get("house_guards").rows()) {
            assertTrue(Tables.objList("house_furniture.${row.rowId}.objects").isNotEmpty(), row.rowId)
        }
        val owner = createOwner("dungeon_corridor", "dungeon_trap_space" to "man_trap")
        owner.enterPortal()

        owner.startChallenge(pvp = false)
        assertEquals(2, owner.objects(below, "man_trap_hidden").size)
        owner.stopChallenge()

        assertEquals(2, owner.objects(below, "man_trap").size)
    }

    @Test
    fun `Leaving the house removes its monsters`() {
        val owner = createOwner("dungeon_corridor", "dungeon_guard_space_3" to "hellhound")
        owner.enterPortal()
        owner.startChallenge(pvp = false)
        tick()

        owner.leaveHouse()
        tick(2)

        assertTrue(guards("poh_hellhound").isEmpty())
        assertFalse(owner["house_challenge_mode", false])
    }

    @Test
    fun `Dead guards don't come back or drop loot`() {
        val owner = createOwner("treasure_room", "treasure_room_monster_space" to "demon")
        owner.enterPortal()
        owner.startChallenge(pvp = false)
        tick()

        guards("poh_demon").single().levels.set(Skill.Constitution, 0)
        tick(20)

        assertFalse(owner.guarded(below))
        assertTrue(guards("poh_demon").isEmpty())
    }

    @Test
    fun `Players can only fight underground in pvp challenge mode`() {
        val owner = createOwner("dungeon_corridor")
        owner.enterPortal()
        val guest = guest(owner, owner.zone(below).tile.add(3, 3))
        tick()

        owner.startChallenge(pvp = false)
        assertFalse(guest["in_pvp", false])
        assertTrue(guest["house_dungeon", false])

        owner.startChallenge(pvp = true)
        assertTrue(guest["in_pvp", false])
        assertFalse(owner["in_pvp", false])

        guest.tele(owner.zone(START_ROOM).tile.add(3, 1))
        tick(2)
        assertFalse(guest["in_pvp", false])
        assertFalse(guest.contains("in_multi_combat"))
    }

    @Test
    fun `Several house guards acquire and attack one visitor in multicombat`() {
        val owner = createOwner("dungeon_stairs", "dungeon_guard_space" to "skeleton_guard", "dungeon_guard_space_2" to "guard_dog")
        owner.enterPortal()
        val guests = guest(owner, owner.zone(below).tile.add(3, 3))
        guests["god_mode"] = true
        tick()
        owner.startChallenge(pvp = true)
        tick()
        val monsters = guards("poh_skeleton") + guards("poh_guard_dog")
        assertEquals(2, monsters.size)
        monsters.forEach { it.huntCounter = 0 }
        var simultaneous = false
        repeat(12) {
            tick()
            simultaneous = simultaneous ||
                monsters.all { npc ->
                    when (val mode = npc.mode) {
                        is CombatMovement -> mode.target === guests
                        is Interact -> mode.target === guests
                        else -> false
                    }
                }
        }
        assertTrue(guests.contains("in_multi_combat"), "Guest at ${guests.tile}, owner=${guests["house_owner", ""]}, hp=${guests.levels.get(Skill.Constitution)}")
        assertTrue(simultaneous, "Both native guards must engage the same dungeon guest: ${monsters.map { it.mode }}")
    }

    @Test
    fun `Man trap hurts and is revealed`() {
        roll(255)
        val owner = createOwner("dungeon_corridor", "dungeon_trap_space" to "man_trap")
        owner.enterPortal()
        owner.startChallenge(pvp = false)
        val trap = owner.objects(below, "man_trap_hidden").first()
        val guest = guest(owner, trap.tile.addY(-1))
        tick()

        guest.walkTo(trap.tile)
        tick(6)

        assertEquals(900, guest.levels.get(Skill.Constitution))
        assertEquals(1, owner.objects(below, "man_trap").size)
    }

    @Test
    fun `Traps can be dodged`() {
        roll(0)
        val owner = createOwner("dungeon_corridor", "dungeon_trap_space" to "marble_trap")
        owner.enterPortal()
        owner.startChallenge(pvp = false)
        val trap = owner.objects(below, "marble_trap_hidden").first()
        val guest = guest(owner, trap.tile.addY(-1))
        tick()

        guest.walkTo(trap.tile)
        tick(6)

        assertEquals(15.0, guest.experience.get(Skill.Agility))
    }

    @Test
    fun `Traps do nothing outside of challenge mode`() {
        roll(255)
        val owner = createOwner("dungeon_corridor", "dungeon_trap_space" to "man_trap")
        owner.enterPortal()
        val trap = owner.objects(below, "man_trap").first()
        val guest = guest(owner, trap.tile.addY(-1))
        tick()

        guest.walkTo(trap.tile)
        tick(6)

        assertEquals(990, guest.levels.get(Skill.Constitution))
    }

    @Test
    fun `Teleport trap drops players into the oubliette`() {
        roll(255)
        val owner = createOwner("dungeon_corridor", "dungeon_trap_space" to "teleport_trap")
        val oubliette = roomPosition(2, 2, DUNGEON_LEVEL)
        owner.addHouseRoom("oubliette", oubliette)
        owner.enterPortal()
        owner.startChallenge(pvp = false)
        val trap = owner.objects(below, "teleport_trap_hidden").first()
        val guest = guest(owner, trap.tile.addY(-1))
        tick()

        guest.walkTo(trap.tile)
        tick(6)

        assertEquals(owner.zone(oubliette), guest.tile.zone)
    }

    @Test
    fun `Pit guardian keeps players inside until it dies`() {
        val owner = createOwner("dungeon_pit", "dungeon_pit_guardian_space" to "pit_dog")
        owner.enterPortal()
        assertTrue(owner.objects(below, "dungeon_pit_door_space_left").isEmpty())
        owner.startChallenge(pvp = false)
        tick()
        val door = owner.objects(below, "poh_dungeon_ldoor_oak_closed").first()
        val inside = owner.zone(below).tile.add(3, 5)
        val guest = guest(owner, inside)

        guest.objectOption(owner.objects(below, "poh_dungeon_ldoor_oak_closed").first { it.tile == owner.zone(below).tile.add(3, 6) }, "Open")
        tick(6)
        assertTrue(guest.containsMessage("guardian of the pit"))

        guards("poh_pit_dog").single().levels.set(Skill.Constitution, 0)
        tick(3)
        assertNull(GameObjects.findOrNull(door.tile, "poh_dungeon_ldoor_oak_closed"))
    }

    @Test
    fun `Pit doors don't shut on a room which replaced the pit`() {
        val owner = createOwner("dungeon_pit", "dungeon_pit_guardian_space" to "pit_dog")
        owner.enterPortal()
        assertNotNull(owner.get<List<GameObject>>("house_pit_doors_$below"))
        owner.leaveHouse()
        owner.removeHouseRoom(below)
        owner.addHouseRoom("treasure_room", below)
        owner.addHouseFurniture(below, "treasure_room_monster_space", "demon")

        owner.enterPortal()
        owner.startChallenge(pvp = false)
        tick()

        assertNull(owner.get<List<GameObject>>("house_pit_doors_$below"))
        assertTrue(owner.objects(below, "poh_dungeon_ldoor_oak_closed").isEmpty())
        assertTrue(owner.objects(below, "poh_dungeon_rdoor_oak_closed").isEmpty())
    }

    @Test
    fun `Guests take the treasure once the guardian is dead`() {
        val owner = createOwner("treasure_room", "treasure_room_monster_space" to "demon", "treasure_room_treasure_space" to "oak_chest")
        owner["house_treasure"] = 5000
        owner.enterPortal()
        val chest = owner.objects(below, "oak_treasure_room_chest").single()
        val guest = guest(owner, chest.tile.addY(-1))
        guest.objectOption(chest, "Open")
        tick(3)
        assertTrue(guest.containsMessage("locked"))

        owner.startChallenge(pvp = false)
        tick()
        guards("poh_demon").single().levels.set(Skill.Constitution, 0)
        tick(12)
        guest.objectOption(chest, "Open")
        tick(3)

        assertEquals(5000, guest.inventory.count("coins"))
        assertEquals(0, owner["house_treasure", 0])
        assertEquals(1, owner.objects(below, "oak_treasure_room_chest_opened").size)
    }

    @Test
    fun `Chests only hold so many coins`() {
        val owner = createOwner("treasure_room", "treasure_room_treasure_space" to "wooden_crate")
        owner.inventory.add("coins", 5000)
        owner.enterPortal()
        val chest = owner.objects(below, "wooden_treasure_crate").single()
        owner.tele(chest.tile.addY(-1))

        owner.objectOption(chest, "Open")
        tickIf { owner.dialogue == null }
        owner.dialogueContinue()
        owner.dialogueOption("line1")
        owner.intEntry(5000)
        owner.dialogueContinue()

        assertEquals(1500, owner["house_treasure", 0])
        assertEquals(3500, owner.inventory.count("coins"))
    }

    @ParameterizedTest
    @CsvSource(
        "oak_cage,Pick-lock,Thieving",
        "oak_and_steel_cage,Force,Strength",
        "steel_cage,Pick-lock,Thieving",
        "spiked_cage,Force,Strength",
        "bone_cage,Pick-lock,Thieving",
    )
    fun `A guest escapes through a cage door that closes behind them`(cage: String, option: String, skill: String) {
        val owner = createOwner("oubliette", "oubliette_prison" to cage)
        owner.enterPortal()
        val closed = owner.objects(below, "${cage}_door_closed").single()
        val center = owner.zone(below).tile.add(3, 3)
        val across = Door.tile(closed, 1)
        val (inside, outside) = if (closed.tile.distanceTo(center) <= across.distanceTo(center)) {
            closed.tile to across
        } else {
            across to closed.tile
        }
        val escaping = guest(owner, inside, "escaping")
        val waiting = guest(owner, inside, "waiting")
        escaping.levels.set(Skill.of(skill)!!, 99)
        roll(0)
        escaping.objectOption(closed, option)
        tickIf(12) { GameObjects.findOrNull(closed.tile, closed.id) != null }
        assertNotNull(owner.objects(below, "${cage}_door_opened").singleOrNull())
        assertNull(GameObjects.getShape(closed.tile, closed.shape), "The swung-open cage must not reveal its building hotspot")
        waiting.walkTo(outside)
        tick(8)
        assertEquals(outside, escaping.tile)
        assertNotEquals(outside, waiting.tile)
        assertNotNull(GameObjects.findOrNull(closed.tile, closed.id))
        assertTrue(owner.objects(below, "${cage}_door_opened").isEmpty())
    }

    @ParameterizedTest
    @CsvSource(
        "Pick-lock,pick_lock,true,tentacle_pool",
        "Pick-lock,pick_lock,false,tentacle_pool",
        "Force,force_lock,true,tentacle_pool",
        "Force,force_lock,false,tentacle_pool",
        "Pick-lock,pick_lock,true,flame_pit",
        "Force,force_lock,false,flame_pit",
    )
    fun `Cage lock animation depends on whether the player is actually in water`(option: String, animation: String, inCage: Boolean, floor: String) {
        val owner = createOwner("oubliette", "oubliette_prison" to "bone_cage", "oubliette_floor" to floor)
        owner.enterPortal()
        val closed = owner.objects(below, "bone_cage_door_closed").single()
        val center = owner.zone(below).tile.add(3, 3)
        val across = Door.tile(closed, 1)
        val (inside, outside) = if (closed.tile.distanceTo(center) <= across.distanceTo(center)) {
            closed.tile to across
        } else {
            across to closed.tile
        }
        val guest = guest(owner, if (inCage) inside else outside)
        val dry = AnimationDefinitions.get(animation).id
        val wet = AnimationDefinitions.get("${animation}_in_water").id
        roll(255)
        guest.objectOption(closed, option)
        tickIf(8) { guest.visuals.animation.force !in setOf(dry, wet) }
        assertEquals(if (inCage && floor == "tentacle_pool") wet else dry, guest.visuals.animation.force)
    }

    @Test
    fun `Pool entrance uses walking until arrival and exit immediately restores walking`() {
        val owner = createOwner("oubliette", "oubliette_prison" to "bone_cage", "oubliette_floor" to "tentacle_pool")
        owner.enterPortal()
        val closed = owner.objects(below, "bone_cage_door_closed").single()
        val center = owner.zone(below).tile.add(3, 3)
        val across = Door.tile(closed, 1)
        val (inside, outside) = if (closed.tile.distanceTo(center) <= across.distanceTo(center)) {
            closed.tile to across
        } else {
            across to closed.tile
        }
        val guest = guest(owner, outside)
        val dry = guest.appearance.emote
        val wet = get<RenderEmoteDefinitions>().get("swim").id
        assertNotEquals(wet, dry)
        guest.levels.set(Skill.Thieving, 99)
        roll(0)
        tick()
        guest.objectOption(closed, "Pick-lock")
        tickIf(12) { guest.tile != inside }
        assertEquals(dry, guest.appearance.emote, "Entry step should retain the normal walking render set")
        tick()
        assertEquals(wet, guest.appearance.emote)
        tickIf(8) { !GameObjects.contains(closed) }
        guest.objectOption(closed, "Pick-lock")
        tickIf(12) { guest.tile != outside }
        assertEquals(dry, guest.appearance.emote, "Leaving the pool restores normal walking immediately")
        tick(3)
        assertEquals(dry, guest.appearance.emote)
    }

    @Test
    fun `A failed cage escape keeps the door shut and the guest inside`() {
        val owner = createOwner("oubliette", "oubliette_prison" to "bone_cage")
        owner.enterPortal()
        val closed = owner.objects(below, "bone_cage_door_closed").single()
        val guest = guest(owner, closed.tile)
        guest.levels.set(Skill.Thieving, 1)
        roll(255)
        guest.objectOption(closed, "Pick-lock")
        tick(8)
        assertEquals(closed.tile, guest.tile)
        assertNotNull(GameObjects.findOrNull(closed.tile, closed.id))
    }

    @ParameterizedTest
    @CsvSource("oak_cage", "oak_and_steel_cage", "steel_cage", "spiked_cage", "bone_cage")
    fun `Owner opens cage and walks through without unlocking in either direction`(cage: String) {
        val owner = createOwner("oubliette", "oubliette_prison" to cage)
        owner.enterPortal()
        val closed = owner.objects(below, "${cage}_door_closed").single()
        val center = owner.zone(below).tile.add(3, 3)
        val across = Door.tile(closed, 1)
        val (inside, outside) = if (closed.tile.distanceTo(center) <= across.distanceTo(center)) {
            closed.tile to across
        } else {
            across to closed.tile
        }
        owner.tele(inside)
        val waiting = guest(owner, inside)
        tick()
        owner.objectOption(closed, "Open")
        tickIf(12) { GameObjects.contains(closed) }
        assertNull(GameObjects.getShape(closed.tile, closed.shape))
        waiting.walkTo(outside)
        tick(8)
        assertEquals(outside, owner.tile)
        assertNotEquals(outside, waiting.tile)
        assertTrue(GameObjects.contains(closed))
        assertTrue(owner.objects(below, "${cage}_door_opened").isEmpty())

        owner.objectOption(closed, "Open")
        tick(8)
        assertEquals(inside, owner.tile)
        assertTrue(GameObjects.contains(closed))
    }

    @Test
    fun `Building mode owner can still manually open and close their own cage`() {
        val owner = createOwner("oubliette", "oubliette_prison" to "steel_cage")
        owner.enterPortal(2)
        val closed = owner.objects(below, "steel_cage_door_closed").single()
        owner.tele(closed.tile)
        tick()
        owner.objectOption(closed, "Open")
        tick(8)
        val opened = owner.objects(below, "steel_cage_door_opened").single()
        assertTrue(GameObjects.getShape(closed.tile, closed.shape)?.id?.startsWith("oubliette_prison_space") == true)
        owner.objectOption(opened, "Close")
        tick(8)
        assertNotNull(GameObjects.findOrNull(closed.tile, closed.id))
    }

    @Test
    fun `Oubliette cages are locked to guests`() {
        val owner = createOwner("oubliette", "oubliette_prison" to "steel_cage")
        owner.enterPortal()
        val door = owner.objects(below, "steel_cage_door_closed").single()
        val guest = guest(owner, door.tile)

        guest.objectOption(door, "Open")
        tick(4)

        assertTrue(guest.containsMessage("The door is locked."))
        assertEquals(11, owner.objects(below, "steel_cage").size)
    }

    @ParameterizedTest
    @CsvSource("flame_pit,12", "tentacle_pool,0")
    fun `Oubliette floors only hurt in challenge mode`(floor: String, damage: Int) {
        roll(0)
        val owner = createOwner("oubliette", "oubliette_prison" to "steel_cage", "oubliette_floor" to floor)
        owner.enterPortal()
        val guest = guest(owner, owner.zone(below).tile.add(3, 3))
        tick(6)
        assertEquals(990, guest.levels.get(Skill.Constitution))

        owner.startChallenge(pvp = false)
        tick(4)

        assertEquals(damage > 0, guest.levels.get(Skill.Constitution) < 990)
    }

    @Test
    fun `Lever cages players until it's pulled again`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "steel_cage_2")
        owner.enterPortal()
        val middle = owner.zone(throne).tile.add(3, 3)
        val guest = guest(owner, middle)
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()

        owner.objectOption(lever, "Pull")
        tick(3)
        assertEquals(4, owner.objects(throne, "throne_room_steel_cage").size)
        guest.walkTo(middle.addX(-2))
        tick(4)
        assertEquals(middle, guest.tile)

        owner.objectOption(lever, "Pull")
        tick(3)
        assertTrue(owner.objects(throne, "throne_room_steel_cage").isEmpty())
        guest.walkTo(middle.addX(-2))
        tick(4)
        assertNotEquals(middle, guest.tile)
    }

    @Test
    fun `Trapdoor floor drops players into the oubliette`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "trapdoor_4")
        owner.enterPortal()
        val guest = guest(owner, owner.zone(throne).tile.add(4, 4))
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()

        owner.objectOption(lever, "Pull")
        tickIf { owner.objects(throne, "throne_room_open_pitfall").isEmpty() }

        assertEquals(owner.zone(throne), guest.tile.zone)
        assertEquals(1950, guest.visuals.animation.force)
        assertEquals(354, guest.visuals.secondaryGraphic.id)
        val pit = owner.objects(throne, "throne_room_open_pitfall")
        assertEquals(4, pit.size)
        assertTrue(pit.all { it.shape == 22 })
        tick(7)
        assertEquals(owner.zone(below), guest.tile.zone)
        assertEquals(0, owner.objects(throne, "throne_room_open_pitfall").size)
        assertEquals(4, owner.objects(throne, "floor_decoration_basic_wood").size)
    }

    @Test
    fun `Trapdoor floor visibly opens even without guests`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "trapdoor_4")
        owner.enterPortal()
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()

        owner.objectOption(lever, "Pull")
        tick(3)
        assertEquals(4, owner.objects(throne, "throne_room_open_pitfall").size)
        tick(7)
        assertEquals(0, owner.objects(throne, "throne_room_open_pitfall").size)
        assertEquals(4, owner.objects(throne, "floor_decoration_basic_wood").size)
    }

    @Test
    fun `Trapdoor floor without an oubliette stays shut`() {
        val owner = createOwner("dungeon_corridor")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "trapdoor_4")
        owner.enterPortal()
        val guest = guest(owner, owner.zone(throne).tile.add(4, 4))
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()

        owner.objectOption(lever, "Pull")
        tick(8)
        assertEquals(owner.zone(throne), guest.tile.zone)
        assertEquals(0, owner.objects(throne, "throne_room_open_pitfall").size)
        assertEquals(4, owner.objects(throne, "floor_decoration_basic_wood").size)
    }

    @Test
    fun `Leaving the house during the trapdoor drop cancels the deferred teleport`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "trapdoor_4")
        owner.enterPortal()
        val victimTile = owner.zone(throne).tile.add(4, 4)
        val guest = guest(owner, victimTile)
        guest["instance_logout_tile"] = exit.id
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()
        owner.objectOption(lever, "Pull")
        tickIf { owner.objects(throne, "throne_room_open_pitfall").isEmpty() }

        owner.leaveHouse()
        tick(10)
        assertFalse(guest.contains("house_owner"))
        assertEquals(exit, guest.tile)
        assertNull(GameObjects.findOrNull(victimTile, "throne_room_open_pitfall"))
    }

    @Test
    fun `Greater magic cage expels prisoners`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "greater_magic_cage")
        owner.enterPortal()
        val guest = guest(owner, owner.zone(throne).tile.add(3, 3))
        guest["instance_logout"] = true
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()

        owner.objectOption(lever, "Pull")
        tickIf { owner.dialogue == null }
        owner.dialogueOption("line3")
        tick(2)

        assertFalse(guest.contains("house_owner"))
        assertFalse(guest.contains("house_caged"))
        assertTrue(owner.objects(throne, "throne_room_greater_magic_circle").isEmpty())
    }

    @Test
    fun `Open a trapdoor and climb down to the oubliette`() {
        val owner = createOwner("oubliette", "oubliette_ladder_space" to "oak_ladder")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_trapdoor_space", "trapdoor")
        owner.enterPortal()
        val trapdoor = owner.objects(throne, "oak_trapdoor").single()
        owner.tele(trapdoor.tile.addY(-1))

        owner.objectOption(trapdoor, "Open")
        tick(3)
        owner.objectOption(owner.objects(throne, "oak_trapdoor_opened").single(), "Go-down")
        tick(5)

        assertEquals(owner.zone(below), owner.tile.zone)
    }

    @Test
    fun `Owners can only use their chest outside of challenge mode`() {
        val owner = createOwner("treasure_room", "treasure_room_treasure_space" to "oak_chest")
        owner["house_treasure"] = 1000
        owner.enterPortal()
        val chest = owner.objects(below, "oak_treasure_room_chest").single()
        owner.tele(chest.tile.addY(-1))
        owner.startChallenge(pvp = false)
        tick()

        owner.objectOption(chest, "Open")
        tick(3)
        assertNull(owner.dialogue)
        assertTrue(owner.containsMessage("Only guests can open the chest"))

        owner.stopChallenge()
        owner.objectOption(chest, "Open")
        tickIf { owner.dialogue == null }
        owner.dialogueContinue()
        owner.dialogueOption("line2")

        assertEquals(1000, owner.inventory.count("coins"))
        assertEquals(0, owner["house_treasure", 0])
        assertTrue(owner.containsMessage("In the chest you find 1,000 coins!"))
    }

    @ParameterizedTest
    @CsvSource(
        "Pick-lock,Thieving,oak_door,,99,250,100,true",
        "Pick-lock,Thieving,oak_door,,99,251,0,false",
        "Force,Strength,marble_door,,1,2,200,true",
        "Pick-lock,Thieving,marble_door,,1,52,0,false",
        "Pick-lock,Thieving,marble_door,lockpick,1,52,200,true",
    )
    fun `Locked doors are opened by skill`(option: String, skill: String, door: String, tool: String?, level: Int, roll: Int, xp: Int, opened: Boolean) {
        val owner = createOwner("dungeon_corridor", "dungeon_door" to door)
        owner.enterPortal()
        owner.startChallenge(pvp = false)
        tick()
        val material = door.removeSuffix("_door")
        val closed = owner.objects(below, "poh_dungeon_ldoor_${material}_closed").first()
        val guest = guest(owner, closed.tile)
        guest.levels.set(Skill.of(skill)!!, level)
        if (tool != null) {
            guest.inventory.add(tool)
        }
        setRandom(object : FakeRandom() {
            override fun nextInt(until: Int) = if (until == 256) roll else 0
        })

        guest.objectOption(closed, option)
        tick(6)

        assertEquals(opened, GameObjects.findOrNull(closed.tile, closed.id) == null)
        assertEquals(xp / 10.0, guest.experience.get(Skill.of(skill)!!), 0.01)
    }

    @Test
    fun `Cages are released when the house is left`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "steel_cage_2")
        owner.enterPortal()
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()
        owner.objectOption(lever, "Pull")
        tick(3)
        assertTrue(owner.contains("house_cage_$throne"))

        owner.leaveHouse()

        assertFalse(owner.contains("house_cage_$throne"))
    }

    @Test
    fun `Guests can't expel the owner from their own house`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "greater_magic_cage")
        owner.enterPortal()
        val lever = owner.objects(throne, "oak_lever").single()
        val guest = guest(owner, lever.tile.addY(-1))
        owner.tele(owner.zone(throne).tile.add(3, 3))
        tick()

        guest.objectOption(lever, "Pull")
        tickIf { guest.dialogue == null }
        assertTrue(owner.contains("house_caged"))
        guest.dialogueOption("line3")
        tick(2)

        assertEquals(owner.accountName, owner["house_owner", ""])
        assertEquals(owner.accountName, guest["house_owner", ""])
        assertFalse(owner.contains("house_caged"))
    }

    @Test
    fun `Dying in a cage lets the player move again`() {
        val owner = createOwner("oubliette")
        owner.addHouseRoom("throne_room", throne)
        owner.addHouseFurniture(throne, "throne_room_lever_space", "oak_lever")
        owner.addHouseFurniture(throne, "throne_room_floor_space", "steel_cage_2")
        owner.enterPortal()
        val guest = guest(owner, owner.zone(throne).tile.add(3, 3))
        val lever = owner.objects(throne, "oak_lever").single()
        owner.tele(lever.tile.addY(-1))
        tick()
        owner.objectOption(lever, "Pull")
        tick(3)
        assertTrue(guest.contains("house_caged"))

        guest.levels.set(Skill.Constitution, 0)
        tick(8)

        assertFalse(guest.contains("house_caged"))
        val spawn = guest.tile
        assertEquals(owner.zone(START_ROOM), spawn.zone)
        guest.walkTo(spawn.addY(-2))
        tick(4)
        assertNotEquals(spawn, guest.tile)
    }
}
