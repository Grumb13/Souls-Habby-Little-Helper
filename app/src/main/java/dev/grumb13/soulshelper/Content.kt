package dev.grumb13.soulshelper

class Section(val title: String, val body: String)

/** En fane i et events guide (fx Helper, Guide, Tips). [preview]: vis et eksempel på værktøjets mærker øverst. */
class GuideTab(
    val name: String,
    val sections: List<Section>,
    val showShapes: Boolean = false,
    val preview: ToolId? = null
)

/** Værktøjer, der kan køre i boblen. Et event uden værktøj har kun en guide. */
/** [whenToStart] står under navnet i hjulet: hvornår værktøjet skal startes. Højst ca. 26 tegn. */
enum class ToolId(val whenToStart: String) {
    LUCKY("Start any time"), PETS("Start before the countdown"), BINGO("Open the board first"),
    MIMIC(
        "Press Capture Start first"
    ), SWEET("Start before you draw"), HERO("Start before the round"), COLLAGE("Tap to start")
}

/** Ét event med dets faste egenskaber, som [Content] udfylder. */
@Suppress("LongParameterList")   // en række i en datatabel: hvert felt er en egenskab ved eventet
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
    val banner: Int? = runCatching {
        R.drawable::class.java.getField("banner_" + id.replace('-', '_')).getInt(null)
    }.getOrNull()
}

object Content {
    /** Gælder alle værktøjer. Skal stå før eventene, som bruger den. */
    private val helperCommon = listOf(
        Section("You always play yourself", "The helper only shows suggestions. It never taps for you."),
        Section(
            "When the marks disappear",
            "While the game moves or something covers the board, the marks are hidden until the helper can read it " +
                "again. The first time, the outline of the tiles flashes, so you can see that it fits."
        ),
    )

    val luckyPuzzle = Event(
        id = "lucky", name = "Lucky Puzzle", subtitle = "5×5 board · flip tiles with " +
            "blocks", color = 0xFF3FE0C5.toInt(),
        icon = R.drawable.ic_lucky, tool = ToolId.LUCKY,
        tabs = listOf(
            GuideTab("Helper", listOf(
                Section(
                    "Goal",
                    "Reach the round chest (20 of 25 tiles) with as few blocks as possible. With the best play it " +
                        "takes about 5.5 blocks on average: some rounds take 5, others 6 or more, because the " +
                            "blocks are random."
                ),
                Section("What it reads", "The board, your current block and the block in Hold."),
                Section(
                    "How it chooses",
                    "It tries every place for both blocks. A finished table tells how many blocks are still needed " +
                        "on average afterwards, whatever comes next. It picks the place with the lowest number."
                ),
                Section(
                    "On the screen",
                    "The tiles your block will flip turn blue-violet, and the white dot is the tile to tap. If you " +
                        "should swap with Hold first, only the ⇌ button is marked. The tiles are shown after the swap."
                ),
                Section(
                    "When it updates",
                    "After every block. If you tap somewhere else, it continues from the board you have."
                ),
                Section(
                    "Full board",
                    "In Tools you can change the goal to all 25 tiles. Then it also suggests Flip All when that is " +
                        "cheapest."
                ),
            ) + helperCommon, preview = ToolId.LUCKY),
            GuideTab("Guide", listOf(
                Section(
                    "How it works",
                    "Place blocks on the 5×5 board to flip tiles and reveal hidden rewards. Every placement costs " +
                        "the same, whatever the shape: 200 tickets where we have checked."
                ),
                Section(
                    "Placing a block",
                    "Tap a tile to see a see-through preview. No tickets are spent yet, and you can tap another " +
                        "tile to move it. Choose places the block and spends the tickets."
                ),
                Section(
                    "Off the board",
                    "Parts of a block outside the board flip nothing. A block can't be placed where only flipped " +
                        "tiles remain."
                ),
                Section("Lines", "When every tile in a row or column is flipped, you get the Line Reward for it."),
                Section(
                    "Hold",
                    "Hold stores the current block. If Hold was empty, a new block appears. Tap Hold again to swap."
                ),
                Section(
                    "Round chest and Next",
                    "Flip enough tiles to earn the Round Reward, then Next Round starts a new one. Unopened tile " +
                        "rewards and the held block are lost, and you can't go back. No Next Round in the final round."
                ),
                Section(
                    "Flip All",
                    "Flips every remaining tile at once for 160 tickets per unflipped tile, 2400 at most. Board and " +
                        "line rewards count, the Round Reward doesn't."
                ),
            )),
            GuideTab("Shapes", emptyList(), showShapes = true),
            GuideTab("Tips", listOf(
                Section(
                    "Stop at the chest",
                    "When the round chest lights up, the round is cleared. Next Round saves your tickets for the " +
                        "next board. Stay only if one more line is worth the tickets."
                ),
                Section(
                    "Think ahead",
                    "The most new tiles right now is not always the best move. Pick the spot that leaves a board " +
                        "the next blocks can finish."
                ),
                Section(
                    "Keep Hold filled",
                    "Fill an empty Hold right away, so you always have two blocks to choose from. Swap when the " +
                        "held block fits better."
                ),
                Section(
                    "Mind the corners",
                    "Parts hanging off the board are wasted. The 2×2 and the 3-line reach every corner without " +
                        "waste, the L all but the bottom-right, the T only the top two. Keep the Cross for the middle."
                ),
                Section(
                    "Save Flip All for the last tiles",
                    "It gives no Round Reward, so earn the chest with blocks first. With one tile left, Flip All is " +
                        "cheaper than a block. With two left, it pays off if each would need its own block."
                ),
            )),
        ),
    )

    // Teksterne bygger på database/events/<navn>.json.
    val petMemory = Event(
        id = "pet-memory", name = "Pet Memory", subtitle = "Find the matching pet cards", color = 0xFFFFB45C.toInt(),
        icon = R.drawable.ic_pet, tool = ToolId.PETS,
        tabs = listOf(
            GuideTab("Helper", listOf(
                Section("Goal", "Find all six pairs without guessing."),
                Section(
                    "When to start",
                    "Start it in the bubble before the round begins, so it can see the cards during the countdown."
                ),
                Section("What it reads", "The 12 cards while they are face up."),
                Section("How it chooses", "It compares the pictures and gives the two matching cards the same number."),
                Section(
                    "On the screen",
                    "Each pair has its own number and colour. The pair to take now has a thicker, pulsing frame. " +
                        "When you have turned one card, only its partner is highlighted."
                ),
                Section("If it missed a card", "It learns the card when you turn it."),
            ) + helperCommon, preview = ToolId.PETS),
            GuideTab("Guide", listOf(
                Section(
                    "How it works",
                    "The board has 12 cards, two of each pet. Remember where they are and match the identical ones."
                ),
                Section(
                    "Look first",
                    "The cards are shown face up during a 3-second countdown. Then they are turned over."
                ),
                Section(
                    "Memory Coins",
                    "Matching pairs earn Memory Coins. Spend them in the Exchange tab, which stays open for 3 days " +
                        "after the event."
                ),
            )),
            GuideTab("Tips", listOf(
                Section(
                    "Remember colours, not pets",
                    "Each pet has its own background colour. Six colours are quicker to remember than six pets."
                ),
                Section(
                    "Go row by row",
                    "Read the board from the top left, one row at a time, and say the colours to yourself."
                ),
                Section(
                    "Start with the pairs you know",
                    "Match the ones you are sure of first. Every pair removed leaves fewer cards to guess between."
                ),
            )),
        ),
    )

    val magicBingo = Event(
        id = "magic-bingo", name = "Magic Bingo", subtitle = "Get five in a row", color = 0xFFB79BFF.toInt(),
        icon = R.drawable.ic_bingo, tool = ToolId.BINGO,
        tabs = listOf(
            GuideTab("Helper", listOf(
                Section(
                    "Goal",
                    "Get the most bingos on average in your eight turns, or the best chance of four. You choose which."
                ),
                Section("What it reads", "Which slots are open."),
                Section(
                    "How it chooses",
                    "You open one slot and the game opens a random one. The helper works through every way the rest " +
                        "can go and picks the slot that is best for your goal."
                ),
                Section(
                    "On the screen",
                    "One marked slot with a white dot. The card shows the turn, your bingos now, and how many to " +
                        "expect at the end or your chance of four."
                ),
                Section(
                    "Goal: Most (default)",
                    "Goes for the most bingos on average.\n• 3 bingos or more: 96.7 %\n• 4 bingos: 25.9 %\n• " +
                        "Average: 3.23 bingos"
                ),
                Section(
                    "Goal: Four",
                    "Goes for the best chance of four bingos, which gives the chest.\n• 3 bingos or more: 94.7 %\n• " +
                        "4 bingos: 26.2 %\n• Average: 3.21 bingos"
                ),
                Section(
                    "Why Most is the default",
                    "The chance of four is almost the same: Four adds less than half a percentage point. But with " +
                        "Four you miss the third bingo and its 100 Gems more often, on 5.3 % of boards instead of " +
                            "3.3 %. If you only care about the chest, choose Four. You can change it at any time, " +
                                "in the app or in the bubble."
                ),
                Section(
                    "About the numbers",
                    "They are for a new board where you follow every mark, and assume that the game opens its slots " +
                        "completely at random."
                ),
            ) + helperCommon, preview = ToolId.BINGO),
            GuideTab("Guide", listOf(
                Section(
                    "How it works",
                    "Open slots on the 5×5 board and get five in a row: across, down or diagonally."
                ),
                Section(
                    "Eight turns",
                    "You choose a slot, and the game opens a random one as well. After eight turns, 16 of the 25 " +
                        "slots are open."
                ),
                Section("Lucky Gems", "Lucky Gems open the slots."),
                Section("Bingo Rewards", "There is a reward for each of the first four bingos on a board."),
            )),
            GuideTab("Tips", listOf(
                Section("Start in the middle", "Four lines cross in the middle slot, more than anywhere else."),
                Section(
                    "Use slots that count twice",
                    "When you can choose, pick a slot where two lines you have started cross each other."
                ),
            )),
        ),
    )

    val mimicCapture = Event(
        id = "mimic-capture", name = "Mimic Capture", subtitle = "Fence it in with ten " +
            "bombs", color = 0xFFFF7A6B.toInt(),
        icon = R.drawable.ic_cage, tool = ToolId.MIMIC,
        tabs = listOf(
            GuideTab("Helper", listOf(
                Section("Goal", "Trap the Mimic, with as many tiles as possible inside the fence."),
                Section("When to start", "Press Capture Start in the game, then start the helper from the bubble."),
                Section("What it reads", "The tiles, the gaps and where the Mimic is."),
                Section(
                    "How it chooses",
                    "It looks for the largest fence that holds whichever shortest way the Mimic takes. If there is " +
                        "none, it uses the plan with the best chance it can find."
                ),
                Section(
                    "On the screen",
                    "One marked tile with a white dot: bomb it. The card says Safe plan, or shows the chance. The " +
                        "fence itself is not drawn."
                ),
                Section("When it updates", "After every bomb, when the Mimic has jumped."),
            ) + helperCommon, preview = ToolId.MIMIC),
            GuideTab("Guide", listOf(
                Section(
                    "How it works",
                    "Each bomb removes one tile, and the Mimic can't stand on a gap. Cut off every way to the edge " +
                        "and it is captured."
                ),
                Section("The Mimic jumps", "After each bomb it jumps one tile along a shortest way to the edge."),
                Section("Ten bombs", "You have ten for each board. If the Mimic gets out first, it is gone."),
                Section(
                    "Items on the way",
                    "The Mimic can drop items on the tiles. You get them when you win, but not from tiles you have " +
                        "bombed."
                ),
            )),
            GuideTab("Tips", listOf(
                Section(
                    "Fence wide",
                    "Tiles inside the fence light up when you win. Players report more coins for more tiles."
                ),
                Section(
                    "Start far away",
                    "Close the far gaps first. If you bomb right next to the Mimic, the fence gets small."
                ),
            )),
        ),
    )

    val sweetGift = Event(
        id = "sweet-gift", name = "Sweet Gift", subtitle = "Swap rewards before you draw", color = 0xFFFF8FB8.toInt(),
        icon = R.drawable.ic_sweet, tool = ToolId.SWEET,
        tabs = listOf(
            GuideTab("Helper", listOf(
                Section("Goal", "Get the best chance of winning a Golden Gate."),
                Section("When to start", "On the open board, before you draw."),
                Section(
                    "What it reads",
                    "The candies at the top, the cookies on the left, the Golden Gates and the gold tiles."
                ),
                Section(
                    "How it chooses",
                    "Candies and cookies that are there several times win more often. It finds up to two swaps that " +
                        "give the best chance of at least one gate."
                ),
                Section(
                    "On the screen",
                    "Two tiles with white dots and a line between them: swap those two. The card shows the chance " +
                        "before and after."
                ),
                Section("When it updates", "After every swap, and on the next board."),
                Section(
                    "Golden Board",
                    "There are no gates here, so it goes for the gold tiles. Tap the reward you want most on the " +
                        "card, and it gets the best place first. Any treats all four the same. In Tools you can " +
                            "choose gold tiles on the normal board too."
                ),
            ) + helperCommon, preview = ToolId.SWEET),
            GuideTab("Guide", listOf(
                Section(
                    "How it works",
                    "One Heart Coin gives two draws: a candy from the top and a cookie from the left. You get the " +
                        "reward where they cross."
                ),
                Section(
                    "More of a kind",
                    "When the same candy or cookie is there several times, all its columns or rows count, so you " +
                        "can win several rewards at once."
                ),
                Section(
                    "Move rewards",
                    "Before the first draw you can swap two rewards, twice per round. Tap the change limit bar, " +
                        "pick two tiles and tap Complete."
                ),
                Section(
                    "Golden Gate",
                    "Win a Golden Gate and the next board is a Golden Board with better rewards. After that board " +
                        "you are back on a normal one."
                ),
            )),
            GuideTab("Tips", listOf(
                Section(
                    "Look for the most common",
                    "Three of the same candy and three of the same cookie cross in nine tiles. That is where the " +
                        "best rewards belong."
                ),
                Section(
                    "Spread the two gates",
                    "One gate is enough to open the Golden Board. Put them on different candies or cookies, so more " +
                        "draws hit one of them."
                ),
                Section("Use both swaps", "They are there on every round, on the Golden Board too, and cost nothing."),
            )),
        ),
    )

    val findAHero = Event(
        id = "find-a-hero", name = "Find a Hero", subtitle = "Follow the hero card", color = 0xFF6FB4FF.toInt(),
        icon = R.drawable.ic_hero, tool = ToolId.HERO,
        tabs = listOf(
            GuideTab("Helper", listOf(
                Section("Goal", "Show where the hero card ends up."),
                Section(
                    "When to start",
                    "Before the round. Allow screen recording for the entire screen. The pictures stay on your " +
                        "phone and are never saved, and recording stops with the helper."
                ),
                Section("What it reads", "A live screen recording, because a swap takes only 0.2 to 0.3 seconds."),
                Section(
                    "How can it tell identical cards apart?",
                    "It watches the places, not the backs. The gold border shows where the hero starts. When two " +
                        "cards move, the lighter table shows through at both places. Even if the cards overlap, the " +
                            "helper can see which places they left."
                ),
                Section(
                    "An example",
                    "If the hero starts at 2 and cards 2 and 6 swap, the hero is now at 6. A swap between 1 and 3 " +
                        "leaves it at 6. This assumes the two cards actually trade places."
                ),
                Section(
                    "Can it lose track?",
                    "Yes. A missed frame or a notification can hide a swap. The helper checks the timing and number " +
                        "of swaps, but even a confident answer can be wrong. Use the slowest speed."
                ),
                Section(
                    "See it in Practice Mode",
                    "Open How it works above the board. The small diagram shows the swaps the helper detected, not " +
                        "the answer from the practice board."
                ),
                Section(
                    "On the screen",
                    "No marks while the cards move. At the end the hero card gets a glowing frame: blue when the " +
                        "helper is sure, orange when it is a guess."
                ),
            ) + helperCommon.take(1), preview = ToolId.HERO),
            GuideTab("Guide", listOf(
                Section("How it works", "The cards are shuffled. Follow the hero card and pick it out again."),
                Section(
                    "Three rounds",
                    "Find the hero card in all three rounds to collect Finder's Coins, which you exchange for rewards."
                ),
                Section("If you miss", "You also get rewards when you fail."),
            )),
            GuideTab("Tips", listOf(
                Section("Watch one card only", "Keep your eyes on the hero card and ignore the others."),
                Section(
                    "Slow it down",
                    "The event has a speed control. Keep it at the slowest speed, also for the helper: faster swaps " +
                        "can be too quick for it to see."
                ),
                Section(
                    "Save up before it starts",
                    "Pet summons and Torches are used for the event missions, so keep them until it begins."
                ),
            )),
        ),
    )

    val treasureExcavation = Event(
        id = "treasure-excavation", name = "Treasure Excavation", subtitle = "Upgrade the vault with " +
            "keys", color = 0xFFFFD65C.toInt(),
        icon = R.drawable.ic_key, tool = null,
        tabs = listOf(
            GuideTab("Guide", listOf(
                Section(
                    "How it works",
                    "Tap a slot to reveal a key, a Vault Upgrade or a Double Reward. Two of a kind take effect."
                ),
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

    /** Screenshot hører ikke til et event og har ingen guide: kun i hjulet, under Tools og på testbænken. */
    val collage = Event(
        "team-collage",
        "Screenshot",
        "One picture or a team collage",
        0xFFA6E36B.toInt(),
        R.drawable.ic_collage,
        ToolId.COLLAGE,
        emptyList()
    )

    val wheel = events + collage
    val tools = wheel.filter { it.tool != null }

    fun event(id: String?) = events.firstOrNull { it.id == id }
}
