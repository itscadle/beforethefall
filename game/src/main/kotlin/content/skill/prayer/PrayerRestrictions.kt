package content.skill.prayer

import content.minigame.barbarian_assault.penanceWave
import world.gregs.voidps.engine.entity.character.player.Player

fun Player.prayersBlocked(): Boolean = penanceWave != null
