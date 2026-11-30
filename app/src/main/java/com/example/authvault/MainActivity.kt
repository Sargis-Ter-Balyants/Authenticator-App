package com.example.authvault

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.authvault.transfer.DocumentSelection
import com.example.authvault.transfer.TransferPicker
import dagger.hilt.android.AndroidEntryPoint
import java.util.UUID

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val model: VaultModel by viewModels()
    private val documents: DocumentSelection by viewModels()
    lateinit var picker: TransferPicker
        private set
    private var covered by mutableStateOf(true)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                covered = true
                model.vault.lock()
            }
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var clipMarker: String? = null
    private var expires = 0L
    private val clearExpired = Runnable { expireClipboard() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        picker = TransferPicker(this, documents)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        window.decorView.importantForContentCapture = android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent { VaultApp(this, model, covered) }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // AndroidX views and IMEs can contribute saveable text. Start a fresh route after recreation.
        outState.clear()
    }
    override fun onStart() {
        super.onStart()
        model.foreground()
    }
    override fun onResume() {
        super.onResume()
        covered = false
        model.commerce.refresh()
    }
    override fun onPause() {
        covered = true
        super.onPause()
    }
    override fun onStop() {
        if (!isChangingConfigurations) model.background()
        super.onStop()
    }
    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (focused) expireClipboard()
    }
    override fun onDestroy() {
        unregisterReceiver(receiver)
        handler.removeCallbacks(clearExpired)
        super.onDestroy()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val obscured = MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED
        return if (event.flags and obscured != 0) true else super.dispatchTouchEvent(event)
    }
    fun copyCode(code: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val marker = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(getString(R.string.clip_label), code)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
            putString("authvault.clip", marker)
        }
        clipboard.setPrimaryClip(clip)
        clipMarker = marker
        expires = SystemClock.elapsedRealtime() + 30_000L
        handler.removeCallbacks(clearExpired)
        handler.postDelayed(clearExpired, 30_000L)
    }
    private fun expireClipboard() {
        val marker = clipMarker ?: return
        if (!hasWindowFocus() || SystemClock.elapsedRealtime() < expires) return
        val clipboard = getSystemService(ClipboardManager::class.java)
        if (clipboard.primaryClipDescription?.extras?.getString("authvault.clip") == marker) clipboard.clearPrimaryClip()
        clipMarker = null
    }
}
