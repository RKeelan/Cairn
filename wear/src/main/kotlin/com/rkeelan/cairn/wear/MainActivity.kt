package com.rkeelan.cairn.wear

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rkeelan.cairn.link.InteractionTimer
import com.rkeelan.cairn.link.Link
import com.rkeelan.cairn.wear.ui.WatchApp
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

class MainActivity : ComponentActivity() {
    // Times taps from the touch to the frame that shows their result, and logs them under the tag Cairn (docs/performance.md, "Taps").
    private val interactions = InteractionTimer(
        commits = { action -> window.decorView.viewTreeObserver.registerFrameCommitCallback(action) },
        now = System::nanoTime,
        log = { Log.i(TAG, it) },
    )

    private val model: WatchViewModel by viewModels { WatchViewModel.Factory }

    // The count Ongoing last showed, so that it can show it once the watch's owner allows notifications.
    private var toBuy: Int? = null

    // Lint objects to the old Fragment that Play services brings in, but this is a ComponentActivity, which uses no Fragment.
    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val askToNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        toBuy?.let { if (granted) Ongoing.show(this, it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tells the phone which watch app this is, so that it can offer to update an old one.
        lifecycleScope.launch {
            try {
                Link.publishWatchApp(this@MainActivity)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not tell the phone the watch app's version", e)
            }
        }
        // The phone follows the server only while its own app is open, so each time this app comes to the front, it asks the phone to catch up.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    Link.askForSync(this@MainActivity)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not ask the phone to sync", e)
                }
            }
        }
        // Keeps Cairn on screen while there is something to buy. Each time the app comes to the front, the hold starts again.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.stayOnScreen.collect { left ->
                    toBuy = left
                    if (left == null) Ongoing.end(this@MainActivity) else Ongoing.show(this@MainActivity, left)
                }
            }
        }
        setContent { WatchApp(model, interactions) }
    }

    override fun onDestroy() {
        // Swiping out of the app closes it, which means the shopping is done. Pressing the button leaves it open, with its icon on the watch face.
        if (isFinishing) Ongoing.end(this)
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = interactions.dispatching(ev.eventTimeNanos) { super.dispatchTouchEvent(ev) }

    private companion object {
        const val TAG = "Cairn"
    }
}
