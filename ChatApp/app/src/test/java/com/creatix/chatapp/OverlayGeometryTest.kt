package com.creatix.chatapp

import com.creatix.chatapp.util.OVERLAY_ROTATION_DEG
import com.creatix.chatapp.util.overlayPlan
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * مكان الرسم المحروق: الفيديو الطولي اللي بيتصوّر بالموبايل بيوصل للمُرمِّز كادر بالعرض،
 * فلازم الرسم يلف قبل ما يتحرق، وإلا النص/الخط يطلع مقلوب ٩٠ درجة.
 */
class OverlayGeometryTest {

    @Test
    fun portraitVideoWithLandscapeFramesRotatesTheArtwork() {
        val p = overlayPlan(displayW = 1080, displayH = 1920, frameW = 1920, frameH = 1080)
        assertEquals(1920, p.canvasW)
        assertEquals(1080, p.canvasH)
        // الرسم بيترسم بمقاس العرض (طولي) وبعدها بيلف عشان يطابق الكادر
        assertEquals(1080, p.artworkW)
        assertEquals(1920, p.artworkH)
        assertEquals(OVERLAY_ROTATION_DEG, p.rotateDeg)
    }

    @Test
    fun portraitVideoWithPortraitFramesIsDrawnAsIs() {
        val p = overlayPlan(displayW = 1080, displayH = 1920, frameW = 1080, frameH = 1920)
        assertEquals(1080, p.canvasW)
        assertEquals(1920, p.canvasH)
        assertEquals(1080, p.artworkW)
        assertEquals(1920, p.artworkH)
        assertEquals(0, p.rotateDeg)
    }

    @Test
    fun landscapeVideoIsDrawnAsIs() {
        val p = overlayPlan(displayW = 1920, displayH = 1080, frameW = 1920, frameH = 1080)
        assertEquals(0, p.rotateDeg)
        assertEquals(1920, p.artworkW)
        assertEquals(1080, p.artworkH)
    }

    @Test
    fun transposedLandscapeDisplayAlsoRotates() {
        val p = overlayPlan(displayW = 1920, displayH = 1080, frameW = 1080, frameH = 1920)
        assertEquals(1080, p.canvasW)
        assertEquals(1920, p.canvasH)
        assertEquals(1920, p.artworkW)
        assertEquals(1080, p.artworkH)
        assertEquals(OVERLAY_ROTATION_DEG, p.rotateDeg)
    }

    @Test
    fun missingFrameSizeFallsBackToTheDisplaySizeWithoutRotating() {
        val p = overlayPlan(displayW = 1080, displayH = 1920, frameW = 0, frameH = 0)
        assertEquals(1080, p.canvasW)
        assertEquals(1920, p.canvasH)
        assertEquals(1080, p.artworkW)
        assertEquals(1920, p.artworkH)
        assertEquals(0, p.rotateDeg)
    }
}
