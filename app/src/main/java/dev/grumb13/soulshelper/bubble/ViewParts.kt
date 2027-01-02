package dev.grumb13.soulshelper.bubble

import android.animation.ValueAnimator

// Delt af BubbleView, MarkView og HintCard.
internal const val OPAQUE_ALPHA = 255
internal const val WHITE_TRACK_COLOR = 0x40FFFFFF
internal const val FULL_CIRCLE_DEGREES = 360f
internal const val ARC_SWEEP_DEGREES = 100f

/** En skjult visning skal ikke tegne 60 gange i sekundet. */
internal fun ValueAnimator?.run(visible: Boolean) { if (visible) this?.resume() else this?.pause() }
