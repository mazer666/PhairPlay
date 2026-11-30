package com.phairplay

import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.phairplay.util.Logger

/**
 * BackHandler — installs the Back handling of the main screen.
 *
 * WHAT: A small helper that registers an [OnBackPressedCallback] on the activity and
 * asks [BackActionResolver] what the button should do.
 *
 * WHY it is not part of [MainActivity]: the decision itself is pure and lives in
 * [BackActionResolver], where the JVM suite can check it. What is left here is the
 * wiring to the activity — the part that needs the Android framework and therefore
 * cannot be unit tested. Keeping it in its own file keeps the Activity below the
 * 400-line rule of `docs/CONTRIBUTING.md` and puts the whole policy of the Back
 * button in one place.
 *
 * WHY the receiver has to survive the button: on a television Back is the ordinary
 * way out of an app. Finishing the activity removed the task, and
 * [com.phairplay.service.PhairPlayService.onTaskRemoved] then stopped every receiver,
 * so the device vanished from the AirPlay and the DLNA pickers until the app was
 * opened again.
 *
 * HOW:
 *   - a sub-screen on the fragment back stack is left first,
 *   - a running session is ended — the sender's connection drops and the receiver
 *     advertises again,
 *   - otherwise the task moves to the back, exactly like the Home button.
 *
 * EXAMPLE:
 *   BackHandler.install(this, { isSessionOnScreen() }) { ServiceController.restart(this) }
 */
internal object BackHandler {

    /**
     * Registers the Back handling on [activity].
     *
     * @param activity          The activity whose Back button is handled.
     * @param isSessionOnScreen Tells whether something is on screen right now.
     * @param endSession        Ends the running session; the receiver stays alive.
     */
    fun install(
        activity: AppCompatActivity,
        isSessionOnScreen: () -> Boolean,
        endSession: () -> Unit
    ) {
        activity.onBackPressedDispatcher.addCallback(
            activity,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val action = BackActionResolver.resolve(
                        activity.supportFragmentManager.backStackEntryCount,
                        isSessionOnScreen()
                    )
                    when (action) {
                        BackActionResolver.BackAction.POP_BACK_STACK -> {
                            activity.supportFragmentManager.popBackStack()
                            return
                        }
                        BackActionResolver.BackAction.END_SESSION -> {
                            Logger.i("Back during a session — ending it, receiver keeps advertising")
                            endSession()
                        }
                        BackActionResolver.BackAction.BACKGROUND -> Unit
                    }
                    activity.moveTaskToBack(true)
                }
            }
        )
    }
}
