package com.phairplay.media

/**
 * PictureFit — computes how a decoded picture is placed on the screen.
 *
 * WHY: the decoder fills the whole picture surface, so the surface has to carry the aspect
 * ratio of the picture. A surface with a different ratio stretches the picture — the portrait
 * stream of a phone becomes a wide picture on the television (GitHub issue #21).
 *
 * HOW: the display works with two sizes. [surfaceSize] is the size of the buffer the decoder
 * writes into — the size of the picture, so the decoder fills it edge to edge. [targetSize] is
 * the size of the rectangle that shows that buffer on the screen — the picture fitted into the
 * container, letterboxed or pillarboxed. Both are pure functions, so the geometry is covered
 * by the JVM test suite.
 */
internal object PictureFit {
    /**
     * The size of the buffer the decoder writes into.
     *
     * The buffer carries the size of the picture, so the decoder never has to stretch the
     * picture. While the size of the picture is unknown, the container is used — the picture
     * then fills the screen until the first configuration arrives.
     */
    fun surfaceSize(
        pictureWidth: Int,
        pictureHeight: Int,
        containerWidth: Int,
        containerHeight: Int,
    ): PictureBox {
        if (pictureWidth <= 0 || pictureHeight <= 0) {
            return PictureBox(containerWidth.coerceAtLeast(0), containerHeight.coerceAtLeast(0))
        }
        return PictureBox(pictureWidth, pictureHeight)
    }

    /**
     * The size of the rectangle that shows the picture without distortion.
     *
     * A picture wider than the container is fitted to the width (bars above and below), a
     * picture narrower than the container to the height (bars left and right). While the size
     * of the picture is unknown, the whole container is used.
     */
    fun targetSize(
        pictureWidth: Int,
        pictureHeight: Int,
        containerWidth: Int,
        containerHeight: Int,
    ): PictureBox {
        if (pictureWidth <= 0 || pictureHeight <= 0 || containerWidth <= 0 || containerHeight <= 0) {
            return PictureBox(containerWidth.coerceAtLeast(0), containerHeight.coerceAtLeast(0))
        }
        val pictureRatio = pictureWidth.toDouble() / pictureHeight
        val containerRatio = containerWidth.toDouble() / containerHeight
        return if (pictureRatio > containerRatio) {
            PictureBox(containerWidth, (containerWidth / pictureRatio).toInt().coerceAtLeast(1))
        } else {
            PictureBox((containerHeight * pictureRatio).toInt().coerceAtLeast(1), containerHeight)
        }
    }
}

/**
 * A width and a height in pixels — the size of a picture, of a buffer or of a rectangle.
 */
internal data class PictureBox(val width: Int, val height: Int)
