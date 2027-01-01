package dev.grumb13.soulshelper.game

private const val GOLDEN_RB_MIN = 78
private const val GOLDEN_R_MIN = 220
private const val GOLDS = 4
private const val GATE_WOOD_MIN = 0.62f

internal object SweetGiftReader {
    private class IconAxes(val rowGroups: List<Int>, val colGroups: List<Int>)
    private class TileMasks(val gates: Long, val golds: Long)

    internal fun readBoard(
        px: Pixels,
        s: SmallImage,
        g: SweetGiftGrid,
        full: SweetGiftGrid,
        alreadyCheckedClear: Boolean = false,
    ): SweetGift.Board? {
        if (!alreadyCheckedClear &&
            SweetGiftMeasure.fitAndClear(s, g).second < SweetGiftScanner.MIN_CLEAR_SEGS
        ) return null
        return readBoardChecked(px, s, g, full)
    }

    private fun readBoardChecked(
        px: Pixels,
        s: SmallImage,
        g: SweetGiftGrid,
        full: SweetGiftGrid,
    ): SweetGift.Board? {
        // 1. Tjek den tomme øverste-venstre hjørneramme (-1, -1): lys, varm, ensartet (afviser popups/andre spil).
        val corner = SweetGiftMeasure.cornerFrame(s, g) ?: return null
        val isGolden = (corner[0] - corner[2]) > GOLDEN_RB_MIN &&
            corner[0] > GOLDEN_R_MIN
        return readAxes(s, g)?.let { axes ->
            readTiles(px, full, isGolden)?.let { tiles ->
                // 4. Læs statusbjælken under brættet (CAN_SWAP / EDITING / LOCKED).
                SweetGiftMeasure.readBar(s, g)?.let { bar ->
                    SweetGift.Board(
                        rowGroups = axes.rowGroups,
                        colGroups = axes.colGroups,
                        gates = tiles.gates,
                        golds = tiles.golds,
                        isGolden = isGolden,
                        bar = bar,
                        swapsLeft = if (bar == SweetGift.BarState.CAN_SWAP) {
                            SweetGiftMeasure.readSwaps(px, full)
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    private fun readAxes(s: SmallImage, g: SweetGiftGrid): IconAxes? {
        // 2. Aflæs og grupper de 6 top-bolsjer og 6 venstre-kager.
        val candies = Array(SweetGift.N) { c -> SweetGiftIcons.iconPatch(s, g.candyX(c), g.candyY, g.scale) }
        val cookies = Array(SweetGift.N) { r -> SweetGiftIcons.iconPatch(s, g.cookieX, g.cookieY(r), g.scale) }
        val flat = candies.any { SweetGiftIcons.isFlat(it) } || cookies.any { SweetGiftIcons.isFlat(it) }
        // Under træk-animation bliver 5 kolonner/rækker mørklagt mens 1 lyser op –
        // afvis hvis én akse er ujævnt dæmpet.
        if (flat || SweetGiftTiles.hasDimmedAxisHighlight(s, g)) return null
        return clusterAxes(candies, cookies)
    }

    private fun clusterAxes(candies: Array<IntArray>, cookies: Array<IntArray>): IconAxes? =
        SweetGiftIcons.clusterIcons(candies)?.let { colGroups ->
            SweetGiftIcons.clusterIcons(cookies)?.let { rowGroups -> IconAxes(rowGroups, colGroups) }
        }

    private fun readTiles(px: Pixels, full: SweetGiftGrid, isGolden: Boolean): TileMasks? {
        // 3. Klassificér alle 36 felter på fuld opløsning.
        //    Tjek guldkant FØR trædør (og spring trædør helt over på Golden Board), så varme helteportrætter
        //    eller guldkister aldrig kan fejllæses som Golden Gates.
        var gates = 0L
        var golds = 0L
        for (i in 0 until SweetGift.CELLS) {
            val tx = full.x(i); val ty = full.y(i)
            if (SweetGiftTiles.isGoldTile(px, tx, ty, full.pitch)) {
                golds = golds or SweetGift.bit(i)
            } else if (!isGolden &&
                SweetGiftTiles.woodDoorFraction(px, tx, ty, full.pitch) >= GATE_WOOD_MIN
            ) {
                gates = gates or SweetGift.bit(i)
            }
        }

        val gateCount = java.lang.Long.bitCount(gates)
        val goldCount = java.lang.Long.bitCount(golds)
        // Alle brætter har præcis 4 guldpræmier, og 2 Gates (0 på Golden Board). Færre betyder, at et skær
        // dækker en kant, eller at et felt er på vej et andet sted hen. Så ville planen være forkert;
        // næste billede er bedre.
        if (goldCount != GOLDS || gateCount != (if (isGolden) 0 else 2)) return null
        return TileMasks(gates, golds)
    }
}
