package dev.grumb13.soulshelper.collage

/**
 * Skelner forløb, så et sent svar (et billede, en eksport eller en miniature) fra et gammelt forløb
 * ikke kan røre det nye. Ren Kotlin, så vagten kan prøves uden Android.
 */
class SessionGuard {
    private var value = 0

    val current: Int get() = value
    fun next(): Int = ++value
    fun isCurrent(token: Int) = token == value
}
