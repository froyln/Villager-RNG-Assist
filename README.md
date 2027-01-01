# Villager RNG Assist (Ornithe 1.12.2)

A human-timed client-side mod for **Minecraft 1.12.2 (Ornithe)** that cracks a villager's internal LCG RNG from its trade sound pitches and coaches **you** on when to close the trade GUI (`Esc`) to get the book or offer you want.

**Zero automation:** the mod never clicks slots, never sends packets, and never opens or closes GUIs for you.

## How It Works

1. **Observe & Crack:** You click your payment item in and out of the trade slot at your own pace (~1.5s apart). Each sound packet carries the exact float pitch derived from two `nextFloat()` calls of the villager's `java.util.Random`. After 6 sounds, a lattice solver (`LLL` + enumeration) recovers the 48-bit seed, and a few more clicks lock the villager's AI/sound timers to a single state.
2. **Trade at Your Pace:** Once locked, take the last trade whenever you're ready and **keep the trade GUI open**. In 1.12.2, the 40-tick trade reset countdown only ticks down while the GUI is closed.
3. **Rhythm Countdown:** The planner searches up to 33 minutes ahead (preferring multi-tick windows of 2+ consecutive good ticks when available) and displays a visual timing bar + 4-beat audio metronome (`3 - 2 - 1 - GO!`). Press `Esc` on `GO!`.
4. **Miss Detection & Reopen Recovery:** If you miss the close window, a pulsing red banner alerts you immediately. Right-click the villager within ~2 seconds (before the 40-tick timer hits 0) to pause the reset without wasting the trade level, and the mod will automatically plan a new close window.

## Controls

| Key | Action |
|---|---|
| `F6` | Cycle target preset (single books or multi-target `unbreaking3,efficiency5,silk,fortune3`) |
| `F7` | Start / stop assist on the nearest villager |
| `F8` | Toggle 4-beat rhythm **Practice Mode** (auto-calibrates your reaction/rhythm bias) |
| `F9` | Nudge manual timing offset `-5 ms` (`Shift+F9` for `+5 ms`, `Ctrl+F9` to reset) |

## Timing notes

- The countdown is a single audio clip, and it aims at the client tick that sends the close packet.
- Calibration samples are saved between sessions. Redo practice after updating, since timing changed.
- `F10` switches between the soonest and the widest window (before the countdown sounds).
- Keys are set with `keyTarget`, `keyAssist`, `keyPractice`, `keyOffset`, `keyWindow` (LWJGL key names).
- Every attempt is logged to `config/villager_rng_assist_closes.csv`.

## Configuration

Generated at `config/villager_rng_assist.properties`:

- `target` — Comma-separated list of targets (`unbreaking3`, `efficiency5`, `silk`, `fortune3`, `sharpness5`, `looting3`, `protection4`, `feather4`, `respiration3`, `depth3`, `power5`, `infinity`, `mending`, `frostwalker2`, `book:ID:LVL[:MAXPRICE]`, `offer:BUY:SELL`, `tool:ITEM:MAXPRICE[:ENC:LVL...]`). Accepting multiple targets makes 2–3 tick windows much more common.
- `horizonMinutes` — How many minutes ahead to search (default `33`).
- `minWindowTicks` — Preferred minimum consecutive good ticks (default `2` = 100 ms; falls back to the widest window found).
- `manualOffsetMs` — Manual timing offset in milliseconds.
- `audioMetronome` — Enable/disable the 4-beat note block countdown (`true` / `false`).

## Building

Requires Java 21 (builds Java 8 bytecode for Minecraft 1.12.2):

```bash
./gradlew build
```

The remapped mod jar is output to `build/libs/villager-rng-assist-<version>+mc1.12.2.jar`.
