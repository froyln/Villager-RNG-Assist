# Villager RNG Assist (Ornithe 1.12.2)

A **100% pure client-side**, human-timed mod for **Minecraft 1.12.2 (Ornithe)** that cracks a villager's internal LCG RNG from its trade sound pitches and coaches **you** on when to close the trade GUI (`Esc`) to unlock the book or offer you want.

- **Zero automation:** never clicks slots, never sends packets, never opens or closes GUIs for you.
- **Zero server hooks:** no `MinecraftServer` or `ServerPlayNetworkHandler` mixins—treats singleplayer identically to a 0-ping server using only standard client-received packets (`WorldTimeS2CPacket`, `SoundEventS2CPacket`, `InventoryMenuConfirmS2CPacket`).

## How It Works

1. **Pick Targets (`RNG Config` / `Shift+F6`):** Toggle multiple wanted books, apply a **Max Price** emerald cap, use 1-click presets (`Top 4`, `Mending`, `Combat`, `Armor`, `Dia Pick`), and adjust preferred window width (`1t`/`2t`/`3t`), search horizon, and metronome volume. Your lifetime hit rate & reopen-saves are shown at the bottom.
2. **Observe & Crack (`F7`):** Look at an adult villager (crosshair-targeted, trading-hall safe with a 0.85-block sound filter) and press `F7`, then open its trade GUI. The mod immediately checks the villager's career & level and warns you upfront if the villager is maxed out or if the next level cannot unlock an Enchanted Book. Put your payment item in, then take it out again (only putting it in makes the villager answer), whenever the cooldown bar turns green (with a subtle click cue and optimal-split timing hints).
3. **Trade Any Unlocked Offer:** Once locked, take **any** unlocked trade at your own pace (the mod tracks per-offer `uses`/`maxUses` and suggests unused 0-use pages for a guaranteed 100% unlock) and **keep the trade GUI open**. From then on leave the slots alone: every click the villager answers changes its RNG, so the mod has to plan again.
4. **Rhythm Countdown:** The planner shows live `0–100%` scan progress and cycles between **widest**, **soonest**, and **cheapest** good windows (`F10`). A `-5.0s` heads-up chime precedes the sample-accurate 44.1 kHz `3 - 2 - 1 - GO!` audio metronome, visual beat lamps, and client-tick-phase-aligned timing bar (compensated by live `ClickSlot → MenuConfirm` RTT on servers, for aiming as well as for judging the close). Press `Esc` on `GO!`.
5. **Miss Detection & Reopen Recovery:** If you miss the close window (or accidentally reopen too early on a hit), right-click the villager within ~2 seconds before the 40-tick reset timer expires to pause the reset without wasting a trade level—the mod automatically re-plans a new close window. If external interference (e.g., a zombie) desyncs the RNG mid-wait, it detects the mismatch and lets you re-crack while keeping the reset paused.

After a level-up the villager regenerates for 10 seconds, which uses up random numbers; the mod waits for that before it collects sounds.

## Controls

| Key | Action |
|---|---|
| `F6` / `Shift+F6` | Cycle target preset / Open **RNG Config** multi-target & settings screen |
| `F7` | Start / stop assist on the adult villager under your crosshair (or nearest) |
| `F8` | Toggle 4-beat rhythm **Practice Mode** (`SPACE` or `E` on `GO!`, with 10-press spread strip & auto-calibration) |
| `F9` | Nudge manual timing offset `-5 ms` (`Shift+F9` `+5 ms`, `Ctrl+F9` reset) |
| `F10` | Cycle between **widest**, **soonest**, and **cheapest** close windows before countdown locks |

## Configuration

Stored in `config/villager_rng_assist.properties` (close history logged to `config/villager_rng_assist_closes.csv`):

- `target` — Comma-separated list of targets (`unbreaking3`, `efficiency5`, `silk`, `fortune3`, `mending`, `sharpness5`, `looting3`, `protection4`, `feather4`, `respiration3`, `depth3`, `power5`, `infinity`, `frostwalker2`, optional `:MAXPRICE` shorthand like `mending:14`, or `book:ID:LVL[:MAXPRICE]`, `offer:BUY:SELL`, `tool:ITEM:MAXPRICE[:ENC:LVL...]`).
- `horizonMinutes` — How many minutes ahead to search (default `33`).
- `minWindowTicks` — Preferred minimum consecutive good ticks (default `2` = 100 ms; falls back to widest found).
- `audioMetronome` / `metronomeVolume` — Toggle and set volume (`0.05`–`1.0`) for the 4-beat metronome.
- `manualOffsetMs` / `calibrationSamples` — Manual offset and persisted auto-calibration samples.
- `keyTarget`, `keyAssist`, `keyPractice`, `keyOffset`, `keyWindow` — Customizable LWJGL key names.

## Building & Testing

Requires Java 21 (compiles Java 8 bytecode for Minecraft 1.12.2):

```bash
./gradlew test build
```

The remapped mod jar is written to `build/libs/villager-rng-assist-<version>+mc1.12.2.jar` and built automatically on every push via GitHub Actions.
