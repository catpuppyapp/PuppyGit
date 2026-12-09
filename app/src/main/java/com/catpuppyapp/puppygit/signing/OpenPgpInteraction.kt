package com.catpuppyapp.puppygit.signing

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import com.catpuppyapp.puppygit.play.pro.R
import com.catpuppyapp.puppygit.utils.AppModel
import com.catpuppyapp.puppygit.utils.MyLog
import java.lang.ref.WeakReference
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val TAG = "OpenPgpInteraction"

/**
 * Shows the screens of the OpenPGP provider (passphrase, permission, key selection) and waits for their result.
 * Needs a started activity, so a background commit (e.g. by the http service) which requires
 * user interaction fails instead of creating an unsigned commit.
 */
object OpenPgpInteraction {
    // used to identity caller, unique in the app
    const val REQUEST_CODE = 18452927
    private const val TIMEOUT_MINUTES = 5L

    private var activity = WeakReference<Activity>(null)

    @Volatile
    private var pending: CompletableFuture<Pair<Int, Intent?>>? = null

    fun onActivityStarted(a: Activity) {
        activity = WeakReference(a)
    }

    fun onActivityStopped(a: Activity) {
        if (activity.get() === a) {
            activity = WeakReference(null)
        }
    }

    fun onActivityResult(resultCode: Int, data: Intent?) {
        pending?.complete(resultCode to data)
    }

    fun cancel() {
        pending?.complete(Activity.RESULT_CANCELED to null)
    }

    /**
     * Blocks the calling thread, never call it on the main thread.
     *
     * @return the request to retry with, or null if the user cancelled
     */
    @Synchronized
    fun await(pendingIntent: PendingIntent, lastRequest: Intent): Intent? {
        val context = AppModel.realAppContext
        val host = activity.get() ?: throw OpenPgpSigningException(context.getString(R.string.openpgp_requires_interaction))

        val future = CompletableFuture<Pair<Int, Intent?>>()
        pending = future
        try {
            host.runOnUiThread {
                try {
                    // since Android 14, must allow the provider's PendingIntent to start its activity
                    val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        @Suppress("DEPRECATION")
                        ActivityOptions.makeBasic()
                            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                            .toBundle()
                    } else {
                        null
                    }

                    host.startIntentSenderForResult(pendingIntent.intentSender, REQUEST_CODE, null, 0, 0, 0, options)
                } catch (e: Exception) {
                    MyLog.e(TAG, "#await: start provider activity failed: ${e.stackTraceToString()}")
                    future.completeExceptionally(e)
                }
            }

            val (resultCode, data) = future.get(TIMEOUT_MINUTES, TimeUnit.MINUTES)
            return if (resultCode == Activity.RESULT_OK) data ?: lastRequest else null
        } catch (e: TimeoutException) {
            return null
        } catch (e: java.util.concurrent.ExecutionException) {
            throw OpenPgpSigningException(e.cause?.localizedMessage ?: "start OpenPGP provider failed", e)
        } finally {
            pending = null
        }
    }
}
