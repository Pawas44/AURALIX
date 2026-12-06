package com.auralix.app.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleTapLikeArtworkTest {

    @Test
    fun clampBurstCenter_centersWhenNotFollowingTapAndClampsEdgesWithinBounds() {
        val size = IntSize(300, 300)
        val heartPx = 100f

        // Centered mode always anchors cleanly to center regardless of tap point
        assertEquals(
            Offset(150f, 150f),
            clampBurstCenter(Offset(25f, 270f), size, heartPx, followTapPosition = false)
        )

        // Interior tap preserves exact touch position
        assertEquals(
            Offset(120f, 180f),
            clampBurstCenter(Offset(120f, 180f), size, heartPx, followTapPosition = true)
        )

        // Top-left corner tap clamps inside margin (0.55 * 100 = 55f)
        assertEquals(
            Offset(55f, 55f),
            clampBurstCenter(Offset(4f, 8f), size, heartPx, followTapPosition = true)
        )

        // Bottom-right corner tap clamps inside width - margin (245f)
        assertEquals(
            Offset(245f, 245f),
            clampBurstCenter(Offset(298f, 299f), size, heartPx, followTapPosition = true)
        )
    }

    @Test
    fun computeParticleAlpha_rampsInHoldsAndFadesOutSmoothly() {
        assertEquals(0f, computeParticleAlpha(0f), 0.0001f)
        assertEquals(0f, computeParticleAlpha(1f), 0.0001f)
        assertTrue(computeParticleAlpha(0.08f) in 0.4f..0.6f)
        assertEquals(1f, computeParticleAlpha(0.30f), 0.0001f)
        assertTrue(computeParticleAlpha(0.76f) in 0.4f..0.6f)
    }
}
