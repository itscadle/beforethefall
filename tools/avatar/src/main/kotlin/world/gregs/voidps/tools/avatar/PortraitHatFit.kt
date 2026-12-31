package world.gregs.voidps.tools.avatar

import world.gregs.voidps.tools.render.Mesh
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The 634 Partyhat dialogue models can intersect tall hairstyles which have no flattened kit.
 * Fit a fresh, decoded crown to the overlapping hair in the portrait only. The original mesh,
 * colours, points, hairstyle, equipment and in-game appearance remain unchanged.
 */
internal object PortraitHatFit {
    private const val MAX_SCALE = 1.20
    private const val CLEARANCE = 1.02
    private const val LIFT_FACTOR = 0.65

    fun fit(crown: Mesh, hair: Mesh) {
        if (crown.vertexCount == 0 || hair.vertexCount == 0) return
        val x = crown.vertexX ?: return
        val y = crown.vertexY ?: return
        val z = crown.vertexZ ?: return
        val hairX = hair.vertexX ?: return
        val hairY = hair.vertexY ?: return
        val hairZ = hair.vertexZ ?: return
        val minX = x.take(crown.vertexCount).min()
        val maxX = x.take(crown.vertexCount).max()
        val minY = y.take(crown.vertexCount).min()
        val maxY = y.take(crown.vertexCount).max()
        val minZ = z.take(crown.vertexCount).min()
        val maxZ = z.take(crown.vertexCount).max()
        val centreX = (minX + maxX) / 2.0
        val centreZ = (minZ + maxZ) / 2.0
        val halfWidth = (maxX - minX) / 2.0
        val halfDepth = (maxZ - minZ) / 2.0
        if (halfWidth <= 0 || halfDepth <= 0) return
        var required = 1.0
        for (i in 0 until hair.vertexCount) {
            if (hairY[i] !in minY..maxY) continue
            required = maxOf(required, abs(hairX[i] - centreX) / halfWidth, abs(hairZ[i] - centreZ) / halfDepth)
        }
        if (required <= 1.0) return
        // Bound the change to preserve the crown's familiar shape; only lift proportionally.
        val scale = (required * CLEARANCE).coerceAtMost(MAX_SCALE)
        val lift = ((maxY - minY) * (scale - 1.0) * LIFT_FACTOR).roundToInt()
        for (i in 0 until crown.vertexCount) {
            x[i] = (centreX + (x[i] - centreX) * scale).roundToInt()
            y[i] -= lift
            z[i] = (centreZ + (z[i] - centreZ) * scale).roundToInt()
        }
    }
}
