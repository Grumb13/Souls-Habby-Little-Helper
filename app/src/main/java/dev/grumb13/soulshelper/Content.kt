package dev.grumb13.soulshelper

/** Hvor en oplysning kommer fra. Vises som mærke på hvert guide-afsnit. */
enum class Source(val label: String, val color: Int) {
    GAME("GAME", 0xFF33D3EE.toInt()),        // fra spillets egne Tips
    OURS("OURS", 0xFFC4B5FF.toInt()),        // vores råd
    UNVERIFIED("UNVERIFIED", 0xFFFFC857.toInt()), // ikke bekræftet i spillet endnu
}

class Section(val title: String, val body: String, vararg val sources: Source)

/** En fane i et events guide (fx Guide, Shapes, Tips). */
class GuideTab(val name: String, val sections: List<Section>, val showShapes: Boolean = false)

/** Værktøjer, der kan køre i boblen. Et event uden værktøj har kun en guide. */
enum class ToolId { LUCKY }

class Event(
    val id: String,
    val name: String,
    val subtitle: String,
    val color: Int,
    val icon: Int,
    val tool: ToolId?,
    val tabs: List<GuideTab>,
    val template: Boolean = false,
    val banner: Int? = null,
)

object Content {
    val luckyPuzzle = Event(
        id = "lucky", name = "Lucky Puzzle", subtitle = "5×5 board · flip tiles with blocks", color = 0xFF3FE0C5.toInt(),
        icon = R.drawable.ic_lucky, tool = ToolId.LUCKY,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Place blocks on the 5×5 board to flip tiles and reveal hidden rewards. Every placement costs the same number of tickets, whatever the shape.", Source.GAME),
                Section("Placing a block", "Tap a tile to see a see-through preview. No tickets are spent yet, and you can tap another tile to move it. Choose places the block and spends the tickets.", Source.GAME),
                Section("Off the board", "Parts of a block outside the board flip nothing. A block can't be placed where only flipped tiles remain.", Source.GAME),
                Section("Lines", "Completing a row or column flips the whole line and gives a Line Reward.", Source.GAME),
                Section("Hold", "Hold stores the current block. If Hold was empty, a new block appears. Tap Hold again to swap.", Source.GAME),
                Section("Round chest and Next", "Flip enough tiles to earn the Round Reward, then Next Round starts a new one. Unopened tile rewards and the held block are lost, and you can't go back. No Next Round in the final round.", Source.GAME),
                Section("Flip All", "Flips every remaining tile at once for 160 tickets per unflipped tile, 2400 at most. Board and line rewards count, the Round Reward doesn't.", Source.GAME),
            )),
            GuideTab("Shapes", emptyList(), showShapes = true),
            GuideTab("Tips", listOf(
                Section("Stop at the chest", "The chest seems to open at 80 % (20 of 25). Reach it with as few placements as possible, then tap Next Round.", Source.OURS, Source.UNVERIFIED),
                Section("Think ahead", "Every shape costs the same. The most new tiles now is not always best: the helper picks the placement that leaves the fewest placements to the goal.", Source.OURS),
                Section("Keep Hold filled", "An empty Hold gives you a free extra block to choose from. Park a block there and swap when the other one fits badly.", Source.OURS),
                Section("Use the edges", "A block hanging off the edge wastes cells. The 2×2 fits every corner without loss, the L only the top-left one.", Source.OURS),
                Section("Flip All only for the last tiles", "It gives no Round Reward, so claim the chest first. After that it beats placing blocks when only one or a few awkward tiles are left. With the full-board goal the helper tells you when.", Source.OURS),
            )),
        ),
    )

    /** Skabelon for et event uden værktøj: viser, hvordan en ren guide ser ud i app og boble. */
    val guideTemplate = Event(
        id = "template", name = "Guide-only Event", subtitle = "Template · no tool, guide only", color = 0xFFFF6FB1.toInt(),
        icon = R.drawable.ic_guide, tool = null, template = true,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("This is a template", "Events without a tool look like this. In the bubble they open a small guide card over the game instead of starting a tool."),
                Section("What goes here", "The event's rules and rewards, written short enough to read in a few seconds while playing."),
                Section("Tips", "Two or three concrete tips. Mark what comes from the game and what is our own advice."),
            )),
        ),
    )

    val events = listOf(luckyPuzzle, guideTemplate)

    fun event(id: String?) = events.firstOrNull { it.id == id }
}
