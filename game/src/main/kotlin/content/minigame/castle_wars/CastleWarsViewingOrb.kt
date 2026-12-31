package content.minigame.castle_wars

import content.entity.effect.clearTransform
import content.entity.effect.transform
import content.entity.player.dialogue.type.choice
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.client.clearCamera
import world.gregs.voidps.engine.client.message
import world.gregs.voidps.engine.client.moveCamera
import world.gregs.voidps.engine.client.turnCamera
import world.gregs.voidps.engine.entity.World
import world.gregs.voidps.engine.entity.character.move.tele
import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.entity.character.player.appearance
import world.gregs.voidps.engine.entity.character.player.flagAppearance
import world.gregs.voidps.type.Tile

/**
 * The lobby's orb lets players who aren't in a game watch the arena.
 *
 * Best guess of how it works; there's little to no evidence of its functionality.
 * https://www.youtube.com/watch?v=dLBJnTF6KS8
 */
class CastleWarsViewingOrb : Script {
    init {
        objectOperate("Use", "viewing_orb_castle_wars") {
            if (contains("castle_wars_team")) {
                message("You can't use the orb while you're in a game.")
                return@objectOperate
            }
            chooseView(0)
        }

        playerDespawn {
            stopLooking()
        }
    }

    private suspend fun Player.chooseView(page: Int) {
        choice("Where would you like to look?") {
            for ((name, view) in views.entries.drop(page * 3).take(3)) {
                option(name) {
                    look(view)
                    chooseView(page)
                }
            }
            if (page == 0) {
                option("More locations.") {
                    chooseView(1)
                }
            } else {
                option("Previous locations.") {
                    chooseView(0)
                }
            }
            option("Cancel") {
                stopLooking()
            }
        }
    }

    private fun Player.look(view: View) {
        if (!contains("castle_wars_orb")) {
            set("castle_wars_orb_return", tile)
            set("castle_wars_orb", true)
            appearance.hidden = true
            transform("shadow_mournings_end_part_2")
            flagAppearance()
            walkTrigger { stopLooking() }
        }
        tele(view.tile, clearInterfaces = false)
        updateViewCamera(view)
    }

    private fun Player.updateViewCamera(view: View, remaining: Int = 30) {
        if (!contains("castle_wars_orb") || tile != view.tile) return
        // Map rebuilds can reset the camera and its terrain height calculations.
        // Wait for the existing client region-load acknowledgement before aiming.
        if (networked && viewport?.loaded != true) {
            if (remaining > 0) {
                World.queue("castle_wars_orb_camera_$index", 1) {
                    updateViewCamera(view, remaining - 1)
                }
            }
            return
        }
        moveCamera(view.camera, view.height)
        turnCamera(view.focus, view.focusHeight)
    }

    private fun Player.stopLooking() {
        val back: Tile = remove("castle_wars_orb_return") ?: return
        clear("castle_wars_orb")
        World.clearQueue("castle_wars_orb_camera_$index")
        appearance.hidden = false
        clearTransform()
        flagAppearance()
        clearWalkTrigger()
        clearCamera()
        tele(back)
    }

    private class View(val tile: Tile, val camera: Tile, val focus: Tile, val height: Int, val focusHeight: Int = 0)

    companion object {
        // Preserve the spectator tiles (and minimap positions); aim each camera at the
        // corresponding castle, bridge approach or stepping stones instead of the spectator.
        // The castle and bridge viewpoints mirror one another across the arena.
        private val views = linkedMapOf(
            "Saradomin's base." to View(Tile(2416, 3089), Tile(2413, 3094), Tile(2423, 3082), 1800, 200),
            "Zamorak's base." to View(Tile(2383, 3118), Tile(2386, 3113), Tile(2376, 3125), 1800, 200),
            "Saradomin's bridge." to View(Tile(2407, 3101), Tile(2412, 3094), Tile(2405, 3102), 1500),
            "Zamorak's bridge." to View(Tile(2392, 3106), Tile(2387, 3113), Tile(2394, 3105), 1500),
            "The south-west corner." to View(Tile(2373, 3088), Tile(2370, 3079), Tile(2378, 3086), 1800),
            "The north-east corner." to View(Tile(2423, 3123), Tile(2429, 3128), Tile(2421, 3121), 1800),
        )
    }
}
