package dev.grumb13.soulshelper

import android.content.Context
import android.content.SharedPreferences
import dev.grumb13.soulshelper.collage.CollageStyle
import dev.grumb13.soulshelper.collage.Crop
import dev.grumb13.soulshelper.game.SavedGrid

/** Indstillinger delt mellem appen og boble-tjenesten (samme proces, samme fil). */
class Prefs(ctx: Context, practice: Boolean = false) {
    val sp: SharedPreferences = ctx.getSharedPreferences(if (practice) "practice" else "settings", Context.MODE_PRIVATE)

    var bubbleOn by flag(sp, "bubble_on", true)
    var onlySouls by flag(sp, "only_souls", true)
    var luckyFull by flag(sp, "lucky_full", false)          // false = mål 80 %, true = hele brættet
    // Sweet Gift: false = Golden Gate først, true = guldfelterne
    var sweetGold by flag(sp, "sweet_gold", false)
    // Magic Bingo: false = flest bingoer, true = størst chance for fire
    var bingoFour by flag(sp, "bingo_four", false)
    var hintBottom by flag(sp, "hint_bottom", false)
    var bubbleSize by int(sp, "bubble_size", 1)              // 0 = S, 1 = M, 2 = L
    var idleAlpha by int(sp, "idle_alpha", IDLE_ALPHA_DEFAULT)               // procent
    val bubbleX by int(sp, "bubble_x", -1)                   // kun fra udgaver før bubble_right
    /** Boblens kant. Null: aldrig gemt. */
    var bubbleRight: Boolean?
        get() = if (sp.contains("bubble_right")) sp.getBoolean("bubble_right", false) else null
        set(v) = sp.edit().apply { if (v == null) remove("bubble_right") else putBoolean("bubble_right", v) }.apply()
    var bubbleY by int(sp, "bubble_y", -1)
    var lastWheelEvent: String?
        get() = sp.getString("last_wheel_event", null)
        set(v) = sp.edit().putString("last_wheel_event", v).apply()

    fun inBubble(eventId: String) = sp.getBoolean("in_bubble_$eventId", true)
    fun setInBubble(eventId: String, on: Boolean) = sp.edit().putBoolean("in_bubble_$eventId", on).apply()

    /** Er værktøjets indstillinger foldet ud (appen og boblen deler tilstanden). */
    fun toolOpen(id: String) = sp.getBoolean("tool_open_$id", false)
    fun setToolOpen(id: String, open: Boolean) = sp.edit().putBoolean("tool_open_$id", open).apply()

    /** Værktøjets gemte kalibrering. Null: der kalibreres ved næste start. */
    fun savedGrid(t: ToolId): SavedGrid? = SavedGrid.parse(sp.getString("calib_${t.name}", null))
    fun setSavedGrid(t: ToolId, g: SavedGrid?) {
        if (g == null) sp.edit().remove("calib_${t.name}").apply()
        else if (g != savedGrid(t)) sp.edit().putString("calib_${t.name}", g.encode()).apply()
    }

    // Screenshot, holdcollagen: valgene huskes til næste gang. Tilstanden er billedernes numre og pladser
    // (CollageState).
    var collageNames by flag(sp, "collage_names", true)
    var collageCrop by flag(sp, "collage_crop", false)
    var collageBarBottom by flag(sp, "collage_bar_bottom", false)
    /** Del som ét billede pr. hold. Null: ikke valgt endnu, så antallet af hold afgør det. */
    var collageSplit: Boolean?
        get() = if (sp.contains("collage_split")) sp.getBoolean("collage_split", false) else null
        set(v) = sp.edit().apply { if (v == null) remove("collage_split") else putBoolean("collage_split", v) }.apply()
    var collageState: String?
        get() = sp.getString("collage_state", null)
        set(v) = sp.edit().putString("collage_state", v).apply()
    /** 0-3: hold top, hold bund, gear top, gear bund (procent). */
    fun collageCut(i: Int) = sp.getInt("collage_cut_$i", 0)
    fun setCollageCut(i: Int, v: Int) = sp.edit().putInt("collage_cut_$i", v).apply()
    fun collageStyle() = CollageStyle(collageNames, Crop(collageCrop, IntArray(CUT_COUNT) { collageCut(it) }))

    val luckyTarget get() = if (luckyFull) FULL_TARGET_TILES else CHEST_TARGET_TILES
    val bubbleDp get() = intArrayOf(BUBBLE_SMALL_DP, BUBBLE_MEDIUM_DP, BUBBLE_LARGE_DP)[bubbleSize.coerceIn(0, 2)]

    companion object {
        const val SOULS_PACKAGE = "com.habby.souls"
        private const val IDLE_ALPHA_DEFAULT = 90
        private const val CUT_COUNT = 4
        private const val CHEST_TARGET_TILES = 20
        private const val FULL_TARGET_TILES = 25
        private const val BUBBLE_SMALL_DP = 44
        private const val BUBBLE_MEDIUM_DP = 52
        private const val BUBBLE_LARGE_DP = 60
    }
}

private fun flag(
    sp: SharedPreferences,
    key: String,
    def: Boolean
) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
    override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = sp.getBoolean(key, def)
    override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) =
        sp.edit().putBoolean(key, value).apply()
}

private fun int(
    sp: SharedPreferences,
    key: String,
    def: Int
) = object : kotlin.properties.ReadWriteProperty<Any?, Int> {
    override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = sp.getInt(key, def)
    override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Int) =
        sp.edit().putInt(key, value).apply()
}
