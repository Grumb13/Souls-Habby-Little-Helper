package dev.grumb13.soulshelper.collage

/** En plads i collagen. [page]: 0 = hold, 1 = gear. */
data class Slot(val team: Int, val page: Int)

/**
 * Fælles lager og de handlinger, der ikke selv ændrer holdopsætningen.
 * Ren Kotlin: billederne er kun numre (se [CollageStore]).
 */
open class CollageStateCore(teams: Int, gear: Boolean, shots: Map<Slot, Long>) {
    protected class Keep(val label: String, val teams: Int, val shots: Map<Slot, Long>)

    var teams = teams; protected set
    var gear = gear; protected set
    internal var shots = shots
    protected var aimed: Slot? = null                 // en tom plads, spilleren selv har valgt
    protected var queue = emptyList<Slot>()           // det, der tages om lige nu
    protected var back = false                        // omtagningen kom fra billedsiden
    protected var before: Keep? = null                // som det var før omtagningen
    protected var kept: Keep? = null
    protected var lastTaken: Slot? = null

    val pages get() = if (gear) listOf(0, 1) else listOf(0)
    val slots get() = (0 until teams).flatMap { team(it) }
    val taken get() = slots.count { it in shots }
    /** Alle billeder på disken, også dem færre hold eller slået gear skjuler. */
    val stored get() = shots.size
    val hidden get() = stored - taken
    /** Hold med mindst ét billede; de andre er ikke med i collagen. */
    val filled get() = (0 until teams).filter { t -> team(t).any { it in shots } }
    val retaking get() = queue.isNotEmpty()
    /** Pladsen, det næste billede kommer på; null når alle er taget. */
    val current get() = queue.firstOrNull() ?: aimed ?: slots.firstOrNull { it !in shots }
    val last get() = lastTaken?.takeIf { it in shots && it in slots }
    val undoLabel get() = kept?.label

    fun team(t: Int) = pages.map { Slot(t, it) }
    fun shot(s: Slot) = shots[s]

    /** Nyt billede til [current]. Svarer ja, når en omtagning fra billedsiden er færdig. */
    fun take(id: Long): Boolean {
        val s = current ?: return false
        val fromPictures = retaking
        if (fromPictures) {
            shots = shots + (s to id); lastTaken = s
            kept = before
            queue = queue.drop(1)
        } else {
            aimed = null; kept = null; shots = shots + (s to id); lastTaken = s
        }
        return fromPictures && queue.isEmpty() && settle()
    }

    /** Det gamle billede bliver, til det nye er taget. */
    fun retake(list: List<Slot>, back: Boolean) {
        settle()
        kept = null
        before = keep("New picture saved")
        queue = list
        this.back = back
    }

    /** Svarer ja, når omtagningen kom fra billedsiden. */
    fun cancelRetake() = settle()

    fun undo() { val k = kept ?: return; settle(); kept = null; lastTaken = null; shots = k.shots; teams = k.teams }

    protected fun order(old: List<Int>) {
        shots = old.flatMapIndexed { now, was ->
            (0..1).mapNotNull { p -> shots[Slot(was, p)]?.let { Slot(now, p) to it } }
        }.toMap()
    }

    protected fun keep(label: String) = Keep(label, teams, shots)
    protected fun change(label: String, job: () -> Unit) { settle(); lastTaken = null; kept = keep(label); job() }
    protected fun settle(): Boolean {
        val b = back
        back = false
        queue = emptyList()
        before = null
        aimed = null
        return b
    }
}

/**
 * Hvilke billeder der er taget, og hvor de ligger. Skrues der ned for antal hold eller gear, skjules billederne bare,
 * så et fejltryk ikke koster noget.
 */
class CollageState(teams: Int = MAX_TEAMS, gear: Boolean = true, shots: Map<Slot, Long> = emptyMap()) :
    CollageStateCore(teams, gear, shots) {
    fun name(s: Slot) = "Team ${s.team + 1}" + if (gear) " · ${PAGES[s.page]}" else ""

    /** Billeder, der stadig skal ligge på disken, også dem Undo kan hente tilbage. */
    fun refs(): Set<Long> = shots.values.toSet() + kept?.shots?.values.orEmpty() + before?.shots?.values.orEmpty()

    fun setup(teams: Int, gear: Boolean) {
        settle()
        kept = null
        this.teams = teams.coerceIn(1, MAX_TEAMS)
        this.gear = gear
    }
    fun addTeam() = setup(teams + 1, gear)
    fun clear() { settle(); kept = null; lastTaken = null; shots = emptyMap() }

    fun aim(s: Slot) { settle(); kept = null; if (s in slots && s !in shots) aimed = s }

    fun swap(a: Slot, b: Slot) {
        if (a == b) return
        change("Pictures swapped") {
            val x = shots[a]; val y = shots[b]
            shots = shots - a - b + listOfNotNull(y?.let { a to it }, x?.let { b to it })
        }
    }

    fun delete(s: Slot) = change("${name(s)} deleted") { shots = shots - s }

    fun moveTeam(from: Int, to: Int) {
        if (from == to || to !in 0 until teams) return
        change("Team moved") { order((0 until MAX_TEAMS).toMutableList().apply { add(to, removeAt(from)) }) }
    }

    fun deleteTeam(t: Int) {
        if (teams < 2) return
        change("Team ${t + 1} deleted") { order((0 until MAX_TEAMS) - t); teams-- }
    }

    companion object {
        const val MAX_TEAMS = 5
        val PAGES = listOf("Team", "Gear")
        private val SHOT = Regex("([0-4])-([01]):(\\d{1,18})")

        /** [exists]: findes billedet stadig? Gør det ikke det, bliver pladsen tom. */
        fun decode(text: String?, exists: (Long) -> Boolean): CollageState {
            val part = text.orEmpty().split(';')
            val shots = part.getOrElse(2) { "" }.split(' ').mapNotNull { SHOT.matchEntire(it)?.destructured }
                .map { (t, p, id) -> Slot(t.toInt(), p.toInt()) to id.toLong() }.filter { exists(it.second) }.toMap()
            return CollageState(part[0].toIntOrNull()?.takeIf {
                it in 1..MAX_TEAMS
            } ?: MAX_TEAMS, part.getOrNull(1) != "0", shots)
        }
    }
}

/** Fast tekstformat til [Prefs]: hold, gear og hver optagelse. */
fun CollageState.encode() = "$teams;${if (gear) 1 else 0};" + shots.entries.joinToString(" ") {
    "${it.key.team}-${it.key.page}:${it.value}"
}
