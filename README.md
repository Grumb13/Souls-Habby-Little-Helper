# Souls Habby Little Helper

A small Android helper for event mini-games in **Souls** by Habby. It shows a floating bubble
over the game and gives suggestions. It never taps for you.

> Unofficial fan project. Not affiliated with or endorsed by Habby. Use at your own risk.

## Tools

- **Lucky Puzzle**: reads the 5×5 board, the current block and the Hold block from the screen,
  and suggests the placement that reaches the goal (80 % or the full board) in the fewest
  placements on average. The suggestion comes from a precomputed table of exact optimal values
  (`app/src/main/assets/lucky20.bin`, `lucky25.bin`) and uses the Hold block when that is better.
  For the full board it also tells you when Flip All is cheaper than placing more blocks.
- **Pet Memory**: remembers the cards during the countdown and marks the matching pairs.
- **Magic Bingo**: reads the 5×5 board and marks the slot that gives the most bingos on average.
  Every way the rest of the board can go is worked through, assuming the game's own slots are random.
- **Mimic Capture**: marks the next tile to bomb. It looks for a plan that always traps the mimic and
  keeps as many tiles as possible inside.
- **Sweet Gift**: shows which two rewards to swap before you draw, on the normal and the Golden Board.
- **Find a Hero**: follows the hero card while the cards are shuffled and marks it at the end. Keep the
  event at its slowest speed.

More events will be added over time.

## How it works

- An Android **accessibility service** takes screenshots of the game window and draws hints in an
  overlay on top of it.
- It has no gesture permission and never sends taps.
- **Find a Hero** needs to see the cards move, so it uses Android's screen recording while it runs.
  Android asks you every time. The pictures stay in memory and are never saved. This is the only use of
  the two foreground service permissions in the manifest.
- Everything runs on the phone. Nothing is sent anywhere.

## Install

1. Download the APK from [Releases](../../releases) and install it.
2. Open the app → Settings → turn on the accessibility service.
   On Android 13+, if the switch is grey: App info → ⋮ → *Allow restricted settings*.
3. Set battery usage to *Unrestricted* so Android doesn't stop the bubble.

Requires Android 11 or newer.

## Build

Plain Android SDK (no AndroidX), Kotlin, Gradle.

```sh
./gradlew assembleDebug testDebugUnitTest
```

Slow tests are skipped by default. Add `-Pfull` to run them all.

Release builds are signed with a key outside the repository:

```sh
SOULS_KEYSTORE=/path/to/souls-helper.jks SOULS_KEYSTORE_PASSWORD=... ./gradlew assembleRelease
```

The screen-reading tests use real game screenshots, which are not included in this repository.
Without them those tests are skipped.

## License

MIT, see [LICENSE](LICENSE).
