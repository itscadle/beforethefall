package content.skill.construction

import world.gregs.voidps.engine.entity.character.player.skill.level.Interpolation.interpolate
import world.gregs.voidps.type.random

/**
 * Construction's upstream tables use inclusive 0..255 rolls with rounded interpolation.
 * Keep other skills' original 2011Scape probability rules unchanged.
 */
internal fun constructionSuccess(level: Int, chances: IntRange): Boolean {
    val doubled = interpolate(level.coerceIn(1, 99), chances.first * 2, chances.last * 2, 1, 99)
    return ((doubled + 1) shr 1) >= random.nextInt(256)
}
