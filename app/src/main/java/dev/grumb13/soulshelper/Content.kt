package dev.grumb13.soulshelper

class Section(val title: String, val body: String)

/** En fane i et events guide (fx Guide, Shapes, Tips). */
class GuideTab(val name: String, val sections: List<Section>, val showShapes: Boolean = false)

/** Værktøjer, der kan køre i boblen. Et event uden værktøj har kun en guide. */
enum class ToolId { LUCKY, PETS, BINGO, MIMIC, SWEET, HERO }

class Event(
    val id: String,
    val name: String,
    val subtitle: String,
    val color: Int,
    val icon: Int,
    val tool: ToolId?,
    val tabs: List<GuideTab>,
) {
    /** Banneret (drawable banner_<id>), eller null når appen er bygget uden bannere. */
    val banner: Int? = runCatching { R.drawable::class.java.getField("banner_" + id.replace('-', '_')).getInt(null) }.getOrNull()
}

object Content {
    val luckyPuzzle = Event(
        id = "lucky", name = "Lucky Puzzle", subtitle = "5×5 board · flip tiles with blocks", color = 0xFF3FE0C5.toInt(),
        icon = R.drawable.ic_lucky, tool = ToolId.LUCKY,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Place blocks on the 5×5 board to flip tiles and reveal hidden rewards. Every placement costs the same, whatever the shape: 200 tickets where we have checked."),
                Section("Placing a block", "Tap a tile to see a see-through preview. No tickets are spent yet, and you can tap another tile to move it. Choose places the block and spends the tickets."),
                Section("Off the board", "Parts of a block outside the board flip nothing. A block can't be placed where only flipped tiles remain."),
                Section("Lines", "When every tile in a row or column is flipped, you get the Line Reward for it."),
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
        id = "mimic-capture", name = "Mimic Capture", subtitle = "Fence it in with ten bombs", color = 0xFFFF7A6B.toInt(),
        icon = R.drawable.ic_cage, tool = ToolId.MIMIC,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Each bomb removes one tile, and the Mimic can't stand on a gap. Cut off every way to the edge and it is captured."),
                Section("The Mimic jumps", "After each bomb it jumps one tile along a shortest way to the edge."),
                Section("Ten bombs", "You have ten for each board. If the Mimic gets out first, it is gone."),
                Section("Items on the way", "The Mimic can drop items on the tiles. You get them when you win, but not from tiles you have bombed."),
                Section("Let the helper choose", "Press Capture Start, then start Mimic Capture from the bubble. Bomb the marked tile and wait for the next mark. You always place the bombs yourself."),
            )),
            GuideTab("Tips", listOf(
                Section("Fence wide", "Tiles inside the fence light up when you win. Players report more coins for more tiles, so the helper looks for the largest fence it can close."),
                Section("Start far away", "Close the far gaps first. If you bomb right next to the Mimic, the fence gets small."),
                Section("Safe plan", "When the helper says safe plan, the fence holds whichever shortest way the Mimic picks. Otherwise it shows the chance."),
            )),
        ),
    )

    val sweetGift = Event(
        id = "sweet-gift", name = "Sweet Gift", subtitle = "Swap rewards before you draw", color = 0xFFFF8FB8.toInt(),
        icon = R.drawable.ic_sweet, tool = ToolId.SWEET,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "One Heart Coin gives two draws: a candy from the top and a cookie from the left. You get the reward where they cross."),
                Section("More of a kind", "When the same candy or cookie is there several times, all its columns or rows count, so you can win several rewards at once."),
                Section("Move rewards", "Before the first draw you can swap two rewards, twice per round. Tap the change limit bar, pick two tiles and tap Complete."),
                Section("Golden Gate", "Win a Golden Gate and the next board is a Golden Board with better rewards. After that board you are back on a normal one."),
                Section("Let the helper choose", "Start it on the open board before you draw. It marks the two tiles to swap. You always make the swap yourself."),
            )),
            GuideTab("Tips", listOf(
                Section("Look for the most common", "Three of the same candy and three of the same cookie cross in nine tiles. That is where the best rewards belong."),
                Section("Spread the two gates", "One gate is enough to open the Golden Board. Put them on different candies or cookies, so more draws hit one of them."),
                Section("Use both swaps", "They are there on every round, on the Golden Board too, and cost nothing."),
                Section("Golden Board", "Here the helper goes for the four gold tiles instead, because there are no gates."),
            )),
        ),
    )

    val findAHero = Event(
        id = "find-a-hero", name = "Find a Hero", subtitle = "Follow the hero card", color = 0xFF6FB4FF.toInt(),
        icon = R.drawable.ic_hero, tool = ToolId.HERO,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "The cards are shuffled. Follow the hero card and pick it out again."),
                Section("Three rounds", "Find the hero card in all three rounds to collect Finder's Coins, which you exchange for rewards."),
                Section("If you miss", "You also get rewards when you fail."),
            )),
            GuideTab("Tips", listOf(
                Section("Let the helper follow it", "Start it in the bubble before the round and allow screen recording for the entire screen. The pictures stay on your phone and are never saved. Recording stops with the helper."),
                Section("Watch one card only", "Keep your eyes on the hero card and ignore the others."),
                Section("Slow it down", "The event has a speed control. Keep it at the slowest speed, also for the helper: faster swaps can be too quick for it to see."),
                Section("Save up before it starts", "Pet summons and Torches are used for the event missions, so keep them until it begins."),
            )),
        ),
    )

    val treasureExcavation = Event(
        id = "treasure-excavation", name = "Treasure Excavation", subtitle = "Upgrade the vault with keys", color = 0xFFFFD65C.toInt(),
        icon = R.drawable.ic_key, tool = null,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section("How it works", "Tap a slot to reveal a key, a Vault Upgrade or a Double Reward. Two of a kind take effect."),
                Section("Two keys", "The vault opens right away at its current grade."),
                Section("Two Vault Upgrades", "The vault goes up one grade. This can happen twice at most."),
                Section("Two Double Rewards", "The vault gives double rewards."),
            )),
            GuideTab("Tips", listOf(
                Section("Nothing to save up", "You don't need to save resources before this event."),
            )),
        ),
    )

    val events = listOf(luckyPuzzle, petMemory, magicBingo, mimicCapture, sweetGift, findAHero, treasureExcavation)

    fun event(id: String?) = events.firstOrNull { it.id == id }
}
