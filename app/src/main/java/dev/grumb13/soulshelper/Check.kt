package dev.grumb13.soulshelper

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.grumb13.soulshelper.Ui.dp

/** Ét tjek på setup-listen: [fix] er null, når der ikke er noget at rette. */
internal class Check(
    val name: String,
    val sub: String,
    val ok: Boolean,
    val fixLabel: String?,
    val fix: (() -> Unit)?
)

/** Rækken for ét tjek: grønt eller gult mærke, tekst og en knap, når noget mangler. */
internal fun MainActivity.checkRow(c: Check): View {
    val st = FrameLayout(this).apply {
        background = Ui.rounded(context, Ui.withAlpha(if (c.ok) Ui.GREEN else Ui.AMBER,
                CHECK_STATUS_ALPHA), CHECK_CARD_RADIUS)
        addView(Ui.icon(
            context,
            if (c.ok) R.drawable.ic_check else R.drawable.ic_warn,
            if (c.ok) Ui.GREEN else Ui.AMBER,
            CHECK_ICON_SIZE
        ),
            FrameLayout.LayoutParams(dp(CHECK_ICON_TILE_DP), dp(CHECK_ICON_TILE_DP), Gravity.CENTER))
    }
    val row = Ui.horizontal(this).apply { minimumHeight = dp(CHECK_ROW_MIN_HEIGHT_DP); setPadding(0,
            dp(CHECK_ROW_PAD_V_DP), 0, dp(CHECK_ROW_PAD_V_DP)) }
    row.addView(st, LinearLayout.LayoutParams(dp(CHECK_STATUS_SIZE_DP), dp(CHECK_STATUS_SIZE_DP)))
    val col = Ui.vertical(this)
    col.addView(Ui.text(this, c.name, BODY_TEXT_SIZE))
    col.addView(Ui.text(this, c.sub, CAPTION_TEXT_SIZE, Ui.MUTED).apply { setPadding(0, dp(SMALL_TOP_PAD_DP),
            0, 0) })
    row.addView(col, Ui.lp(0, WRAP_CONTENT, 1f).apply { marginStart = dp(CHECK_TEXT_MARGIN_START_DP);
            marginEnd = dp(CHECK_TEXT_MARGIN_END_DP) })
    if (!c.ok && c.fix != null) row.addView(Ui.button(this, c.fixLabel ?: "Fix", "sec", small = true) {
        c.fix.invoke()
    })
    return row
}
