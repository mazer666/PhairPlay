package com.phairplay

import com.phairplay.util.Logger
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.phairplay.airplay.NowPlayingInfo
import com.phairplay.service.PhotoFrame
import com.phairplay.service.ProtocolState
import com.phairplay.service.ServiceController
import com.phairplay.ui.FragmentNavigator
import com.phairplay.ui.NowPlayingScreen
import com.phairplay.ui.PhotoScreen
import com.phairplay.ui.PinScreen
import com.phairplay.ui.ServiceConnectionBinder
import com.phairplay.ui.StreamingScreen

/**
 * MainActivity — The single Activity hosting PhairPlay's navigation and fragments.
 *
 * WHY: PhairPlay uses a single-Activity architecture with Fragment-based navigation.
 * This is the recommended pattern for Android TV apps: one Activity with swappable
 * Fragments avoids the overhead of Activity transitions and keeps the Leanback
 * launcher integration simple.
 *
 * Layout structure:
 *   ┌─ Nav Panel ──┬─ Content (FrameLayout) ─────────────────┐
 *   │  Home        │  HomeFragment  OR  SettingsFragment      │
 *   │  Settings    │                                          │
 *   └──────────────┴──────────────────────────────────────────┘
 *   [streaming_container] — full-screen overlay (GONE when idle)
 *
 * HOW: D-pad left/right navigation between nav panel and content area.
 * The nav panel items switch fragments. PhairPlayService is started on app launch.
 *
 * The two helpers keep the Activity itself small: [FragmentNavigator] owns the nav
 * panel and the fragment transactions, [ServiceConnectionBinder] owns the binding to
 * PhairPlayService and mirrors the service state into the overlay decision.
 */
class MainActivity : AppCompatActivity() {

    // UI references
    private lateinit var navItemHome: TextView
    private lateinit var navItemSettings: TextView
    private lateinit var contentContainer: FrameLayout
    private lateinit var streamingContainer: FrameLayout

    // The SurfaceView for full-screen video output
    private lateinit var streamingScreen: StreamingScreen
    private lateinit var photoScreen: PhotoScreen
    private lateinit var nowPlayingScreen: NowPlayingScreen
    private lateinit var pinScreen: PinScreen

    // Navigation — owns the nav panel highlight and the content fragment swap.
    private lateinit var navigator: FragmentNavigator

    // Service binding — gives access to state flows for showing/hiding the streaming overlay
    private lateinit var binder: ServiceConnectionBinder

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        Logger.d("MainActivity created")
        bindViews()
        setupOverlayScreens()
        setupNavigation()
        setupServiceBinding()

        // Show HomeFragment on first launch
        if (savedInstanceState == null) {
            navigator.showHome()
        }

        setupBackHandling()

        // Start the service immediately so it's running before any sender discovers us
        ServiceController.start(this)

        // Android 13+ requires an explicit runtime grant for POST_NOTIFICATIONS
        requestNotificationPermission()
    }

    override fun onStart() {
        super.onStart()
        // Bind so we can observe StateFlows and supply the video Surface
        binder.bind()
    }

    override fun onStop() {
        super.onStop()
        // Clear surface reference before unbinding to avoid holding a dead Surface
        binder.unbind()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Back no longer finishes the activity (see setupBackHandling), so this branch is only
        // reached when something else finishes it. isFinishing distinguishes a real exit from a
        // config-change recreation (where the service must keep running).
        if (isFinishing) {
            Logger.d("MainActivity finishing — stopping service so mirroring doesn't linger")
            ServiceController.stop(this)
        } else {
            Logger.d("MainActivity destroyed (recreation) — leaving service running")
        }
    }

    /**
     * Back on the last screen sends the app to the background instead of finishing it.
     *
     * WHY: on a TV, Back is the usual way out of an app. Finishing the activity removed the task,
     * and [com.phairplay.service.PhairPlayService.onTaskRemoved] then stopped every receiver, so
     * the device vanished from AirPlay/DLNA pickers until the app was opened again. Moving the
     * task to the back behaves like Home: the receiver keeps advertising. Swiping the app away
     * from Recents still removes the task and stops the service, as before.
     *
     * A session on screen still ends on Back, as it did when Back closed the app: restarting the
     * receivers drops the sender's connection and re-advertises straight away.
     *
     * WHY the decision lives in [BackActionResolver]: this class is an AppCompatActivity and
     * cannot be instantiated in a JVM unit test, so the rule would otherwise be untested.
     */
    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val action = BackActionResolver.resolve(
                    supportFragmentManager.backStackEntryCount,
                    isSessionOnScreen()
                )
                when (action) {
                    BackActionResolver.BackAction.POP_BACK_STACK -> {
                        supportFragmentManager.popBackStack()
                        return
                    }
                    BackActionResolver.BackAction.END_SESSION -> {
                        Logger.i("Back during a session — ending it, receiver keeps advertising")
                        ServiceController.restart(this@MainActivity)
                    }
                    BackActionResolver.BackAction.BACKGROUND -> Unit
                }
                moveTaskToBack(true)
            }
        })
    }

    /**
     * Reports whether something is on screen right now — the pairing PIN, the now-playing
     * card, the photo screen or a connected sender.
     */
    private fun isSessionOnScreen(): Boolean = BackActionResolver.isSessionActive(
        pairingPin = binder.pairingPin,
        nowPlaying = binder.nowPlaying,
        photoFrame = binder.photoFrame,
        airPlayState = binder.airPlayState,
        dlnaState = binder.dlnaState
    )

    // ─── View Setup ──────────────────────────────────────────────────────────

    private fun bindViews() {
        navItemHome       = findViewById(R.id.nav_item_home)
        navItemSettings   = findViewById(R.id.nav_item_settings)
        contentContainer  = findViewById(R.id.content_container)
        streamingContainer = findViewById(R.id.streaming_container)
    }

    /**
     * Creates the StreamingScreen (SurfaceView for video) and adds it to the
     * streaming_container. Created eagerly so the Surface is ready before streaming starts.
     */
    private fun setupOverlayScreens() {
        streamingScreen = StreamingScreen(this)
        photoScreen = PhotoScreen(this)
        nowPlayingScreen = NowPlayingScreen(this)
        pinScreen = PinScreen(this)
        streamingContainer.addView(streamingScreen)
        streamingContainer.addView(photoScreen)
        streamingContainer.addView(nowPlayingScreen)
        streamingContainer.addView(pinScreen)
        photoScreen.visibility = View.GONE
        nowPlayingScreen.visibility = View.GONE
        pinScreen.visibility = View.GONE
    }

    /**
     * Creates the [FragmentNavigator] and sets up click listeners for the navigation
     * panel items. The navigator also updates the visual selected state (text color)
     * of the active item.
     */
    private fun setupNavigation() {
        navigator = FragmentNavigator(supportFragmentManager, this, navItemHome, navItemSettings)
        navigator.setupNavigation()
    }

    /**
     * Creates the [ServiceConnectionBinder] that binds the Activity to PhairPlayService.
     *
     * The binder mirrors the service state and reports every change through
     * [updateOverlay], so the overlay always reflects the current session.
     */
    private fun setupServiceBinding() {
        binder = ServiceConnectionBinder(
            context = this,
            scope = lifecycleScope,
            surfaceProvider = { getVideoSurface() },
            onStateChanged = { updateOverlay() }
        )
    }

    /**
     * Shows the full-screen streaming overlay (called by PhairPlayService
     * via a state update or broadcast when a stream becomes active).
     *
     * Hides the nav panel and content area to give the stream the full screen.
     */
    fun showStreamingScreen() {
        photoScreen.visibility = View.GONE
        nowPlayingScreen.visibility = View.GONE
        nowPlayingScreen.clear()
        pinScreen.visibility = View.GONE
        streamingScreen.visibility = View.VISIBLE
        streamingContainer.visibility = View.VISIBLE
        streamingContainer.bringToFront()
        setKeepScreenOn(true)
    }

    fun showPhotoScreen(photoFrame: PhotoFrame) {
        if (photoScreen.showPhoto(photoFrame.bytes)) {
            streamingScreen.visibility = View.GONE
            nowPlayingScreen.visibility = View.GONE
            pinScreen.visibility = View.GONE
            photoScreen.visibility = View.VISIBLE
            streamingContainer.visibility = View.VISIBLE
            streamingContainer.bringToFront()
            setKeepScreenOn(true)
        }
    }

    /** Shows the audio-only now-playing card (AirPlay audio with no video). */
    fun showNowPlayingScreen(info: NowPlayingInfo) {
        nowPlayingScreen.update(info)
        streamingScreen.visibility = View.GONE
        photoScreen.visibility = View.GONE
        pinScreen.visibility = View.GONE
        nowPlayingScreen.visibility = View.VISIBLE
        streamingContainer.visibility = View.VISIBLE
        streamingContainer.bringToFront()
        // Audio-only too: the sender is streaming, so the TV must not doze off mid-track.
        setKeepScreenOn(true)
    }

    /**
     * Hides the streaming overlay and returns to the normal app UI.
     * Called when a stream ends.
     */
    fun hideStreamingScreen() {
        photoScreen.clearPhoto()
        photoScreen.visibility = View.GONE
        nowPlayingScreen.clear()
        nowPlayingScreen.visibility = View.GONE
        pinScreen.visibility = View.GONE
        streamingScreen.visibility = View.VISIBLE
        streamingContainer.visibility = View.GONE
        setKeepScreenOn(false)
    }

    /**
     * Holds the display awake for as long as something is actually being received.
     *
     * Without this the TV's own screensaver / power-saving timer fires straight through an
     * active session — mirroring simply stops being watchable after the timeout, which is
     * what every other casting app avoids. `FLAG_KEEP_SCREEN_ON` is the right instrument
     * rather than a `PowerManager` wake lock: it needs no permission, it is scoped to this
     * window, and Android drops it automatically if the activity goes away, so a crash or a
     * forgotten `false` can never leave the panel burning indefinitely.
     *
     * Set from every path that raises or lowers the overlay: mirroring, photos, and
     * audio-only now-playing all count as "in use".
     */
    private fun setKeepScreenOn(keepOn: Boolean) {
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        Logger.d("Keep-screen-on: $keepOn")
    }

    /** Returns the SurfaceView Surface for the VideoDecoder. */
    fun getVideoSurface() = streamingScreen.getSurface()

    /**
     * Routes TV-remote media keys to the AirPlay sender (DACP reverse control) while audio-only or a
     * stream is showing — so the remote can play/pause/skip what the Mac/iPhone is streaming. Returns
     * false for other keys so normal navigation is unaffected.
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        val overlayActive = binder.nowPlaying != null ||
            binder.airPlayState == ProtocolState.CONNECTED ||
            binder.dlnaState == ProtocolState.CONNECTED
        if (overlayActive) {
            val command = when (keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
                android.view.KeyEvent.KEYCODE_DPAD_CENTER -> com.phairplay.airplay.DacpClient.CMD_PLAY_PAUSE
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
                android.view.KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> com.phairplay.airplay.DacpClient.CMD_NEXT
                android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                android.view.KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> com.phairplay.airplay.DacpClient.CMD_PREV
                android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> com.phairplay.airplay.DacpClient.CMD_FF
                android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> com.phairplay.airplay.DacpClient.CMD_REW
                else -> null
            }
            if (command != null) {
                if (binder.dlnaState == ProtocolState.CONNECTED) {
                    val dlnaCommand = when (keyCode) {
                        android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> com.phairplay.dlna.DlnaReceiver.COMMAND_PAUSE
                        android.view.KeyEvent.KEYCODE_MEDIA_STOP -> com.phairplay.dlna.DlnaReceiver.COMMAND_STOP
                        else -> com.phairplay.dlna.DlnaReceiver.COMMAND_PLAY_PAUSE
                    }
                    binder.sendDlnaRemoteCommand(dlnaCommand)
                } else {
                    binder.sendAirPlayRemoteCommand(command)
                }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Requests POST_NOTIFICATIONS permission on Android 13+ (API 33+).
     * On older versions the permission is granted automatically with the manifest declaration.
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    PERMISSION_REQUEST_NOTIFICATIONS
                )
            }
        }
    }

    companion object {
        private const val PERMISSION_REQUEST_NOTIFICATIONS = 1001
    }

    // ─── Streaming overlay ────────────────────────────────────────────────────

    /**
     * Decides which overlay the current session state calls for and shows it.
     *
     * Called by the [ServiceConnectionBinder] after every mirrored state change.
     */
    private fun updateOverlay() {
        val photoFrame = binder.photoFrame
        val nowPlaying = binder.nowPlaying
        val pin = binder.pairingPin
        when {
            // PIN pairing (access control) happens before streaming — show the code over everything.
            pin != null -> showPinScreen(pin)
            // Audio-only AirPlay (system audio, Music, podcasts): show the now-playing card instead
            // of the black video surface. Set whenever audio plays without video.
            nowPlaying != null -> showNowPlayingScreen(nowPlaying)
            photoFrame != null -> showPhotoScreen(photoFrame)
            binder.airPlayState == ProtocolState.CONNECTED -> showStreamingScreen()
            binder.dlnaState == ProtocolState.CONNECTED -> showStreamingScreen()
            else -> hideStreamingScreen()
        }
    }

    /** Shows the AirPlay pairing PIN over the full screen during SRP pair-setup. */
    fun showPinScreen(pin: String) {
        pinScreen.setPin(pin)
        streamingScreen.visibility = View.GONE
        photoScreen.visibility = View.GONE
        nowPlayingScreen.visibility = View.GONE
        pinScreen.visibility = View.VISIBLE
        streamingContainer.visibility = View.VISIBLE
        streamingContainer.bringToFront()
    }
}
