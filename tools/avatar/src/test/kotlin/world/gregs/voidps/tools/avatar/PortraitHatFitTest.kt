package world.gregs.voidps.tools.avatar

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import world.gregs.voidps.tools.render.Mesh

class PortraitHatFitTest {
    @Test
    fun `Fitting does not change a crown which already fits`() {
        val crown = mesh(intArrayOf(-50, 50), intArrayOf(-100, -50), intArrayOf(-50, 50))
        val hair = mesh(intArrayOf(-40, 40), intArrayOf(-85, -55), intArrayOf(-40, 40))
        PortraitHatFit.fit(crown, hair)
        assertArrayEquals(intArrayOf(-50, 50), crown.vertexX)
        assertArrayEquals(intArrayOf(-100, -50), crown.vertexY)
    }

    @Test
    fun `Tall hair gets a bounded crown fit without changing the hairstyle`() {
        val crown = mesh(intArrayOf(-50, 50), intArrayOf(-100, -50), intArrayOf(-50, 50))
        val hair = mesh(intArrayOf(-100, 70), intArrayOf(-85, -55), intArrayOf(-40, 40))
        PortraitHatFit.fit(crown, hair)
        assertArrayEquals(intArrayOf(-60, 60), crown.vertexX)
        assertTrue(crown.vertexY!![0] < -100)
        assertArrayEquals(intArrayOf(-100, 70), hair.vertexX)
        assertArrayEquals(intArrayOf(-85, -55), hair.vertexY)
    }

    @Test
    fun `Hair below the crown does not cause resizing`() {
        val crown = mesh(intArrayOf(-50, 50), intArrayOf(-100, -50), intArrayOf(-50, 50))
        val hair = mesh(intArrayOf(-100, 100), intArrayOf(0, 10), intArrayOf(-40, 40))
        PortraitHatFit.fit(crown, hair)
        assertArrayEquals(intArrayOf(-50, 50), crown.vertexX)
        assertArrayEquals(intArrayOf(-100, -50), crown.vertexY)
    }

    private fun mesh(x: IntArray, y: IntArray, z: IntArray): Mesh = Mesh(emptyArray(), 0).apply {
        vertexCount = x.size
        vertexX = x
        vertexY = y
        vertexZ = z
    }
}
