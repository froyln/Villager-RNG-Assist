# Villager RNG Assist (Ornithe 1.12.2)

A **100% pure client-side**, human-timed mod for **Minecraft 1.12.2 (Ornithe)** that cracks a villager's internal LCG RNG from its trade sound pitches and coaches **you** on when to close the trade GUI (`Esc`) to unlock the book or offer you want.

- **Zero automation:** never clicks slots, never sends packets, never opens or closes GUIs for you.
- **Zero server hooks:** no `MinecraftServer` or `ServerPlayNetworkHandler` mixins—treats singleplayer identically to a 0-ping server using only standard client-received packets (`WorldTimeS2CPacket`, `SoundEventS2CPacket`).

## How It Works

1. **Pick Targets:** Click the **RNG Config** button on the villager trade screen (or press `Shift+F6` anywhere) to toggle multiple wanted books, preferred window width (`1t`/`2t`/`3t`), search horizon, and metronome volume.
2. **Observe & Crack:** Press `F7` next to a villager and open its trade GUI. Click your payment item in/out whenever the cooldown bar turns green (~1.1–1.5s apart). After 6 sounds, a lattice solver (`LLL` + enumeration) cracks the 48-bit seed off-thread, and optimal-split click hints lock the villager's state in just a few more clicks.
3. **Trade at Your Pace:** Once locked, take the last trade whenever you're ready and **keep the trade GUI open**. In 1.12.2, the 40-tick reset countdown only runs while the GUI is closed.
4. **Rhythm Countdown:** The planner searches ahead for the widest, soonest, and cheapest good close windows (`F10` cycles between them). A sample-accurate 44.1 kHz audio metronome + `3 - 2 - 1 - GO!` beat lamps + client-tick-phase-aligned timing bar count you down. Press `Esc` on `GO!`.
5. **Miss Detection & Reopen Recovery:** If you miss the close window, a pulsing red banner alerts you immediately. Right-click the villager within ~2 seconds (before the 40 ticks run out) to pause the reset without wasting a trade level, and the mod automatically plans a new close window.

## Controls

| Key | Action |
|---|---|
| `F6` / `Shift+F6` | Cycle target preset / Open **RNG Config** multi-target screen |
| `F7` | Start / stop assist on the nearest villager |
| `F8` | Toggle 4-beat rhythm **Practice Mode** (auto-calibrates your reaction/rhythm bias) |
| `F9` | Nudge manual timing offset `-5 ms` (`Shift+F9` `+5 ms`, `Ctrl+F9` reset) |
| `F10` | Switch between widest, soonest, and cheapest close windows before countdown locks |

## Configuration

Stored in `config/villager_rng_assist.properties` (with close history logged to `config/villager_rng_assist_closes.csv`):

- `target` — Comma-separated list of targets (`unbreaking3`, `efficiency5`, `silk`, `fortune3`, `mending`, `sharpness5`, `looting3`, `protection4`, `feather4`, `respiration3`, `depth3`, `power5`, `infinity`, `frostwalker2`, `book:ID:LVL[:MAXPRICE]`, `offer:BUY:SELL`, `tool:ITEM:MAXPRICE[:ENC:LVL...]`).
- `horizonMinutes` — How many minutes ahead to search (default `33`).
- `minWindowTicks` — Preferred minimum consecutive good ticks (default `2` = 100 ms; falls back to the widest window found).
- `audioMetronome` / `metronomeVolume` — Enable/disable and set volume (`0.05`–`1.0`) for the 4-beat metronome.
- `manualOffsetMs` / `calibrationSamples` — Manual offset and persisted auto-calibration samples.
- `keyTarget`, `keyAssist`, `keyPractice`, `keyOffset`, `keyWindow` — Customizable LWJGL key names.

## Building & Testing

Requires Java 21 (compiles Java 8 bytecode for Minecraft 1.12.2):

```bash
./gradlew test build
```

The remapped mod jar is written to `build/libs/villager-rng-assist-<version>+mc1.12.2.jar`.
