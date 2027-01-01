package dev.grumb13.soulshelper.bubble

import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.grumb13.soulshelper.Content
import dev.grumb13.soulshelper.Ui
import dev.grumb13.soulshelper.Ui.dp

internal fun CollageTool.dp(v: Int) = svc.dp(v)

/** Stor knap på startarket. */
internal fun CollageTool.choice(res: Int, title: String, sub: String, onClick: () -> Unit): View =
    Ui.horizontal(svc).apply {
        minimumHeight = dp(CHOICE_MIN_HEIGHT_DP)
        setPadding(dp(CHOICE_PADDING_H_DP), dp(CHOICE_PADDING_V_DP), dp(CHOICE_PADDING_H_DP), dp(CHOICE_PADDING_V_DP))
        background = Ui.rounded(svc, Ui.CARD, CHOICE_RADIUS_DP, CHOICE_OUTLINE)
        foreground = RippleDrawable(
            ColorStateList.valueOf(RIPPLE_COLOR), null, Ui.rounded(svc, Ui.ON, CHOICE_RADIUS_DP)
        )
        addView(Ui.iconTile(svc, res, Content.collage.color, CHOICE_ICON_TILE_DP, CHOICE_ICON_TILE_RADIUS))
        addView(Ui.vertical(svc).apply {
            addView(Ui.text(svc, title, CHOICE_TITLE_TEXT_SP, Ui.ON, Ui.HEAVY))
            addView(Ui.text(svc, sub, CHOICE_SUB_TEXT_SP, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0) })
        }, Ui.lp(0, COLLAGE_WRAP, 1f).apply { marginStart = dp(CHOICE_ICON_GAP_DP) })
        setOnClickListener { onClick() }
        layoutParams = Ui.lp().apply { bottomMargin = dp(CHOICE_BOTTOM_GAP_DP) }
    }

internal fun CollageTool.note(s: String, action: String? = null, onAction: () -> Unit = {}): View =
    Ui.horizontal(svc).apply {
        minimumHeight = dp(NOTE_MIN_HEIGHT_DP)
        setPadding(dp(NOTE_PADDING_START_DP), 0, dp(NOTE_PADDING_END_DP), 0)
        background = Ui.rounded(svc, NOTE_BG, NOTE_RADIUS_DP)
        addView(
            Ui.text(svc, s, NOTE_TEXT_SP).apply {
                setPadding(0, dp(NOTE_TEXT_VERTICAL_PADDING_DP), 0, dp(NOTE_TEXT_VERTICAL_PADDING_DP))
            },
            Ui.lp(0, COLLAGE_WRAP, 1f)
        )
        action?.let { a ->
            addView(Ui.text(svc, a, NOTE_ACTION_TEXT_SP, Ui.CYAN, Ui.HEAVY).apply {
                gravity = Gravity.CENTER
                setPadding(dp(NOTE_ACTION_PADDING_DP), 0, dp(NOTE_ACTION_PADDING_DP), 0)
                setOnClickListener { onAction() }
            }, LinearLayout.LayoutParams(COLLAGE_WRAP, dp(NOTE_MIN_HEIGHT_DP)))
        }
        layoutParams = Ui.lp().apply { topMargin = dp(NOTE_TOP_GAP_DP) }
    }

internal fun CollageTool.button(
    label: String,
    kind: String = "sec",
    on: Boolean = true,
    onClick: () -> Unit
) = Ui.button(svc, label, kind, small = true, onClick).apply {
    minHeight = dp(BUTTON_MIN_HEIGHT_DP); maxLines = 2
    setPadding(dp(BUTTON_PADDING_DP), 0, dp(BUTTON_PADDING_DP), 0)
    isEnabled = on; if (!on) alpha = BUTTON_DISABLED_ALPHA
}

internal fun CollageTool.buttons(vararg b: View) = buttons(b.toList())

internal fun CollageTool.buttons(list: List<View>) = Ui.horizontal(svc).apply {
    list.forEachIndexed { i, v ->
        val weight = if ((v as TextView).text.length > BUTTON_WIDE_TEXT_CHARS) BUTTON_WIDE_WEIGHT else 1f
        addView(v, Ui.lp(0, -1, weight).apply {
            if (i > 0) marginStart = dp(BUTTON_GAP_DP)
        })
    }
}

/** Rund knap på 34 dp med et trykfelt på 44 dp. */
internal fun CollageTool.round(res: Int, desc: String, turn: Float = 0f, onClick: () -> Unit): View =
    FrameLayout(svc).apply {
        contentDescription = desc
        addView(View(svc).apply {
            background = Ui.rounded(svc, ROUND_BG, ROUND_RADIUS_DP)
        }, FrameLayout.LayoutParams(dp(ROUND_SIZE_DP), dp(ROUND_SIZE_DP), Gravity.CENTER))
        addView(Ui.icon(svc, res, Ui.ON, ROUND_ICON_DP).apply {
            rotation = turn
        }, FrameLayout.LayoutParams(dp(ROUND_ICON_SIZE_DP), dp(ROUND_ICON_SIZE_DP), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(ROUND_TOUCH_DP), dp(ROUND_TOUCH_DP))
        setOnClickListener { onClick() }
    }
