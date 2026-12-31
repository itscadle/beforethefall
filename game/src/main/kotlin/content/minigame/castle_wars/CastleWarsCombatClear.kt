package content.minigame.castle_wars

import content.bot.isBot
import content.entity.combat.target
import world.gregs.voidps.engine.Script
import world.gregs.voidps.engine.data.definition.Areas
import world.gregs.voidps.engine.entity.character.mode.EmptyMode
import world.gregs.voidps.engine.entity.character.mode.combat.CombatMovement
import world.gregs.voidps.engine.entity.character.mode.interact.PlayerOnPlayerInteract
import world.gregs.voidps.engine.entity.character.player.Players

class CastleWarsCombatClear : Script {
    init {
        moved { from ->
            if ((from.level != tile.level || from.distanceTo(tile) > 2) &&
                (
                    tile in Areas["castle_wars"] ||
                        tile in Areas["castle_wars_basement"] ||
                        from in Areas["castle_wars"] ||
                        from in Areas["castle_wars_basement"]
                    )
            ) {
                clearWatch()
                val currentMode = mode
                if (!isBot && (currentMode is CombatMovement || currentMode is PlayerOnPlayerInteract && currentMode.option == "Attack")) {
                    steps.clear()
                    mode = EmptyMode
                    target = null
                    clearWatch()
                }
                for (other in Players) {
                    if (other === this) continue
                    if (other.watching(this)) other.clearWatch()
                    val current = other.mode
                    val attackingThis = current is CombatMovement &&
                        current.target === this ||
                        current is PlayerOnPlayerInteract &&
                        current.option == "Attack" &&
                        current.target === this
                    if (!other.isBot && attackingThis) {
                        other.clearWatch()
                        other.steps.clear()
                        other.mode = EmptyMode
                        other.target = null
                        other.clearWatch()
                    }
                }
            }
        }
    }
}
