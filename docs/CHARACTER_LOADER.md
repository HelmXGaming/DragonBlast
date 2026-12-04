# Character loader: research notes and plan

Goal: mods that add a **new character** (ID 100 and up, such as the `.rb2mod` packages from the PC port's Mod
Manager) appear in the roster as new fighters. Status: research only, nothing implemented yet.

Everything below was measured on the USA Rev 1 disc (`default.xex` SHA-256 `d0291e64…e989c`).

## Findings

1. **The retail game has exactly 100 characters, IDs 0–99.** In `st_pack_battle_character_pt_x360.afs` (5,736
   entries) every per-character asset family has exactly 100 members. Nothing exists for ID 100+, so a new character
   cannot be added as data alone; code must be redirected. (The PC port's Mod Manager reserves IDs 0–100 and hands
   out mod IDs from 101, which matches.)
2. **Entries are found by arithmetic on the ID, not by name.** The AFS name table says `battl` for every entry. Attack
   effects/operate files sit at `ID * 42 + slot*3 + k` (ID 71 → entry 2982). Models, movesets and select images sit
   in other regions of the same archive in ID order.
3. **Per-character tables in code are sized for 100.** `sub_8237FF70` and `sub_8237FFE0` (found by searching the
   image for `mulli rD,rA,42`) are accessors of the form `table[charId*42 + slot + 14]` and `+ 28`, where the
   table is a 32-bit array read from a loaded data blob; `-1` means "no data". Eight `mulli ...,42` sites exist
   (`sub_822D65C8`, `sub_822E0A10`, `sub_82314208` x2, `sub_8237FF70`, `sub_8237FFE0`, `sub_824AEA30`,
   `sub_82545208`). 163 functions compare against 99/100/101 (many are unrelated); the character-related ones
   have not been separated out yet.
4. **The mod format (`.rb2mod`) already says what is needed**: `character.json` names a base character to inherit
   from (`"parameters": "rb2:characters/071_vegeta_6"`, moveset, attacks, aura, voices), local asset folders
   (`Models`, `Common`, `Attacks`, `CharacterSelect`, `Reaction`) holding raw archive entries (`STPZ` / `STPK`),
   costumes, and a requested ID. Its `.zpak` files are archive entries as they sit in the game's AFS, so they can be
   served through the entry overlay (SDK patch 0050) once the engine knows where to look.

5. **The PC port reads mods from `Modloader\Characters\<id>_<name>\`** next to `Raging Blast 2.exe` (strings of the
   Mod Manager 1.0.2, a .NET/Avalonia app): the manager only unpacks `.rb2mod` files into that folder, toggles them
   (`ModManager\Disabled\Characters`, `Mods\Removed`) and organises IDs (mod IDs start at 101; 0-100 and the RB1
   roster 120-192 are reserved). The loader itself is inside the PC port ("Raging Blast Engine", v0.9.8 or newer,
   with a launcher that has a Mods button); it is not in the manager and not on GameBanana. Its source is not public.
6. **A costume's model is three consecutive archive entries `[i, s, v]`** (geometry, `.spr`, `.vram`). Example: Vegeta
   `071_vegeta_6` 1p = entries 5117-5119, 2p = 5120-5122. The older replacement mods (e.g. the "RB2 Character
   Modpack" on GameBanana) are named `NNN_<name>_<form>_<1p|2p|3p>_{i,s,v}.zpak` and are exactly those entries in
   the game's own `STPZ` format, so they map one-to-one onto `afs/<archive>/<index>.bin` (SDK patch 0050) without a
   loader. Caveat: that pack was made from PS3 assets (inner names `..._PS3.spr`); X360-native mods (inner names
   `..._X360.spr`, like the Vegeta Daima `.rb2mod`) are the ones that can work on this port unconverted.

## What the loader has to do

For a mod character with ID N >= 100, every place that turns a character ID into data must find the mod's data:

- **Asset lookups** (models, movesets, attack effects, select/HUD images, voices): redirect the archive entry
  that the arithmetic would pick to the mod's entry. The entry overlay already supports serving the bytes; what is
  missing is making the game's index land on a slot that holds them (a table of extra entries appended to the
  archive, referenced by redirected accessors).
- **Parameter and moveset tables** (the `*42` accessors and others): hook the accessors; for ID >= 100 look in a
  table built from the mod instead of the game's blob. Inheriting from a base character (`parameters`: 071) means
  reuse that character's rows, so a first version can alias ID N to the base character's rows plus overrides.
- **Roster / character select**: add N to the list the select screen builds (grid layout, cursor movement, chips).
- **Everything else keyed by ID**: versus screen, results, story/progress tables, AI, unlocks, save data.

## Plan

1. **Map the ID-keyed code.** Using the recompiled function list (`named_functions.toml`) and the PE image:
   find every character-ID table access (strides 42, 14, 24, 100-bounded loops), separate them from unrelated
   uses, and group them (assets / parameters / roster / UI). Deliverable: a table of accessor → data → hook.
2. **Prove one character end to end the cheap way:** take over an existing ID (for example one unused boss form):
   replace its archive entries with a mod's, confirm the game loads the model and moveset. This exercises the
   entry overlay with a real mod (raw `STPK` in a compressed slot, unknown until tried) and needs no hooks.
3. **Accessor hooks for ID >= 100:** one hook per accessor from step 1, driven by a small table the launcher
   writes next to `active.txt` (ID, base character, entry indices). Start with the asset accessors, then parameters,
   then the roster.
4. **Launcher:** enable the switch for character mods once steps 2–3 work for them; ID conflict handling
   (`ModStore.idConflicts` exists) and an "organize IDs" step like the PC manager's.

## Test loop

Each step needs the game running on a device: build the native libraries, install, load a fight, read the log.
That loop (and `adb`) lives on the developer's machine with the Poco attached, so steps 2 onward should be
done there; steps 1 and the data tooling can be done anywhere with the disc.

## Step 2 test mods (Vegeta 2p costume <- Vegeta Daima)

`tools/mods/make_afs_mod.py --wrap` builds them from the Daima `.rb2mod`'s 2p `.zpak` files (raw STPK, inner names
`..._X360.spr`) into entries 5120 (i) / 5121 (s) / 5122 (v) of `st_pack_battle_character_pt_x360.afs`:
- `vegeta-daima-2p-wrapped.zip`: STPK wrapped as STPZ/0DCS with stored (`0RCS`) chunks, laid out like retail entries
  (round-trips through `dcs()`).
- `vegeta-daima-2p-raw.zip`: the raw STPK as is.
Test: import, enable, start the game, pick Vegeta, choose the 2p costume. Try `wrapped` first; if the game hangs or
crashes while loading, try `raw`. Risks: the loader may not accept stored chunks; the Daima textures (vram ~10 MB)
are far bigger than the retail ones (~0.45 MB), which may overflow a fixed buffer. Run with `--afs_trace=true` to see
whether the entries were read at all.

## Tracing which entries the game reads (patch 0051)

Run the game with `--afs_trace=true` (Debug tab, extra arguments). The first read of each AFS entry is logged once
to `logs/rb2.log` as `AFS read <archive> entry <N> (<bytes> bytes, offset <off>)`, including entries served from a
mod. Pick a character, start a fight, and the log lists exactly which entries that ID pulled in: this maps ID to
entries without more static analysis. Verified on the host against a reference file (each entry logged once).

## Tools used

- `tools/mods/afs_index.py` (names inside each archive entry).
- PE image from `tools/renut/extract_rb2_shaders.py:xex_image`, disassembled with Capstone (PPC, big-endian,
  64-bit); function names from `named_functions.toml`.
