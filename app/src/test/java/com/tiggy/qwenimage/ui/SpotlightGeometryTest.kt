package com.tiggy.qwenimage.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotlightGeometryTest {
    @Test
    fun usabilityChecksVisibleAreaAndMinimumSize() {
        assertTrue(SpotlightGeometry.isUsable(SpotlightBox(20f, 40f, 200f, 120f), 1080f, 2400f))
        assertFalse(SpotlightGeometry.isUsable(SpotlightBox(0f, 0f, 4f, 4f), 1080f, 2400f))
        assertFalse(SpotlightGeometry.isUsable(SpotlightBox(-900f, 100f, -100f, 200f), 1080f, 2400f))
        assertFalse(SpotlightGeometry.isUsable(SpotlightBox(1020f, 100f, 1220f, 200f), 1080f, 2400f))
    }

    @Test
    fun expandCutoutAppliesPaddingClampingEdgeInsetAndMaxHeightCap() {
        val tallList = SpotlightBox(30f, 600f, 900f, 2200f)
        val capped = SpotlightGeometry.expandCutout(tallList, padPx = 12f, viewW = 1080f, viewH = 2400f, maxHeightPx = 640f)
        assertEquals(18f, capped.left, 0.01f)
        assertEquals(588f, capped.top, 0.01f)
        assertEquals(912f, capped.right, 0.01f)
        assertEquals(1228f, capped.bottom, 0.01f)

        val edgeTarget = SpotlightBox(0f, 2260f, 1080f, 2398f)
        val insetClamped = SpotlightGeometry.expandCutout(edgeTarget, padPx = 18f, viewW = 1080f, viewH = 2400f, edgeInsetPx = 16f)
        assertEquals(16f, insetClamped.left, 0.01f)
        assertEquals(1064f, insetClamped.right, 0.01f)
        assertEquals(2384f, insetClamped.bottom, 0.01f)
    }

    @Test
    fun placeCardPrefersBelowForTopTargetsAndCentersOnPhones() {
        val topTarget = SpotlightBox(40f, 160f, 260f, 280f)
        val belowPos = SpotlightGeometry.placeCard(
            cutout = topTarget,
            cardW = 720f,
            cardH = 380f,
            safeLeft = 36f,
            safeTop = 120f,
            safeRight = 1044f,
            safeBottom = 2280f,
            gapPx = 32f,
            centerHorizontally = true
        )
        assertTrue(belowPos.placedBelow)
        assertEquals(312f, belowPos.y, 0.01f)
        assertEquals(180f, belowPos.x, 0.01f)

        val bottomTarget = SpotlightBox(32f, 2040f, 1048f, 2260f)
        val abovePos = SpotlightGeometry.placeCard(
            cutout = bottomTarget,
            cardW = 720f,
            cardH = 380f,
            safeLeft = 36f,
            safeTop = 120f,
            safeRight = 1044f,
            safeBottom = 2280f,
            gapPx = 32f
        )
        assertFalse(abovePos.placedBelow)
        assertEquals(1628f, abovePos.y, 0.01f)
        assertEquals(180f, abovePos.x, 0.01f)
    }

    @Test
    fun navigationHandlesBoundsAndMissingTargetSkip() {
        assertEquals(20, SpotlightGeometry.DefaultSteps.size)
        assertEquals(1, SpotlightGeometry.nextIndex(0, 20))
        assertNull(SpotlightGeometry.nextIndex(19, 20))
        assertNull(SpotlightGeometry.prevIndex(0))
        assertEquals(4, SpotlightGeometry.prevIndex(5))
        assertEquals(2, SpotlightGeometry.skipMissingIndex(1, +1, 20))
        assertEquals(0, SpotlightGeometry.skipMissingIndex(1, -1, 20))
        assertEquals(1, SpotlightGeometry.skipMissingIndex(0, -1, 20))
        assertNull(SpotlightGeometry.skipMissingIndex(19, +1, 20))
    }
}
