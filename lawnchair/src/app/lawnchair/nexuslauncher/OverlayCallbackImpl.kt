package app.lawnchair.nexuslauncher

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.widget.Toast
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.lawnchair.FeedBridge
import app.lawnchair.LawnchairLauncher
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherPrefs
import com.android.systemui.plugins.shared.LauncherOverlayManager
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlay
import com.android.systemui.plugins.shared.LauncherOverlayManager.LauncherOverlayCallbacks
import com.google.android.libraries.launcherclient.ISerializableScrollCallback
import com.google.android.libraries.launcherclient.LauncherClient
import com.google.android.libraries.launcherclient.LauncherClientCallbacks
import com.google.android.libraries.launcherclient.LauncherClientService
import com.google.android.libraries.launcherclient.StaticInteger

/**
 * Implements [LauncherOverlay] and passes all the corresponding events to [LauncherClient],
 * see [LauncherClientService.setClient].
 *
 * Implements [LauncherClientCallbacks] and sends all the corresponding callbacks to [Launcher].
 */
class OverlayCallbackImpl(private val mLauncher: LawnchairLauncher) :
    LauncherOverlay,
    LauncherClientCallbacks,
    LauncherOverlayManager,
    ISerializableScrollCallback {
    private val mClient: LauncherClient
    private var mFlagsChanged = false
    private var mLauncherOverlayCallbacks: LauncherOverlayCallbacks? = null
    private var mWasOverlayAttached = false
    private var mFlags = 0

    // Fallback for Google app 17.83+: the DrawerOverlayService rejects third-party launchers,
    // but Discover is still reachable through MinusOneActivity (needs SYSTEM_APPLICATION_OVERLAY).
    private var feedEnabled = false
    private var realOverlayAttached = false
    private var fallbackEnabled = false
    private var fallbackDistance = 0f
    private var fallbackVelocity = 0f
    private var deniedHintShown = false

    // Declared before init: it is registered there.
    private val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = mClient.onStart()
        override fun onResume(owner: LifecycleOwner) {
            mClient.onResume()
            updateOverlayTarget()
        }
        override fun onPause(owner: LifecycleOwner) = mClient.onPause()
        override fun onStop(owner: LifecycleOwner) = mClient.onStop()
        override fun onDestroy(owner: LifecycleOwner) {
            owner.lifecycle.removeObserver(this)
        }
    }

    init {
        val prefs = PreferenceManager2.getInstance(mLauncher)
        val enableFeed = prefs.enableFeed.firstCached()
        feedEnabled = enableFeed
        mClient = LauncherClient(
            mLauncher,
            this,
            StaticInteger((if (enableFeed) 1 else 0) or 2 or 4 or 8),
        )
        // Launcher3 can hold back the overlay lifecycle callbacks (mDeferOverlayCallbacks) and,
        // e.g. when home is started by another recents provider, never release them. The feed
        // client then never connects. Follow the activity lifecycle directly as well; the
        // LauncherClient calls are idempotent, so the regular forwarded callbacks stay harmless.
        mLauncher.lifecycle.addObserver(lifecycleObserver)
    }

    fun reconnect() {
        mClient.reconnect()
    }

    fun setEnableFeed(enable: Boolean) {
        feedEnabled = enable
        mClient.setEnableFeed(enable)
        reconnect()
        updateOverlayTarget()
    }

    private fun minusOneIntent() = Intent()
        .setComponent(ComponentName(GSA_PACKAGE, MINUS_ONE_ACTIVITY))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun canUseMinusOneActivity(): Boolean {
        if (mLauncher.checkSelfPermission(PERMISSION_SYSTEM_APPLICATION_OVERLAY) != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        return try {
            mLauncher.packageManager.resolveActivity(minusOneIntent(), 0) != null
        } catch (_: Exception) {
            false
        }
    }

    /** Hooks the swipe-right gesture to the real overlay, the Discover fallback, or nothing. */
    private fun updateOverlayTarget() {
        val fallback = feedEnabled && !realOverlayAttached && canUseMinusOneActivity()
        if (fallback == fallbackEnabled) return
        fallbackEnabled = fallback
        if (!realOverlayAttached) {
            mLauncher.setLauncherOverlay(if (fallback) this else null)
        }
    }

    private fun openMinusOne() {
        try {
            val options = ActivityOptions.makeCustomAnimation(mLauncher, android.R.anim.slide_in_left, 0)
            mLauncher.startActivity(minusOneIntent(), options.toBundle())
        } catch (e: Exception) {
            Log.w(TAG, "Unable to open Discover via MinusOneActivity", e)
            if (!deniedHintShown) {
                deniedHintShown = true
                Toast.makeText(
                    mLauncher,
                    "Discover blocked: adb shell appops set ${mLauncher.packageName} SYSTEM_APPLICATION_OVERLAY allow",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    override fun onDeviceProvideChanged() {
        mClient.redraw()
    }

    override fun onAttachedToWindow() {
        mClient.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        mClient.onDetachedFromWindow()
    }

    override fun openOverlay() {
        if (!realOverlayAttached && fallbackEnabled) {
            openMinusOne()
        } else {
            mClient.showOverlay(true)
        }
    }

    override fun hideOverlay(animate: Boolean) {
        mClient.hideOverlay(animate)
    }

    override fun hideOverlay(duration: Int) {
        mClient.hideOverlay(duration)
    }

    fun onActivityCreated(activity: Activity, bundle: Bundle?) = Unit

    override fun onActivityStarted() {
        mClient.onStart()
    }

    override fun onActivityResumed() {
        mClient.onResume()
    }

    override fun onActivityPaused() {
        mClient.onPause()
    }

    override fun onActivityStopped() {
        mClient.onStop()
    }

    fun onActivitySaveInstanceState(activity: Activity, bundle: Bundle) = Unit

    override fun onActivityDestroyed() {
        mClient.onDestroy()
    }

    override fun onOverlayScrollChanged(progress: Float) {
        mLauncherOverlayCallbacks?.onOverlayScrollChanged(progress)
    }

    override fun onServiceStateChanged(overlayAttached: Boolean, hotwordActive: Boolean) {
        onServiceStateChanged(overlayAttached)
    }

    override fun onServiceStateChanged(overlayAttached: Boolean) {
        if (overlayAttached != mWasOverlayAttached) {
            mWasOverlayAttached = overlayAttached
            realOverlayAttached = overlayAttached
            fallbackEnabled = !overlayAttached && feedEnabled && canUseMinusOneActivity()
            mLauncher.setLauncherOverlay(if (overlayAttached || fallbackEnabled) this else null)
        }
    }

    override fun onScrollInteractionBegin() {
        if (realOverlayAttached) {
            mClient.startScroll()
        } else {
            fallbackDistance = 0f
            fallbackVelocity = 0f
        }
    }

    override fun onScrollInteractionEnd() {
        if (realOverlayAttached) {
            mClient.endScroll()
        } else if (fallbackEnabled) {
            val flung = fallbackDistance > FALLBACK_MIN_FLING_DISTANCE &&
                kotlin.math.abs(fallbackVelocity) > FALLBACK_MIN_FLING_VELOCITY
            if (fallbackDistance > FALLBACK_OPEN_DISTANCE || flung) {
                openMinusOne()
            }
            fallbackDistance = 0f
        }
    }

    override fun onScrollChange(progress: Float, rtl: Boolean) {
        if (realOverlayAttached) {
            mClient.setScroll(progress)
        } else {
            fallbackDistance = progress
        }
    }

    override fun onFlingVelocity(velocity: Float) {
        fallbackVelocity = velocity
    }

    override fun setOverlayCallbacks(callbacks: LauncherOverlayCallbacks?) {
        mLauncherOverlayCallbacks = callbacks
    }

    override fun setPersistentFlags(flags: Int) {
        val newFlags = flags and (8 or 16)
        if (newFlags != mFlags) {
            mFlagsChanged = true
            mFlags = newFlags
            LauncherPrefs.getDevicePrefs(mLauncher).edit().putInt(PREF_PERSIST_FLAGS, newFlags).apply()
        }
    }

    companion object {
        private const val PREF_PERSIST_FLAGS = "pref_persistent_flags"
        private const val TAG = "OverlayCallbackImpl"
        private const val GSA_PACKAGE = "com.google.android.googlequicksearchbox"
        private const val MINUS_ONE_ACTIVITY =
            "com.google.android.apps.search.googleapp.launcher.minusone.activity.MinusOneActivity"
        private const val PERMISSION_SYSTEM_APPLICATION_OVERLAY =
            "android.permission.SYSTEM_APPLICATION_OVERLAY"
        private const val FALLBACK_OPEN_DISTANCE = 0.12f
        private const val FALLBACK_MIN_FLING_DISTANCE = 0.02f
        private const val FALLBACK_MIN_FLING_VELOCITY = 800f

        fun minusOneAvailable(context: Context): Boolean {
            return FeedBridge.useBridge(context) ||
                context.applicationInfo.flags and
                (ApplicationInfo.FLAG_DEBUGGABLE or ApplicationInfo.FLAG_SYSTEM) != 0
        }
    }
}
