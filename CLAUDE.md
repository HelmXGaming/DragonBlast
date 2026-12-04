# Dragon Blast — instruções para o Claude Code

Port de **Dragon Ball: Raging Blast 2** (Xbox 360, título 4E4D0826, disco USA Rev 1) para Android por recompilação
estática (ReXGlue SDK). Fork de [moddedrounds/RB2-Android](https://github.com/moddedrounds/RB2-Android) (remoto
`upstream`), que por sua vez vem de [WistfulHopes/RB2](https://github.com/WistfulHopes/RB2). Branch de trabalho:
`dragonblast`. Método e documentação de GPU: `~/Optxbox` (roteiro em `docs/pt-BR/ROTEIRO.md`). Port irmão mais
próximo (mesmo SDK, Renut, launcher): `~/AndroidStudioProjects/Dragon-Burst`.

## Como falar com o desenvolvedor
- Responder em português do Brasil. Mensagens de commit em inglês, curtas.
- Fazer, medir, mostrar. Só parar para decisões que mudam o jogo ou a release.

## Aparelhos (adb)
| Aparelho | Serial | GPU | Uso |
|---|---|---|---|
| Poco X6 Pro | `4LPF6HMFEYPZCEJB` | Mali-G615 MC6 (Dimensity 8300) | aparelho de teste deste projeto (2026-11-13) |
| Xiaomi Mi A3 | `37b2869d7607` (USB) | Adreno 610 (Snapdragon 665, Armv8.0) | aparelho fraco de teste (2026-11-14); Renut só com Turnip |
| Anbernic RG Cube | `192.168.1.184:5555` | Mali-G57 (Unisoc T820), tela 720×720 | liberado 2026-11-15; nunca mudar o modo de energia/desempenho |
| AYN Odin 2 Mini | `192.168.1.206:5555` | Adreno 740, tela 1920×1080 | liberado 2026-11-15 para testes de tela/controles; não mudar o modo de energia |

- Sempre `adb -s <serial>`. Outros aparelhos só com pedido do desenvolvedor.
- Antes de cada toque ou captura, conferir que o Dragon Blast está em primeiro plano (`build/lab/guard.sh`): o
  desenvolvedor usa os aparelhos ao mesmo tempo.
- O Poco não tem cooler e esquenta: medições longas com cuidado.
- Pasta do app no aparelho: `/sdcard/Android/data/com.dfdx047.dragonblast/files` (jogo em `game/`, `logs/`, `cache/`).
- Arquivos de teste que pusermos no aparelho são apagados no fim do teste.

## Estrutura
- `android/` — projeto Gradle (AGP 8.13, Kotlin 2.2, Compose). Launcher em
  `app/src/main/java/com/dfdx047/dragonblast/` (Início, Gráficos, Controles, Drivers, Depuração, Sobre). Shell do jogo
  (SDL GameActivity, menu in-game) em `org/rb2recomp/android/` (pacote antigo mantido por causa dos nomes JNI).
- As configurações ficam em SharedPreferences `options`; as chaves do RB2-Android (`render_scale`, `fsr`, `fps_mode`,
  `show_fps`, `gpu_driver`, `custom_driver_*`) são lidas pelo `LaunchConfig.java` no arranque do jogo.
- Textos: `python3 tools/launcher/gen_strings.py android/app/src/main/res` gera `values/strings.xml`. **Só inglês** (decisão do
  desenvolvedor, 2026-12-03): sem `values-pt`/`values-es`, sem seletor de idioma do app; o idioma do jogo (Sobre) continua. Ícone: `python3 tools/launcher/icon_gen.py .` (fontes SVG em `docs/art/`).
- Tudo o que um teste gera fica em `build/` (ignorado): `build/shots`, `build/apk`, `build/tmp`.
- Controles na tela: `controls/ControlModel.kt` (layouts dos três esquemas, ajudantes, store em `files/controls`),
  `game/TouchControlsView.kt` (desenho e toque), `game/HelperEngine.kt` (60 Hz → `org/libsdl/app/DragonBlastPad.java`,
  controle SDL virtual VID 0x1209 / PID 0xDB01), `game/TouchOverlay.kt` (liga tudo no `GameActivity`),
  `controls/ControlsEditorActivity.kt`. No build só-launcher essas três peças do SDL ficam de fora.
  - Mods (aba Mods, em Mais): `data/Mods.kt` (`ModStore`: importa .zip/.rb2mod em `files/mods/<id>/content`, metadados
    `dragonblast_mod.json`, liga/desliga, `files/mods/active.txt` = pastas de overlay ligadas, a mais nova primeiro),
    `ui/screens/ModsScreen.kt`, `LaunchConfig` passa `--mods_overlay_list=` (chave `mods_enabled`). Patch 0049 do SDK
    (`HostPathDevice::ApplyOverlay`): cada arquivo do overlay substitui na árvore em memória o arquivo do jogo de mesmo
    caminho relativo (sem diferenciar maiúsculas); o jogo em disco não muda. Teste JVM: `ModStoreTest`
    (`RB2MOD_SAMPLE=<.rb2mod>` liga o teste com o pacote real). Patch 0050 do SDK (`afs_patch.cpp`, `PatchedAfsFile`):
    arquivo `afs/<nome do .afs>/<índice>.bin` no overlay substitui a **entrada** `<índice>` do pacote: os bytes novos
    vão depois do fim do arquivo real e a tabela (offset/tamanho a partir do byte 8) é reescrita só na leitura; o .afs
    em disco não muda. O jogo acha os assets só pelo índice (a tabela de nomes do AFS é "battl" em tudo). Os índices
    saem dos nomes dentro de cada entrada (STPZ/0DCS → STPK): `tools/mods/afs_index.py <afs> [texto]`; empacotar um
    mod: `tools/mods/make_afs_mod.py`. Ex.: Vegeta (ID 71, "vegeta_6"): modelo 5118–5122, moveset 4342, ataques
    2982–3023 no `st_pack_battle_character_pt_x360.afs`. Verificado no PC com um teste de leituras aleatórias contra um
    arquivo de referência independente (20 mil leituras, bordas incluídas); **ainda não testado no jogo/aparelho**
    (não se sabe se o carregador aceita um STPK cru no lugar de STPZ). Mods `.rb2mod` (personagem novo por ID, do Mod Manager do
    port de PC) são guardados e listados, mas sem carregador de personagem não podem ser ligados.
  - Posições: frações de uma tela 16:9 levadas à tela real por `ScreenMap` (cada lado guarda a distância da sua
    borda); layouts salvos com `version` 1 continuam lineares. Guia dos controles: `controls/ControlsGuideActivity.kt`.
  - Controle físico: `controls/PadRemap.kt` + `PadRemapActivity.kt` (perfis `rb2` / `bt3` em
    `files/controls/pad_remap.json`) → cvars `rb2_pad_remap` / `rb2_pad_remap_off` → `android/native/src/pad_remap.cpp`
    (patch 0047 do SDK: filtro por aparelho, o toque é sintético e fica de fora). Só com `rb2_fight_state() == 1`.
  - `game_state_jni.cpp`: cena `0x8264C228`, pausa `[0x8264C230] − 0x47C`, fim de luta `0x82614B0C` (0 depois de ter
    sido ≠ 0 na mesma luta).

## Build
- Só a launcher (sem o SDK ao lado do repositório o build entra sozinho nesse modo):
  `cd android && ./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
- Jogo completo (tudo dentro de `build/`, com `TMPDIR=build/tmp`):
  1. `tools/android/prepare_sdk.sh` → `build/rexglue-sdk-android` (v0.10.0 + base de terceiros + patches 0001–0051).
     Precisa do `spirv-cross`: sem pacote no sistema, ele foi compilado em `build/third_party/spirv-cross-build`
     (tag vulkan-sdk-1.4.304.0) e o script o encontra sozinho.
  2. `tools/android/build_host_cli.sh` (recompilador `rexglue` para o PC).
  3. Disco extraído em `build/game` (`python3 tools/android/xdvdfs.py <iso> build/game`);
     `tools/android/codegen.sh build/game` → `android/codegen/`. O codegen só usa o `default.xex`: depois dele o
     resto do disco (5,3 GB) pode sair do PC; no Poco ele fica em `files/game`.
  4. Renut (opcional; sem ele o build fica só com o Xenia): `tools/android/setup_renut.sh` (`build/mgr-nx-deko` +
     `patches/renut`); `python3 tools/android/xdvdfs.py <iso> build/game default.xex
     data/X360/st_pack_boot_pt_x360.afs data/X360/st_pack_battle_map_pt_x360.afs`; `tools/renut/shaders.sh`
     (DXC e XenosRecomp em `build/renut/host`, shaders em `build/renut/out`). Mudança no Renut = patch novo em
     `patches/renut` (o CMake recusa a árvore com alterações à mão).
  5. `tools/android/build_native.sh` (Armv8.2) e `THPS_MARCH=armv8-a tools/android/build_native.sh` (Armv8.0, libs
     com sufixo `_v80`), depois `tools/android/build_apk.sh`: sem `JNILIBS` ele monta o **APK universal** com os dois
     conjuntos (`android/native-build/universal`). NDK 28.2; sem o CMake 3.31.6 do SDK usa o do sistema.
  6. `python3 tools/check_clean.py` tem de dar `CLEAN` antes de publicar (APK, repositório e histórico).
  - libgame cifrado: `build_native.sh` tira os símbolos e empacota `libgame.so` em `assets/libgame{,_v80}.zdat`
    (AES-256-GCM, chave = SHA-256 da imagem PE do `default.xex`; `tools/android/pack_libgame.py`). No aparelho o
    launcher decifra no primeiro Jogar (`GameLib.kt`, `CpuSet.kt`; `libxeximage.so`). Teste do motor v8.0 num
    aparelho v8.2: arquivo vazio `files/force_armv80`.
  - Release: chave `android/dragonblast-release.jks` + `android/keystore.properties` (fora do git, backup com o
    desenvolvedor); `android/version.properties` (subir versionCode e versionName a cada release). Asset da release
    com nome fixo `DragonBlast.apk` e tag `vX.Y.Z`: o atualizador (`data/Updater.kt`) lê `releases/latest`.
  - O APK de release não leva Turnip (pedido do desenvolvedor, 2026-11-15); `tools/android/fetch_turnip.sh` só para
    builds pessoais. Guia público de build: `docs/BUILDING.md`.
  - `default.xex` suportado: 7 151 616 bytes, SHA-256 `d0291e64…e989c` (USA Rev 1).
- Instalar no Poco: `adb -s 4LPF6HMFEYPZCEJB install -r <apk>` ("Instalar via USB" ligado no HyperOS). No Mi A3
  (`37b2869d7607`) só o APK Armv8.0.

## Licença
- BSD-3-Clause do RB2 (`LICENSE`). Arquivos do jogo e código recompilado nunca no git, nem em claro num APK
  distribuído (só o libgame cifrado). Repositório público a partir da 0.3.0.
- O Renut (`patches/renut`, `android/native/src/renut`, `tools/renut`) é GPL-3.0 (`LICENSE-GPL-3.0`) e mantém os
  créditos (README). Os shaders traduzidos (`build/renut/out/shader_cache.cpp`) são dados do jogo: só dentro do libgame cifrado
  (Optxbox `RENUT_DBZ.md`).

## Estado
Ver `docs/ROADMAP.md`.
