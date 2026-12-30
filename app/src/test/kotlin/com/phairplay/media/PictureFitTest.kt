package com.phairplay.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Ensures that the picture keeps its aspect ratio on the screen: the buffer of the decoder
 * carries the size of the picture, the rectangle on the screen fits the picture into the
 * container.
 */
class PictureFitTest {
    @Test fun `the buffer carries the size of the picture`() {
        assertEquals(
            PictureBox(498, 1080),
            PictureFit.surfaceSize(498, 1080, 1920, 1080),
        )
    }

    @Test fun `an unknown picture size uses the container as the buffer`() {
        assertEquals(
            PictureBox(1920, 1080),
            PictureFit.surfaceSize(0, 0, 1920, 1080),
        )
    }

    @Test fun `a portrait picture is fitted to the height of the container`() {
        assertEquals(
            PictureBox(498, 1080),
            PictureFit.targetSize(498, 1080, 1920, 1080),
        )
    }

    @Test fun `a landscape picture fills the container`() {
        assertEquals(
            PictureBox(1920, 1080),
            PictureFit.targetSize(1920, 1080, 1920, 1080),
        )
    }

    @Test fun `a picture wider than the container is fitted to its width`() {
        val wide = PictureFit.targetSize(2560, 1080, 1920, 1080)
        assertEquals(1920, wide.width)
        assertEquals(810, wide.height)
    }

    @Test fun `an unknown picture size fills the container`() {
        assertEquals(
            PictureBox(1920, 1080),
            PictureFit.targetSize(0, 0, 1920, 1080),
        )
        assertEquals(
            PictureBox(0, 0),
            PictureFit.targetSize(498, 1080, 0, 0),
        )
    }

    @Test fun `the rectangle of the picture keeps the ratio of the picture`() {
        val portrait = PictureFit.targetSize(498, 1080, 1920, 1080)
        assertEquals(
            portrait.width.toDouble() / portrait.height,
            498.0 / 1080,
            0.0001,
        )
        val wide = PictureFit.targetSize(2560, 1080, 1920, 1080)
        assertEquals(
            wide.width.toDouble() / wide.height,
            2560.0 / 1080,
            0.0001,
        )
    }
}
