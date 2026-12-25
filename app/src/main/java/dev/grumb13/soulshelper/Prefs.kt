package dev.grumb13.soulshelper

import android.content.Context
import android.content.SharedPreferences

/** Indstillinger delt mellem appen og boble-tjenesten (samme proces, samme fil). */
class Prefs(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var bubbleOn by flag("bubble_on", true)
    var onlySouls by flag("only_souls", true)
    var luckyFull by flag("lucky_full", false)          // false = mål 80 %, true = hele brættet
    var hintBottom by flag("hint_bottom", false)
    var bubbleSize by int("bubble_size", 1)              // 0 = S, 1 = M, 2 = L
    var idleAlpha by int("idle_alpha", 90)               // procent
    var bubbleX by int("bubble_x", -1)                   // -1 = venstre kant
    var bubbleY by int("bubble_y", -1)
    var lastWheelEvent: String?
        get() = sp.getString("last_wheel_event", null)
        set(v) = sp.edit().putString("last_wheel_event", v).apply()

    fun inBubble(eventId: String) = sp.getBoolean("in_bubble_$eventId", true)
    fun setInBubble(eventId: String, on: Boolean) = sp.edit().putBoolean("in_bubble_$eventId", on).apply()

    /** Er værktøjets indstillinger foldet ud (appen og boblen deler tilstanden). */
    fun toolOpen(id: String) = sp.getBoolean("tool_open_$id", false)
    fun setToolOpen(id: String, open: Boolean) = sp.edit().putBoolean("tool_open_$id", open).apply()

    val luckyTarget get() = if (luckyFull) 25 else 20
    val bubbleDp get() = intArrayOf(44, 52, 60)[bubbleSize.coerceIn(0, 2)]

    private fun flag(key: String, def: Boolean) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = sp.getBoolean(key, def)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) = sp.edit().putBoolean(key, value).apply()
    }

    private fun int(key: String, def: Int) = object : kotlin.properties.ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = sp.getInt(key, def)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Int) = sp.edit().putInt(key, value).apply()
    }

    companion object {
        const val SOULS_PACKAGE = "com.habby.souls"
    }
}
