package content.minigame.castle_wars

import world.gregs.voidps.engine.entity.character.player.Player
import world.gregs.voidps.type.random
import world.gregs.voidps.type.setRandom
import kotlin.random.Random

/**
 * WorldTest's FakeRandom always returns zero. Exercise the real door damage range
 * deterministically without replacing the native random source in live gameplay.
 * Only one-argument rolls matching a participant's current door maximum change.
 * Every other roll is delegated to the test's existing random.
 */
internal fun guaranteeDoorDamage(players: Collection<Player>) {
    val previous = random
    setRandom(object : Random() {
        override fun nextBits(bitCount: Int) = previous.nextBits(bitCount)

        override fun nextInt(until: Int): Int = if (players.any { CastleWarsDoors.maximumDoorDamage(it) + 1 == until }) {
            until - 1
        } else {
            previous.nextInt(until)
        }

        override fun nextInt(from: Int, until: Int): Int = previous.nextInt(from, until)
        override fun nextDouble(): Double = previous.nextDouble()
    })
}
