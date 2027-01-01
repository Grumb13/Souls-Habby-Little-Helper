package dev.grumb13.soulshelper

import android.content.Context
import android.view.View

private const val BENCH_ASPECT_W = 9f
private const val BENCH_ASPECT_H = 16f

internal abstract class BenchView(ctx: Context) : View(ctx) {
    open val primaryLabel: String = "Reset"
    var bottomInset: Int = 0
    var topInset: Int = 0
    var leftInset: Int = 0
    var rightInset: Int = 0
    protected fun area(): PracticeArea =
        PracticeGeometry.area(width, height, leftInset, topInset, rightInset, bottomInset)
    protected fun effW(): Float = minOf(width.toFloat(), height * BENCH_ASPECT_W / BENCH_ASPECT_H)
    open val luckyGoalValue: Int? get() = null
    abstract fun onPrimary()
    open fun extraControl(ctx: Context): View? = null
    open fun onInsetsChanged() = Unit
    open fun onStopBench() = Unit
}

