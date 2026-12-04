# Changelog

## Unreleased

- **`--afs_trace=true` (SDK patch 0051):** logs the first read of each AFS entry to `logs/rb2.log`, to map which
  entries each character ID loads (see `docs/CHARACTER_LOADER.md`).
- **Mods tab (More → Mods):** add a `.zip` or `.rb2mod`, switch mods on and off, remove them, master "Enable mods" switch.
  Replacement mods are laid over the game in memory at start-up (SDK patches 0049 and 0050,
  `--mods_overlay_list`); the extracted game is never modified. A `data/` tree replaces whole files; an
  `afs/<archive>/<index>.bin` file replaces one entry inside a `st_pack_*.afs` archive, which is where nearly all the
  game's assets live (`tools/mods/afs_index.py` finds an entry's index, `tools/mods/make_afs_mod.py` builds a mod).
  The archive patching is tested on the PC against the real packs but not yet in the game. `.rb2mod`
  new-character packages from the PC Mod Manager are stored and listed but cannot be switched on until the engine has a
  character loader.
- **English only:** the launcher is English-only; the Portuguese and Spanish strings and the app-language selector are
  gone (the in-game language option stays).

## 0.3.2 — 2026-11-28

### Português (BR)
- **Idioma do jogo (sistema Xbox 360) (#8):** nova opção em **Mais → Sobre → Aplicativo → Idioma do jogo** (Celular/automático, Inglês, Espanhol, Francês, Alemão, Italiano e Japonês). O `XGetLanguage` no SDK agora respeita `--user_language` (antes ficava fixo em inglês), liberando o espanhol e o francês já presentes na ISO americana.
- **Editor de controles: D-Pad completo (#7):** adicionados os botões direcionais (`↑`, `↓`, `←`, `→`) em **Botões do controle** e `←`, `→`, `L3`, `R3` no editor de macros, permitindo adicionar D-Pad Esquerda/Direita diretamente para usar a fusão.
- **Otimização de CPU, pacing e temperatura (#5):**
  - Backoff cooperativo nos loops de espera em `NtYieldExecution` (`rb2_yield_backoff_us`, ajustável ao vivo), reduzindo o uso contínuo de 80–100% nos cores grandes e o aquecimento.
  - Fim do duplo pacing no Renut (`rb2_renut_skip_vsync_timer`): o timer antigo de vsync é desativado quando o Renut está ativo, deixando o ritmo dos quadros com o próprio Renut.
  - Afinidade de threads no Renut: chips com cores médios fortes (≥ 3,2 GHz) agora mantêm o jogo fora do prime core por padrão (como no modo 5), evitando picos de 100% e calor excessivo.

### English
- **Game language (Xbox 360 system language) (#8):** new option under **More → About → App → Game language** (Phone/auto, English, Spanish, French, German, Italian, Japanese). `XGetLanguage` in the SDK now returns `--user_language` instead of hardcoded English, unlocking Spanish and French built into the USA disc.
- **Controls editor: full D-Pad support (#7):** added D-Pad directions (`↑`, `↓`, `←`, `→`) under **Pad buttons** and `←`, `→`, `L3`, `R3` in the macro editor, making it easy to add D-Pad Left/Right for Fusion.
- **CPU, pacing and thermal optimizations (#5):**
  - Cooperative backoff on `NtYieldExecution` spin-wait loops (`rb2_yield_backoff_us`, hot-reloadable), cutting constant 80–100% big-core usage and heat.
  - Removed double pacing on Renut (`rb2_renut_skip_vsync_timer`): the legacy vsync timer is skipped when Renut is active so Renut paces swaps on its own grid.
  - Renut thread affinity: chips with strong mid cores (≥ 3.2 GHz) now keep the game off the prime core by default (matching mode 5) to prevent 100% prime-core spikes and thermal throttling.

### Español
- **Idioma del juego (sistema Xbox 360) (#8):** nueva opción en **Más → Acerca de → Aplicación → Idioma del juego** (Móvil/automático, Inglés, Español, Francés, Alemán, Italiano y Japonés). `XGetLanguage` en el SDK ahora respeta `--user_language` en lugar de quedarse fijo en inglés, desbloqueando el español y el francés incluidos en el disco USA.
- **Editor de controles: cruceta (D-Pad) completa (#7):** añadidos los botones direccionales (`↑`, `↓`, `←`, `→`) en **Botones del mando** y `←`, `→`, `L3`, `R3` en el editor de macros, permitiendo añadir D-Pad Izquierda/Derecha directamente para la fusión.
- **Optimizaciones de CPU, ritmo de cuadros y temperatura (#5):**
  - Espera cooperativa (backoff) en los bucles activos de `NtYieldExecution` (`rb2_yield_backoff_us`, ajustable en vivo), reduciendo el uso constante del 80–100% en los núcleos grandes y el calentamiento.
  - Eliminado el doble pacing en Renut (`rb2_renut_skip_vsync_timer`): el temporizador de vsync anterior se omite con Renut activo para que Renut controle el ritmo de los cuadros directamente.
  - Afinidad de hilos en Renut: los chips con núcleos medios potentes (≥ 3,2 GHz) mantienen el juego fuera del núcleo prime por defecto (como en el modo 5), evitando picos al 100% y sobrecalentamiento.

## 0.3.1 — 2026-11-19
Not tested on a device yet (none was free): built and checked on the PC only.

- **Game did not open (#1, #2, #4).**
  - Adreno 6xx on the phone's own driver (Snapdragon 860/865, Adreno 640/650) lacks what the Renut needs. The game
    closed; it now runs on Xenia instead, and Graphics → Renderer says why. A Turnip from the Drivers tab brings the
    Renut back.
  - Since 0.3.0 Xenia could not start on any phone ("GPU plugin 'xenos' not found"), and drivers from the Drivers tab
    (Turnip) failed to load ("the driver found no GPU"): both looked for their files next to the unpacked game instead
    of in the APK's library folder. Fixed.
- **Renut fixes from Zandatsu** (same renderer):
  - Mali-G710/G720/G925 (POCO X7 Pro, X8 Pro, Pixel 7, Dimensity 9000–9400): picture cut to a corner. Viewport and
    scissor are set again in each render pass, the screen output has its own command list, and each scissor change on
    three-digit Mali opens its own pass.
  - Mali-G615 crash while compiling shaders and PowerVR BXM crash at start: the shader the driver dies on is recorded,
    pipelines are then compiled one at a time, and one that kills the driver twice is skipped.
  - Infinite shader constants become the largest finite value (0 × inf = 0 as on the Xbox 360; black sky on Mali in
    Zandatsu). May also fix the missing water on Adreno (#3), still to confirm.
  - The log names the Vulkan driver and its version.
- **Xenia:** occlusion queries off outside Adreno (the Mali-G57 driver crashes in them).
- **Graphics → Renderer:** on Adreno without a Turnip driver, a warning says to use Turnip for the Renut, with a button to the Drivers tab.
- **Touch controls: swipe buttons.** Fewer buttons on screen: touch, slide towards a direction, lift.
  - Transform: holds RT (Tenkaichi 3: R3) and the slide picks the diamond slot (↑ Y/△, → B/○, ↓ A/✕, ← X/□).
  - Super Attacks (Tenkaichi 3: L2 + △): tap = Super Attack 1, slide ↑ = Ultimate, → / ↓ / ← = Super Attacks 2, 3, 4.
  - Guard (Tenkaichi 3: ○): hold to block, slide ↑ counter, → throw, ↓ vanishing, ← sway.
  - Flight: slide ↑ to ascend, ↓ to descend.
  - Raging Blast goes from 11 to 9 fight buttons, Tenkaichi 3 from 12 to 9 (the L1 that did nothing is gone).
  - Everything stays editable: the editor adds any swipe or one-tap button and sets what each direction, the tap and
    the hold do. Fight layouts saved by 0.3.0 are replaced by the new defaults once (menu layouts stay).
  - Tenkaichi 3 on a physical controller: with R3 held, ○ now picks the diamond's right slot (it was guard).

## 0.3.0 — 2026-11-15
First public release.

- **Universal APK.**
  - One APK for every ARM64 phone, with an Armv8.2 engine and an Armv8.0 engine (CPUs without LSE atomics, e.g.
    Snapdragon 665), picked at run time.
  - The recompiled game is encrypted with a key that comes from your own `default.xex`, and is unpacked on the first
    Play after you import your disc.
- **Updates.** The launcher looks for new versions on GitHub (More → About → Updates) and installs them over the old
  one, keeping the game, saves and settings.
- **Renderers.** Renut, the native Direct3D renderer, is the default; Xenia stays as an alternative.
  - Renut has a resolution choice from 360p to 4K, bilinear, FSR 1 and CAS filters, and bloom and shadow toggles.
  - The in-game menu changes all of them live.
- **Weak devices** start at 360p with bloom and shadows off: Adreno below 630, entry Mali (G51/G52/G57/G71/G72) and
  Armv8.0 CPUs. 120 FPS is hidden on 60 Hz screens.
- **Touch controls.**
  - Three fight schemes: Raging Blast, Modern and Tenkaichi 3.
  - Pro, Normal and Casual layouts, and an editor.
  - Switches automatically between the menu and fight layouts, also on the end-of-fight menu.
  - New default layouts: the shoulder actions sit in an arc around the four main buttons, and keep their shape on
    wide (20:9) and square (RG Cube) screens.
  - Controls → "How the controls work": every on-screen button of each scheme, numbered on a drawing.
- **Physical controller remap.** Controls → Physical controller → Remap buttons: a drawing of the pad, one profile for
  Raging Blast and one for Tenkaichi 3, swap A/B X/Y, defaults. It applies in fights only; menus keep the pad's own
  buttons, and the touch controls are never remapped.
- **Drivers.** No driver comes inside the APK any more. Download Turnip (Adreno) or PanVK (Mali) in the Drivers tab;
  Adreno 6xx phones such as the Mi A3 need a Turnip for Renut.
- **Launcher.** In Portuguese, English and Spanish, and fits square screens (RG Cube).
