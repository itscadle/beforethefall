package content.skill.smithing

import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.engine.inv.carriesItem
import world.gregs.voidps.engine.inv.inventory

/**
 * The Golden Joystick reward is a usable hammer even when wielded.
 * https://runescape.wiki/w/Update:Golden_Joystick_Awards_and_Golden_Hammer
 */
fun Player.hasHammer(): Boolean = inventory.contains("hammer") || carriesItem("golden_hammer")

fun Player.hammerAnimation(normal: String, golden: String): String = if (carriesItem("golden_hammer")) golden else normal
