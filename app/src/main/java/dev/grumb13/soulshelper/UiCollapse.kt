package dev.grumb13.soulshelper

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout

private const val CHEVRON_SIZE_DP = 20
private const val ROTATED_HALF = 180f
private const val CHEVRON_START_DP = 8
private const val HEAD_RIPPLE = 0x1FFFFFFF
private const val RADIUS_THUMB_DP = 12f
private const val CHEVRON_ANIM_MS = 200L
private const val EXPAND_ANIM_MS = 220L

/** Tilstand og callbacks for [collapsible]: åben/lukket ved start, ved tryk og når udfoldningen er slut. */
internal class CollapsibleState(
    val open: Boolean,
    val onToggle: (Boolean) -> Unit,
    val onExpanded: (() -> Unit)?
)

/**
 * Gør [content] foldbar under [head]: tryk på hovedet folder ud/ind med en højde-animation,
 * så alt under kortet glider med i stedet for at hoppe. [CollapsibleState.onToggle] gemmer tilstanden;
 * [CollapsibleState.onExpanded] kaldes, når udfoldningen er færdig (fx for at rulle kortet helt frem).
 */
internal fun Ui.collapsible(ctx: Context, head: LinearLayout, content: View, state: CollapsibleState) {
    var isOpen = state.open
    var anim: ValueAnimator? = null
    val chev = icon(ctx, R.drawable.ic_chev, MUTED, CHEVRON_SIZE_DP).apply {
        rotation = if (state.open) ROTATED_HALF else 0f
    }
    head.addView(chev, (chev.layoutParams as LinearLayout.LayoutParams).apply {
        marginStart = ctx.dp(CHEVRON_START_DP)
    })
    content.visibility = if (state.open) View.VISIBLE else View.GONE
    content.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { anim?.cancel() }
    })
    head.isClickable = true
    head.foreground = RippleDrawable(
        ColorStateList.valueOf(HEAD_RIPPLE),
        null,
        rounded(ctx, WHITE, RADIUS_THUMB_DP)
    )
    fun describe() { head.stateDescription = if (isOpen) "Expanded" else "Collapsed" }
    describe()
    head.accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = android.widget.Button::class.java.name
            info.addAction(
                if (isOpen) AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                else AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND
            )
        }
        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
            if (action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE) {
                host.performClick()
                return true
            }
            return super.performAccessibilityAction(host, action, args)
        }
    }
    head.setOnClickListener {
        isOpen = !isOpen
        state.onToggle(isOpen); describe()
        chev.animate().rotation(if (isOpen) ROTATED_HALF else 0f).setDuration(CHEVRON_ANIM_MS).start()
        anim?.cancel()
        val lp = content.layoutParams
        val from = if (content.visibility == View.VISIBLE) content.height else 0
        val to = if (isOpen) {
            val w = (content.parent as View).let { it.width - it.paddingLeft - it.paddingRight }
            content.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            content.measuredHeight
        } else 0
        content.visibility = View.VISIBLE
        lp.height = from; content.layoutParams = lp
        anim = ValueAnimator.ofInt(from, to).apply {
            duration = EXPAND_ANIM_MS; interpolator = DecelerateInterpolator()
            addUpdateListener {
                lp.height = it.animatedValue as Int; content.layoutParams = lp
                content.alpha = if (to > 0) it.animatedFraction else 1f - it.animatedFraction
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: Animator) { cancelled = true }
                override fun onAnimationEnd(a: Animator) {
                    if (cancelled) return
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT; content.layoutParams = lp
                    content.alpha = 1f
                    if (isOpen) state.onExpanded?.invoke() else content.visibility = View.GONE
                }
            })
            start()
        }
    }
}
