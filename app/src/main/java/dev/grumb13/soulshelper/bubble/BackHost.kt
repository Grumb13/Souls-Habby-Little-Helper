package dev.grumb13.soulshelper.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * Rammen om viften, arkene og guidekortet. Den har fokus, så Tilbage lukker laget og ikke rammer spillet.
 * [immersive]: spillet har skjult statuslinjen; den skal ikke dukke op, fordi fokus flytter hertil.
 */
@SuppressLint("ViewConstructor")
class BackHost(
    ctx: Context,
    val content: View,
    private val immersive: Boolean,
    private val onBack: () -> Unit
) : FrameLayout(ctx) {
    private var callback: OnBackInvokedCallback? = null

    init { addView(content, LayoutParams(-1, -1)) }

    private fun back() { if (content is OrbitWheelView) content.close() else onBack() }

    private var fromBottom = false

    /** Et strøg op fra bunden (hjem eller appvisning) overtages af Android: laget må ikke blive liggende ovenpå. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val home = rootWindowInsets?.getInsetsIgnoringVisibility(
                    WindowInsets.Type.mandatorySystemGestures()
                )?.bottom
                    ?: 0
                fromBottom = e.y >= height - home
            }
            MotionEvent.ACTION_CANCEL -> if (fromBottom) back()
        }
        return handled
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) back()
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (immersive) windowInsetsController?.let {
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            it.hide(WindowInsets.Type.statusBars())   // ikke hjem-stregen: uden den kræver hjem og appvisning to strøg
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) callback = OnBackInvokedCallback { back() }.also {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) callback?.let {
            findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it)
        }
        callback = null
        super.onDetachedFromWindow()
    }
}
