# Souls Habby Little Helper

A lightweight, 100% on-device Android overlay helper for event mini-games in **Souls** by Habby.  
It floats as a small bubble over the game and highlights optimal moves — **it never taps or plays for you**.

> **Unofficial fan project.** Not affiliated with or endorsed by Habby. Use at your own risk.

---

## Tools

All 6 event tools run on your phone. Their logic was tested in **70,000+ simulated rounds**. Unless noted, the numbers below come from calculations and simulations, not from play in the real game, and assume the game's random choices are uniform.

> **Not everything has been tried live yet.** I can only test a tool in the real game while its event is running, and some of them haven't been live since I built the tool. Those were built and tested with recordings, screenshots and simulations instead. If a hint looks wrong, trust the game and please [open an issue](../../issues), preferably with a screenshot.

| Tool | Goal | How it decides | Calculated / simulated result |
|---|---|---|---|
| **Lucky Puzzle** | Reach **80 %** (or **100 %**) in the fewest moves | Exact optimal value table (`lucky20.bin` / `lucky25.bin`) + live endgame solver, incl. Hold & Flip All | **5.50** moves avg to 80 % (**50 %** in ≤ 5 moves, **98 %** in ≤ 6) · **7.56** cost to 100 % |
| **Magic Bingo** | **Most bingos** (default) or **4-bingo chest** | Exact backward DP over all remaining turns (0 ms lookup on turns 1–2) | **3.23** bingos avg · **96.7 %** for ≥ 3 · *4-chest mode:* 4+ rises **25.9 % → 26.2 %**, but ≥ 3 drops **96.7 % → 94.7 %** |
| **Mimic Capture** | Trap the mimic with the largest area | Finds a 100 % guaranteed pen first (fixed or 1-move adaptive), falls back to highest trap odds | **98–99 %** trap rate · ~15 tiles avg area · **0** broken safe plans |
| **Sweet Gift** | **Golden Gate** (default) or **Gold rewards** (auto on Golden Board) | Exact cell odds from axis duplicates `(rowCount × colCount) / 36`; evaluates all 1–2 swaps | Golden Gate **25.2 % → 36.6 %** (+45 %) · Golden Board gold EV **0.57 → 0.81** (+42 %) |
| **Pet Memory** | Remember all 6 pairs without mistakes | Stores a compact color fingerprint per card during the 3 s countdown; filters popups, dimming & match overlays | **0** wrong pairs across 1,500 noisy simulated rounds |
| **Find a Hero** | Track the hero card while shuffling | Tracks empty-slot brightness peaks at 30–60 fps to detect each pair swap; switches to *not sure* on lag | Right in all **6** rounds of a real recording · says *not sure* when frames are missing *(keep event at slowest speed)* |

<details>
<summary><strong>How each solver works (short breakdown)</strong></summary>

- **Lucky Puzzle:** Reads the 5×5 board, active block, and Hold slot. Every legal placement (active or swapped with Hold) is scored against a precomputed optimal table covering all future random blocks. Near the goal, the endgame is solved live, including when **Put in Hold** or **Flip All** (100 % mode) is cheaper.
- **Magic Bingo:** Waits for two matching scans to confirm your turn, then evaluates every possible future sequence (your picks maximize, the game's random picks average). **Trade-off:** choosing **4-bingo chest** adds less than half a percentage point to your 4+ chance, but you miss the third bingo more often (5.3 % of boards instead of 3.3 %). *Most bingos* is the safest default.
- **Mimic Capture:** Simulates the mimic's shortest paths to the edge on the 7×7 hex grid. Prioritizes a **guaranteed** trap that holds regardless of which tied shortest path the mimic chooses; only uses probability when no guaranteed pen exists.
- **Sweet Gift:** Counts duplicate cakes (rows) and candies (columns) on the axes to compute exact draw odds, then exhaustively tests every 1- and 2-swap plan (< 3 ms), avoiding double-counting multiple Gates in the same group and showing the highest-impact swap first. On a Golden Board, tap a hero picture to prioritise that hero, or choose **Any** for overall gold rewards. **Change** lets you pick again while swaps remain.
- **Pet Memory:** Learns all 6 motifs during the countdown and automatically identifies the card back once flipped. Points to the next pair (or directly to the partner once you flip one) while ignoring overlays and brief interruptions.
- **Find a Hero:** Locks onto the highlighted hero, measures card-back brightness, and tracks which two slots briefly expose the lighter table during each swap. If frames drop or swaps overlap ambiguously, it still shows its best guess, but marks it as *not sure*.

</details>

**Screenshot** isn't tied to an event. Take one picture of the game, or make a **team collage**: photograph up to 5 teams, with or without gear, and get them as one picture. You switch team in the game yourself and tap the camera; swap, retake, crop and share afterwards. Share it as one picture, or as one per team when there are many. Collage pictures are at most 2048 pixels on the longest side, so they are quick to send.

**Practice** lets you try every event tool without opening the game.

*More events will be added over time.*

---

## Speed

Since 0.9.2, the heavy work runs in **Rust** instead of Kotlin. Measured on the same boards, Rust is **2 to 6 times faster**, and both gave the same answers every time.

| Tool | Find the board | Read the board | Work out the best move (average) |
|---|---|---|---|
| **Lucky Puzzle** | 21.9 → **5.4 ms** | 1.64 → **0.31 ms** | 4.69 → **1.64 ms** |
| **Pet Memory** | 49.9 → **10.5 ms** | 4.88 → **1.74 ms** | – |
| **Magic Bingo** | 72.1 → **16.5 ms** | 10.2 → **4.1 ms** | 9.1 → **2.6 ms** |
| **Mimic Capture** | 80.0 → **27.5 ms** | 12.2 → **5.0 ms** | 0.17 → **0.05 ms** |
| **Sweet Gift** | 58.2 → **12.0 ms** | 10.5 → **4.3 ms** | 2.09 → **0.37 ms** |
| **Find a Hero** | 1.17 → **0.57 ms** | – | – |

Kotlin → Rust, lower is better. Median of three runs on an Android emulator, so your phone will show other times. The time Android takes to capture the screen is not included. All the numbers are in the [0.9.3 release notes](releases/v0.9.3.md).

---

## Privacy & How It Works

- **No auto-tapping:** Uses Android's **Accessibility Service** only to read the game window and draw hint overlays. It has **no gesture permission** and never sends input.
- **Screen recording (Find a Hero only):** Needs 30–60 fps to follow moving cards, so it uses Android's `MediaProjection` while active (Android prompts you every time). Frames stay in RAM and are never saved. This is the sole reason for the foreground service permissions.
- **Saved pictures (Screenshot only):** A picture is saved only when you ask for it. A single screenshot goes straight to your Gallery (`Pictures/Souls Helper`). Pictures for a collage stay in the app's private storage until you save the collage or start over. The finished collage goes to your Gallery, also when you tap Share.
- **100 % offline:** Zero network permissions, zero telemetry, zero external dependencies. Everything runs on your phone.

---

## Install

Requires **Android 11 or newer**. There are two files, and both have the same features:

| File ends with | Use it for |
| --- | --- |
| `_arm64.apk` | Almost every phone. Try this one first. |
| `_arm32.apk` | Phones with 32-bit Android, such as Samsung Galaxy A02 and A11. Use it if the arm64 file will not install. |

There is no file for x86_64 devices, such as some Chromebooks and emulators on a computer. They can use [0.9.2](../../releases/tag/v0.9.2) or build the app from the source code.

1. Download and install the latest APK for your phone from [Releases](../../releases).
2. Open the app → **Settings** → enable the **Accessibility Service**.
   - *Android 13+ tip:* if the toggle is greyed out, open **App info → ⋮ → Allow restricted settings** first.
3. Set battery usage to **Unrestricted** so Android does not kill the floating bubble in the background.

To update, install the new version on top of the old one. Your settings are kept.

**Screen readers:** TalkBack can read and press the bubble. It says what a press does: open tools, close tools or stop the running tool.

---

## Build & Test

Built with **plain Android SDK (no AndroidX)**, Kotlin, Rust and Gradle. Use JDK 21, SDK 37 and Android NDK 28.2.13676358. The Rust version is pinned in `native/rust-version`; install it with `rustup toolchain install $(cat native/rust-version) --target aarch64-linux-android,armv7-linux-androideabi`. To run it in an x86_64 emulator, also add the target `x86_64-linux-android` and build with `-Pemulator`. Alternatively, add `-PnoRust` to Gradle for a Kotlin-only build without Rust or the NDK.

```sh
./gradlew assembleDebug testDebugUnitTest
```

- Slow tests are skipped by default; add `-Pfull` to run everything.
- High-volume headless logic simulations can be scaled with `-Pfull -Dsim.scale=3` (runs all 6 event tools on JVM without an emulator).
- Screen-reading tests use real game screenshots kept outside this repository and are automatically skipped if absent.

### Release builds

Signed with a keystore outside the repository:

```sh
SOULS_KEYSTORE=/path/to/souls-helper.jks \
SOULS_KEYSTORE_PASSWORD=... \
./gradlew assembleRelease
```

---

## License

MIT — see [LICENSE](LICENSE).
