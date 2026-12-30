package com.phairplay.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.TextView
import com.phairplay.airplay.StreamStats
import com.phairplay.media.PictureBox
import com.phairplay.media.PictureFit
import com.phairplay.util.Logger

/**
 * StreamingScreen — the full-screen view that shows the mirrored picture.
 *
 * WHY a SurfaceView and not a TextureView: with a TextureView the decoded frames reach the
 * screen through the SurfaceTexture of the view, and Fire OS converts that path wrongly — red
 * appears as blue and blue as orange, while green stays correct (GitHub issue #36, reported on
 * a Fire TV 4K with Fire OS 7.7.1.3). A SurfaceView hands the decoder the surface of the
 * display itself, so no conversion step sits between the hardware decoder and the panel.
 *
 * HOW: the SurfaceView carries the picture in two sizes. The buffer the decoder writes into has
 * the size of the picture ([PictureFit.surfaceSize]) and is fixed, so a change of the picture
 * size resizes the buffer instead of replacing the Surface — the decoder keeps the surface it
 * was built for. The view shows that buffer in the rectangle that fits the picture into the
 * screen without distortion ([PictureFit.targetSize]).
 */
class StreamingScreen @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    private val surfaceView = SurfaceView(context)
    @Volatile private var surface: Surface? = null
    private val debugView = TextView(context).apply {
        setTextColor(Color.parseColor("#FF00FF66"))
        setBackgroundColor(Color.parseColor("#A6000000"))
        textSize = 13f
        typeface = Typeface.MONOSPACE
        setPadding(24, 16, 24, 16)
        visibility = GONE
    }
    private var appliedBuffer: PictureBox? = null
    private var appliedTarget: PictureBox? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            applyAspectFit()
            if (StreamStats.overlayEnabled) {
                debugView.visibility = VISIBLE
                debugView.text = StreamStats.summary()
            } else {
                debugView.visibility = GONE
            }
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    init {
        // Black backing so the letterbox/pillarbox bars are black and not transparent.
        setBackgroundColor(Color.BLACK)
        addView(surfaceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            gravity = Gravity.CENTER
        })
        addView(debugView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START; topMargin = 48; leftMargin = 48
        })
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surface = holder.surface
                Logger.d("StreamingScreen: surface created ${holder.surfaceFrame}")
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                Logger.d("StreamingScreen: surface changed ${width}x${height}")
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surface = null
                Logger.d("StreamingScreen: surface destroyed")
            }
        })
    }

    /**
     * The Surface the decoded frames are written into, or null while the view has no surface.
     *
     * The caller (the mirror server) must rebuild its decoder when the Surface changes — the
     * view drops the surface when the app goes to the background and creates a new one when it
     * comes back.
     */
    fun getSurface(): Surface? = surface

    /**
     * Sizes the picture surface and the view so that the picture keeps its aspect ratio.
     *
     * The buffer of the surface carries the size of the picture (the decoder fills it edge to
     * edge), the view shows it in the rectangle that fits the screen.
     */
    private fun applyAspectFit() {
        StreamStats.displayRefreshHz = display?.refreshRate ?: 0f
        if (width <= 0 || height <= 0) return
        val pictureWidth = StreamStats.videoWidth
        val pictureHeight = StreamStats.videoHeight
        val buffer = PictureFit.surfaceSize(pictureWidth, pictureHeight, width, height)
        val target = PictureFit.targetSize(pictureWidth, pictureHeight, width, height)
        if (buffer == appliedBuffer && target == appliedTarget) return
        appliedBuffer = buffer
        appliedTarget = target
        applyBufferSize(pictureWidth, pictureHeight, buffer)
        (surfaceView.layoutParams as LayoutParams).let { params ->
            params.width = target.width
            params.height = target.height
            params.gravity = Gravity.CENTER
            surfaceView.layoutParams = params
        }
        StreamStats.videoSurfaceSize = "${buffer.width}x${buffer.height}"
    }

    /**
     * Fixes the size of the buffer the decoder writes into.
     *
     * A fixed buffer keeps its size when the view is resized, so a change of the picture size
     * never replaces the Surface the decoder was built for. While the size of the picture is
     * unknown, the buffer follows the view.
     */
    private fun applyBufferSize(pictureWidth: Int, pictureHeight: Int, buffer: PictureBox) {
        if (pictureWidth <= 0 || pictureHeight <= 0 || buffer.width <= 0 || buffer.height <= 0) {
            surfaceView.holder.setSizeFromLayout()
            return
        }
        surfaceView.holder.setFixedSize(buffer.width, buffer.height)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(tick)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    companion object { private const val REFRESH_MS = 200L }
}
