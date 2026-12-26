package dev.grumb13.soulshelper

class Section(val title: String, val body: String)

/** En fane i et events guide (fx Guide, Shapes, Tips). */
class GuideTab(val name: String, val sections: List<Section>, val showShapes: Boolean = false)

/** Værktøjer, der kan køre i boblen. Et event uden værktøj har kun en guide. */
enum class ToolId { LUCKY, PETS, BINGO }

class Event(
    val id: String,
    val name: String,
    val subtitle: String,
    val color: Int,
    val icon: Int,
    val tool: ToolId?,
    val tabs: List<GuideTab>,
    val banner: Int? = null,
)

object Content {
    val luckyPuzzle = Event(
        id = "lucky", name = "Lucky Puzzle", subtitle = "5×5 board · flip tiles with blocks", color = 0xFF3FE0C5.toInt(),
        icon = R.drawable.ic_lucky, tool = ToolId.LUCKY,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Place blocks on the 5×5 board to flip tiles and reveal hidden rewards. Every placement costs the same number of tickets, whatever the shape."),
                Section("Placing a block", "Tap a tile to see a see-through preview. No tickets are spent yet, and you can tap another tile to move it. Choose places the block and spends the tickets."),
                Section("Off the board", "Parts of a block outside the board flip nothing. A block can't be placed where only flipped tiles remain."),
                Section("Lines", "Completing a row or column flips the whole line and gives a Line Reward."),
                Section("Hold", "Hold stores the current block. If Hold was empty, a new block appears. Tap Hold again to swap."),
                Section("Round chest and Next", "Flip enough tiles to earn the Round Reward, then Next Round starts a new one. Unopened tile rewards and the held block are lost, and you can't go back. No Next Round in the final round."),
                Section("Flip All", "Flips every remaining tile at once for 160 tickets per unflipped tile, 2400 at most. Board and line rewards count, the Round Reward doesn't."),
            )),
            GuideTab("Shapes", emptyList(), showShapes = true),
            GuideTab("Tips", listOf(
                Section("Stop at the chest", "When the round chest lights up, the round is cleared. Tap Next Round and save your tickets for the next board."),
                Section("Think ahead", "The most new tiles right now is not always the best move. Pick the spot that leaves a board the next blocks can finish. The helper works this out for you."),
                Section("Keep Hold filled", "Fill an empty Hold right away, so you always have two blocks to choose from. Swap when the held block fits better."),
                Section("Mind the corners", "Parts hanging off the board are wasted. The 2×2 and the 3-line reach every corner without waste, the L all but the bottom-right, the T only the top two. Keep the Cross for the middle."),
                Section("Save Flip All for the last tiles", "It gives no Round Reward, so earn the chest with blocks first. With one tile left, Flip All is cheaper than a block. With two left, it pays off if each would need its own block."),
            )),
        ),
    )

    // Teksterne bygger på database/events/<navn>.json.
    val petMemory = Event(
        id = "pet-memory", name = "Pet Memory", subtitle = "Find the matching pet cards", color = 0xFFFFB45C.toInt(),
        icon = R.drawable.ic_pet, tool = ToolId.PETS,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "The board has 12 cards, two of each pet. Remember where they are and match the identical ones."),
                Section("Look first", "The cards are shown face up during a 3-second countdown. Then they are turned over."),
                Section("Memory Coins", "Matching pairs earn Memory Coins. Spend them in the Exchange tab, which stays open for 3 days after the event."),
            )),
            GuideTab("Tips", listOf(
                Section("Start the helper first", "Start it in the bubble before the round begins. It reads the cards during the countdown and marks each pair with a number."),
                Section("Remember colours, not pets", "Each pet has its own background colour. Six colours are quicker to remember than six pets."),
                Section("Go row by row", "Read the board from the top left, one row at a time, and say the colours to yourself."),
                Section("Start with the pairs you know", "Match the ones you are sure of first. Every pair removed leaves fewer cards to guess between."),
            )),
        ),
    )

    val magicBingo = Event(
        id = "magic-bingo", name = "Magic Bingo", subtitle = "Get five in a row", color = 0xFFB79BFF.toInt(),
        icon = R.drawable.ic_bingo, tool = ToolId.BINGO,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Open slots on the 5×5 board and get five in a row: across, down or diagonally."),
                Section("Eight turns", "You choose a slot, and the game opens a random one as well. After eight turns, 16 of the 25 slots are open."),
                Section("Lucky Gems", "Lucky Gems open the slots."),
                Section("Bingo Rewards", "There is a reward for each of the first four bingos on a board."),
            )),
            GuideTab("Tips", listOf(
                Section("Let the helper choose", "Start it on the open board. It works through every way the rest can go and marks the slot that gives the most bingos on average."),
                Section("Start in the middle", "Four lines cross in the middle slot, more than anywhere else."),
                Section("Use slots that count twice", "When you can choose, pick a slot where two lines you have started cross each other."),
                Section("What to expect", "With the best choices, about 7 of 10 boards end with three bingos and 1 of 4 with four."),
            )),
        ),
    )

    val mimicCapture = Event(
        id = "mimic-capture", name = "Mimic Capture", subtitle = "Block the way out, then blow it up", color = 0xFFFF7A6B.toInt(),
        icon = R.drawable.ic_bomb, tool = null,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Block the Mimic's escape route and blow up the board to capture it."),
                Section("Bombs", "The number of bombs is limited. If you run out before the Mimic is captured, it gets away."),
                Section("Capture Coins", "A captured Mimic gives Capture Coins. The amount depends on how many boards you used."),
            )),
            GuideTab("Tips", listOf(
                Section("Block before you bomb", "Close the escape route first. A bomb is only well spent when the Mimic has nowhere to go."),
                Section("Count your bombs", "Check how many are left before each one, and keep one for the capture itself."),
            )),
        ),
    )

    val findAHero = Event(
        id = "find-a-hero", name = "Find a Hero", subtitle = "Follow the hero card", color = 0xFF6FB4FF.toInt(),
        icon = R.drawable.ic_hero, tool = null,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "The cards are shuffled. Follow the hero card and pick it out again."),
                Section("Three rounds", "Find the hero card in all three rounds to collect Finder's Coins, which you exchange for rewards."),
                Section("If you miss", "You also get rewards when you fail."),
            )),
            GuideTab("Tips", listOf(
                Section("Watch one card only", "Keep your eyes on the hero card and ignore the others."),
                Section("Slow it down", "The event has a speed control. Use the slowest speed."),
                Section("Save up before it starts", "Pet summons and Torches are used for the event missions, so keep them until it begins."),
            )),
        ),
    )

    val treasureExcavation = Event(
        id = "treasure-excavation", name = "Treasure Excavation", subtitle = "Upgrade the vault with keys", color = 0xFFFFD65C.toInt(),
        icon = R.drawable.ic_key, tool = null,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Collect keys, upgrade the vault and unlock its rewards."),
            )),
            GuideTab("Tips", listOf(
                Section("Nothing to save up", "You don't need to save resources before this event."),
            )),
        ),
    )

    val events = listOf(luckyPuzzle, petMemory, magicBingo, mimicCapture, findAHero, treasureExcavation)

    fun event(id: String?) = events.firstOrNull { it.id == id }
}
