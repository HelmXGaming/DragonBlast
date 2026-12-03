package org.rb2recomp.android;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where things live and which command-line settings the game starts with.
 *
 * Everything is under the app's external files folder (Android/data/&lt;package&gt;/files), which needs
 * no storage permission and is reachable over USB / adb:
 *
 *   game/    the extracted disc (contains default.xex), copied here by the user
 *   saves/   the game's user data
 *   cache/   shader and pipeline caches
 *   logs/    the game's log, the Vulkan probe report
 *   perf/    per-frame timing CSV
 *   args.txt optional, one setting per line (e.g. --vsync=false); overrides the defaults below
 */
public final class LaunchConfig {
    private LaunchConfig() {}

    static File root(Context context) {
        File dir = context.getExternalFilesDir(null);
        return dir != null ? dir : context.getFilesDir();
    }

    static File dir(Context context, String name) {
        File dir = new File(root(context), name);
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return dir;
    }

    static File gameDataRoot(Context context) {
        return new File(root(context), "game");
    }

    static boolean gameInstalled(Context context) {
        return new File(gameDataRoot(context), "default.xex").isFile();
    }

    // SDK-level settings proven on the Thor (Adreno 740) by the Project8Recomp port, which shares
    // this SDK tree and its patches. Its game-specific hooks (guest_*_wait, vertex unpack, the
    // display-mode / present-interval / frame-limiter hooks) do not apply to Raging Blast 2.
    private static final String[] PERFORMANCE = {
        "--gpu_cp_fastpath=true",
        "--primitive_processor_cache_min_indices=4096",
        "--gpu_sampler_set_reuse=true",
        "--gpu_texture_request_reuse=true",
        "--gpu_texture_last_view_cache=true",
        "--gpu_texture_descriptor_set_adjacent_reuse=true",
        "--timer_queue_blocking_wait=true",
        // Tiled-GPU settings: keep render passes open across uploads and texture loads.
        "--gpu_hoist_shared_memory_uploads=true",
        "--gpu_hoist_texture_loads=true",
        // Leaner translated pixel shaders: implicit-LOD sampling, texture sign / gamma / exponent
        // bias as pipeline-time constants.
        "--gpu_implicit_texture_lod=true",
        "--gpu_static_texture_signs=true",
        // Resolves of 8_8_8_8 / depth render targets in one compute pass.
        "--gpu_fused_resolve=true",
        // The game puts its music and voices on the 5.1 center channel; a 6-channel stream
        // handed to Android lost them on the Thor's speakers. Fold to stereo ourselves.
        "--kernel_wait_poll_backoff_us=100",
        "--android_thread_affinity=true",
        "--android_affinity_mode=5",
        // FIFO presentation only (frame generation pacing needs it).
        "--vulkan_allow_present_mode_mailbox=false",
        "--vulkan_allow_present_mode_immediate=false",
        "--vulkan_allow_present_mode_fifo_relaxed=false",
    };

    // Player options chosen in the launcher (SharedPreferences "options"); args.txt still wins.
    // Resolution / anti-aliasing were Project 8 display-mode hooks: kept for the launcher UI, not
    // applied to Raging Blast 2 yet.
    static final int[] RENDER_SCALES = {100, 85, 75, 60, 50};

    /**
     * Starting resolution until the player picks one: handhelds with a fan (AYN Thor / Odin, Retroid,
     * Ayaneo, Anbernic) render at 100 %; phones throttle hard when hot (a Galaxy S25 Ultra fell to
     * 18 fps at locked 30 once warm), so high-end Snapdragons (Adreno 7xx / 8xx) start at 85 % and
     * everything else at 75 %. FSR 1 scales the picture back up.
     */
    static int defaultRenderScale(Context context) {
        String maker = (android.os.Build.MANUFACTURER + " " + android.os.Build.BRAND).toLowerCase(java.util.Locale.US);
        for (String handheld : new String[] {"ayn", "retroid", "ayaneo", "anbernic", "odin"}) {
            if (maker.contains(handheld)) return 100;
        }
        int generation = adrenoGeneration(context);
        return generation >= 7 ? 85 : 75;
    }

    /** Renderer (launcher Graphics): the Renut by default, Xenia's emulated GPU for comparison. */
    static boolean renut(Context context) {
        return "renut".equals(context.getSharedPreferences("options", Context.MODE_PRIVATE).getString("renderer", "renut"));
    }

    /**
     * Weak phones (Adreno below 630, an entry Mali (G51/G52/G57, the old G71/G72), or an Armv8.0 CPU without LSE
     * atomics such as the Snapdragon 665 of the Mi A3): they start at 360p with the bloom and the characters' shadows
     * off until the player picks otherwise. Renut, CPU vs CPU fight: Mi A3 55-59 FPS cold at 360p, 44 at 480p, 26 at
     * 720p, ~40 once warm; RG Cube (Mali-G57 MC4) 53 at 360p Light, 45 at 480p, 40 at 720p.
     */
    public static boolean weakDevice(Context context) {
        String gpu = gpuName(context);
        Matcher m = Pattern.compile("Adreno \\(TM\\) (\\d{3})").matcher(gpu);
        if (m.find() && Integer.parseInt(m.group(1)) < 630) return true;
        if (Pattern.compile("Mali-G(5\\d|7[12])\\b").matcher(gpu).find()) return true;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/cpuinfo"))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith("Features")) return !line.contains(" atomics");
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** Whether the display has a mode of 100 Hz or more: the 120 FPS (frame generation) option needs one. */
    public static boolean highRefreshDisplay(Context context) {
        try {
            android.view.Display d = ((android.hardware.display.DisplayManager)
                    context.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(android.view.Display.DEFAULT_DISPLAY);
            for (android.view.Display.Mode mode : d.getSupportedModes()) {
                if (mode.getRefreshRate() >= 100f) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** The starting render height (Settings.kt's default too): 360p on weak phones, the game's 720p elsewhere. */
    public static int defaultRenderHeight(Context context) {
        return weakDevice(context) ? 360 : 720;
    }

    /** Render height chosen in the launcher (Settings.kt render_height); older saves kept a percent of 720p. */
    static int renderHeight(Context context) {
        android.content.SharedPreferences p = context.getSharedPreferences("options", Context.MODE_PRIVATE);
        int h = p.getInt("render_height", 0);
        if (h <= 0) h = p.contains("render_scale") ? p.getInt("render_scale", 100) * 720 / 100 : defaultRenderHeight(context);
        int[] heights = renut(context) ? new int[] {360, 480, 540, 720, 1080, 1440, 2160} : new int[] {360, 480, 540, 720};
        int best = 720;
        for (int c : heights) {
            if (Math.abs(c - h) < Math.abs(best - h)) best = c;
        }
        return best;
    }

    /**
     * Raging Blast 2's effects the Renut leaves out (launcher Graphics, Effects): their pixel shaders' hashes for
     * swordman_renut_skip_ps (renut/0204, live). Bloom: the 320x180 blur and its sum onto the scene (the downsample's
     * shader also restores the scene, so it stays). Shadows: the characters' shadows laid on the scene.
     */
    public static String renutSkipList(boolean bloom, boolean shadows) {
        StringBuilder out = new StringBuilder();
        if (!bloom) out.append("4DC55DC2954A3B88,90C56B1D9F182A4E");
        if (!shadows) out.append(out.length() > 0 ? "," : "").append("F5C3A164E6D6FAB5");
        return out.toString();
    }

    /** "1920x1080" for a render height (16:9). */
    static String renderSizeOfHeight(int height) {
        return (height * 16 + 8) / 9 + "x" + height;
    }

    static int renderScale(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE).getInt("render_scale",
                defaultRenderScale(context));
    }

    // Frame rate modes: 0 = locked 30 shown at 60 with frame generation, 1 = locked 30,
    // 2 = 60 (the game's own rate; default), 3 = 60 + frame generation (120 shown on a 120 Hz screen).
    static final String[] FPS_MODES = {"30 + frame generation (60 shown)", "Locked 30", "60",
            "60 + frame generation (120 shown)"};

    static boolean sixty(int fpsMode) {
        return fpsMode == 2 || fpsMode == 3;
    }

    static boolean frameGeneration(int fpsMode) {
        return fpsMode == 0 || fpsMode == 3;
    }

    // Raging Blast 2 runs its game logic once per frame: capped at 30 the whole game plays at half
    // speed. Only the 60 modes are offered; older saved 30 fps choices become 60.
    static int fpsMode(Context context) {
        int mode = context.getSharedPreferences("options", Context.MODE_PRIVATE).getInt("fps_mode", 2);
        return sixty(mode) ? mode : 2;
    }

    static void setRenderScale(Context context, int scale) {
        context.getSharedPreferences("options", Context.MODE_PRIVATE).edit().putInt("render_scale", scale).apply();
    }

    // Upscaler from the internal resolution to the screen: bilinear, or AMD FSR 1 (EASU + RCAS).
    /** Scan-out filter: "bilinear", "fsr" (FSR 1) or "cas" (AMD CAS); older saves kept only the FSR switch. */
    static String upscaler(Context context) {
        android.content.SharedPreferences p = context.getSharedPreferences("options", Context.MODE_PRIVATE);
        String u = p.getString("upscaler", null);
        if ("bilinear".equals(u) || "fsr".equals(u) || "cas".equals(u)) return u;
        return p.getBoolean("fsr", false) ? "fsr" : "bilinear";
    }

    /** android_affinity_mode for 60 FPS: 1 with the Renut, 2 with Xenia (see buildArguments). */
    public static int affinityMode(Context context) {
        return renut(context) ? 1 : 2;
    }

    static boolean fsr(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE).getBoolean("fsr", false);
    }

    static void setFsr(Context context, boolean on) {
        context.getSharedPreferences("options", Context.MODE_PRIVATE).edit().putBoolean("fsr", on).apply();
    }

    static boolean msaa(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE).getBoolean("msaa", false);
    }

    static void setMsaa(Context context, boolean on) {
        context.getSharedPreferences("options", Context.MODE_PRIVATE).edit().putBoolean("msaa", on).apply();
    }

    // On-screen frame rate in the top right corner.
    static boolean showFps(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE).getBoolean("show_fps", false);
    }

    static void setShowFps(Context context, boolean on) {
        context.getSharedPreferences("options", Context.MODE_PRIVATE).edit().putBoolean("show_fps", on).apply();
    }

    static void setFpsMode(Context context, int mode) {
        context.getSharedPreferences("options", Context.MODE_PRIVATE).edit().putInt("fps_mode", mode).apply();
    }

    /** Internal resolution label at a scale (the game renders 1280x720). */
    static String renderSize(int scale) {
        return renderSize(scale, true);
    }

    static String renderSize(int scale, boolean msaa) {
        // Same rounding as src/rb2_resolution.h (multiples of 16).
        int s = Math.min(100, scale);
        int w = Math.max(640, (1280 * s / 100 + 8) & ~15);
        int h = Math.max(360, (720 * s / 100 + 8) & ~15);
        return w + "x" + h;
    }

    /** Name part of "--name=value", used to let args.txt replace a default instead of repeating it. */
    private static String optionName(String arg) {
        int eq = arg.indexOf('=');
        return eq < 0 ? arg : arg.substring(0, eq);
    }

    private static final Pattern ADRENO = Pattern.compile("Adreno \\(TM\\) (\\d)\\d\\d");

    /** The Vulkan GPU name ("Adreno (TM) 740"), probed once and remembered. */
    static String gpuName(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("device", Context.MODE_PRIVATE);
        String name = prefs.getString("gpu_name", null);
        if (name == null) {
            name = "";
            try {
                Matcher m = Pattern.compile("== Device 0: (.+) ==").matcher(VulkanProbe.run());
                if (m.find()) name = m.group(1).trim();
            } catch (Throwable ignored) {
            }
            prefs.edit().putString("gpu_name", name).apply();
        }
        return name;
    }

    /** 6, 7, 8 ... for an Adreno 6xx / 7xx / 8xx, 0 for any other GPU. */
    static int adrenoGeneration(Context context) {
        Matcher m = ADRENO.matcher(gpuName(context));
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    // Graphics driver (SharedPreferences "options" gpu_driver). Automatic picks per GPU: the bundled
    // Turnip on Adreno 6xx / 7xx, AUTO_8XX on Adreno 8xx, and the phone's own driver on everything
    // else (Mali, PowerVR, Xclipse, older Adreno). Before using a custom driver the game checks that
    // it finds the GPU, and falls back to the phone's driver when it does not (custom_driver.cpp).
    static final int DRIVER_AUTO = 0, DRIVER_SYSTEM = 1, DRIVER_TURNIP = 2, DRIVER_TURNIP8 = 3, DRIVER_CUSTOM = 4;
    static final String[] DRIVER_NAMES = {"Automatic", "Phone's own", "Turnip (Adreno 6xx/7xx)",
            "Turnip 8xx (experimental)", "Custom"};
    // Folder under assets/drivers/ (tools/android/fetch_turnip.sh) and the library inside it.
    // Turnip 6xx/7xx falls back to the newer a8xx build (Mesa main) on Adreno 7xx variants R8 does not
    // know; the game uses the first folder whose driver finds the GPU (custom_driver.cpp).
    // "custom" = a driver zip the player imported (DriverImport).
    private static final String[] DRIVER_FOLDERS = {null, null, "turnip,turnip8", "turnip8", "custom"};
    private static final String[] DRIVER_LIBS = {null, null, "vulkan.ad07xx.so", "libvulkan_freedreno.so", null};
    // The a8xx build draws with page faults through GMEM on the Adreno 830; sysmem rendering is clean.
    private static final String[] DRIVER_ENV = {null, null, null, "TU_DEBUG=sysmem", null};
    // The stock driver on the Adreno 830 (Galaxy S25 Ultra) draws the same blue haze / flicker as
    // the Thor's stock driver; the a8xx Turnip renders correctly.
    static final int AUTO_8XX = DRIVER_TURNIP8;

    static int driverChoice(Context context) {
        int c = context.getSharedPreferences("options", Context.MODE_PRIVATE).getInt("gpu_driver", DRIVER_AUTO);
        return c >= 0 && c < DRIVER_NAMES.length ? c : DRIVER_AUTO;
    }

    /** Choosing a driver again also forgets that it failed to start before. */
    static void setDriverChoice(Context context, int choice) {
        context.getSharedPreferences("options", Context.MODE_PRIVATE).edit().putInt("gpu_driver", choice).apply();
        String folder = DRIVER_FOLDERS[choice == DRIVER_AUTO ? autoDriver(context) : choice];
        if (folder != null) {
            for (String f : folder.split(",")) {
                //noinspection ResultOfMethodCallIgnored
                new File(context.getFilesDir(), "drivers/.failed_" + f).delete();
            }
        }
    }

    static int autoDriver(Context context) {
        int generation = adrenoGeneration(context);
        if ((generation == 6 || generation == 7) && bundled(context, "turnip")) return DRIVER_TURNIP;
        if (generation == 8 && bundled(context, "turnip8")) return AUTO_8XX;
        return DRIVER_SYSTEM;
    }

    /** Driver folder shipped in this APK (assets/drivers; release APKs carry none: tools/android/fetch_turnip.sh). */
    static boolean bundled(Context context, String folder) {
        try {
            String[] files = context.getAssets().list("drivers/" + folder);
            return files != null && files.length > 0;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    static int effectiveDriver(Context context) {
        int choice = driverChoice(context);
        return choice == DRIVER_AUTO ? autoDriver(context) : choice;
    }

    static String driverLabel(Context context) {
        int choice = driverChoice(context);
        if (choice == DRIVER_CUSTOM) {
            return "Custom: " + customDriverName(context) + (hasCustomDriver(context) ? "" : " (missing)");
        }
        return choice == DRIVER_AUTO ? "Automatic (" + DRIVER_NAMES[autoDriver(context)] + ")" : DRIVER_NAMES[choice];
    }

    /** Next choice for the launcher button; Custom only once a driver has been imported. */
    static int nextDriverChoice(Context context) {
        int next = (driverChoice(context) + 1) % DRIVER_NAMES.length;
        if (next == DRIVER_CUSTOM && !hasCustomDriver(context)) next = DRIVER_AUTO;
        return next;
    }

    static String customDriverName(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE).getString("custom_driver_name", "none");
    }

    private static String customDriverLib(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE).getString("custom_driver_lib", "");
    }

    static boolean hasCustomDriver(Context context) {
        String lib = customDriverLib(context);
        return !lib.isEmpty() && new File(context.getFilesDir(), "drivers/custom/" + lib).isFile();
    }

    /** What the last launch actually ran on, as written by the game (custom_driver.cpp). */
    static String lastDriver(Context context) {
        File f = new File(context.getFilesDir(), "drivers/last_driver.txt");
        try (BufferedReader reader = new BufferedReader(new FileReader(f))) {
            String line = reader.readLine();
            return line != null ? line.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static void addDriverArguments(Context context, List<String> args) {
        int driver = effectiveDriver(context);
        if (DRIVER_FOLDERS[driver] == null) return;
        args.add("--android_vulkan_driver=" + DRIVER_FOLDERS[driver]);
        args.add("--android_vulkan_driver_lib=" + (driver == DRIVER_CUSTOM ? customDriverLib(context) : DRIVER_LIBS[driver]));
        if (DRIVER_ENV[driver] != null) args.add("--android_vulkan_driver_env=" + DRIVER_ENV[driver]);
    }

    /** Xbox 360 system language ID (XLanguage enum) from the launcher setting ("auto" follows the device locale). */
    static int gameLanguageId(Context context) {
        String key = context.getSharedPreferences("options", Context.MODE_PRIVATE).getString("game_language", "auto");
        if ("auto".equals(key)) {
            key = java.util.Locale.getDefault().getLanguage().toLowerCase(java.util.Locale.US);
        }
        switch (key) {
            case "ja": return 2;
            case "de": return 3;
            case "fr": return 4;
            case "es": return 5;
            case "it": return 6;
            default:   return 1;  // English (default for pt and unsupported locales on the USA disc)
        }
    }

    static String[] buildArguments(Context context) {
        File root = root(context);
        // The CLI parser rejects a repeated non-boolean option, so later sources replace earlier ones.
        Map<String, String> args = new LinkedHashMap<>();
        List<String> defaults = new ArrayList<>();
        defaults.add("--game_data_root=" + gameDataRoot(context));
        defaults.add("--user_data_root=" + dir(context, "saves"));
        defaults.add("--cache_root=" + dir(context, "cache"));
        defaults.add("--log_file=" + new File(dir(context, "logs"), "rb2.log"));
        defaults.add("--log_level=info");
        defaults.add("--log_flush_interval=2");
        defaults.add("--perf_log_csv=" + new File(dir(context, "perf"), "frames.csv"));
        defaults.add("--gpu_plugin=xenos");
        // Xenia path: the game's occlusion queries only on Adreno. The Mali-G57 driver crashes in vkCmdEndQuery
        // (Zandatsu, RG Cube); elsewhere the game gets the fixed sample count (everything "visible").
        defaults.add("--occlusion_query_enable=" + gpuName(context).contains("Adreno"));
        defaults.add("--mnk_mode=true");
        // Without this the window is not fullscreen: the system bars stay on screen and the picture
        // is letterboxed inside the remaining area.
        defaults.add("--fullscreen=true");
        // Adreno has no sparse binding; the framebuffer-object render target path is the portable one.
        defaults.add("--vulkan_sparse_shared_memory=false");
        defaults.add("--render_target_path_vulkan=fbo");
        // Mali and PowerVR GPUs have no geometry shaders and no wireframe fill: the SDK has
        // fallbacks for both (primitive expansion in the vertex shader, solid fill).
        defaults.add("--vulkan_require_geometry_shader=false");
        defaults.add("--vulkan_require_fill_mode_non_solid=false");
        addDriverArguments(context, defaults);
        for (String flag : PERFORMANCE) {
            defaults.add(flag);
        }
        // No busy-waiting before vblanks / the frame cap.
        defaults.add("--vblank_spin_us=0");
        defaults.add("--gpu_swap_cap_spin_us=0");
        defaults.add("--gpu_regmem_yield_window_us=300");
        defaults.add("--gpu_regmem_max_sleep_us=1000");
        // The guest 60 Hz vblank follows the display's own vsync (AChoreographer).
        defaults.add("--gpu_vblank_display_lock=true");
        defaults.add("--present_effect=" + upscaler(context));
        // Renderer (launcher Graphics): Xenia's emulated GPU, or the Renut (android/native/src/renut, cvar from its glue).
        final boolean renut = renut(context);
        defaults.add("--swordman_renderer=" + (renut ? "renut" : "xenos"));
        // Budokai Tenkaichi 3 controls in fights (android/native/src/bt3_controls.cpp), touch and physical pads.
        final String scheme = context.getSharedPreferences("options", Context.MODE_PRIVATE).getString("control_scheme", "rb2");
        defaults.add("--rb2_bt3_controls=" + "bt3".equals(scheme));
        // The physical controller's button remap of that scheme, in fights (android/native/src/pad_remap.cpp).
        defaults.addAll(com.dfdx047.dragonblast.controls.PadRemap.launchArgs(context, scheme));
        // 16:9 with side bars, or stretched over the whole (wider) screen; the game menu changes it live.
        final boolean stretch = "stretch".equals(
                context.getSharedPreferences("options", Context.MODE_PRIVATE).getString("aspect", "16:9"));
        defaults.add("--present_letterbox=" + !stretch);
        // The Renut's scan-out has its own (renut_engine/gpu/backend/present.cpp FitFrame).
        if (renut) {
            defaults.add("--swordman_aspect=" + (stretch ? "stretch" : "original"));
            // Host mip levels of a resolve only when a draw reads it smaller (the bloom): RB2 copies its scene three
            // times a frame to restore it, read at full size; making their levels cost 3.5 ms a frame at 1080p on a
            // Mali-G615, lazily 1 ms.
            defaults.add("--swordman_renut_resolve_mips_lazy=true");
            // "120 FPS": the Renut's own frame generation (renut/0025, glue cvar), not the emulated GPU's.
            defaults.add("--dbz3_frame_interpolation=" + frameGeneration(fpsMode(context)));
            android.content.SharedPreferences o = context.getSharedPreferences("options", Context.MODE_PRIVATE);
            boolean fx = !weakDevice(context);
            String skip = renutSkipList(o.getBoolean("fx_bloom", fx), o.getBoolean("fx_shadows", fx));
            if (!skip.isEmpty()) defaults.add("--swordman_renut_skip_ps=" + skip);
        }
        // Internal resolution; the presenter scales it to the screen. The Renut draws at a height (360p to 4K, its
        // glue's sa2_render_height_handheld) over the game's own 1280x720; Xenia at a percent of 720p
        // (src/rb2_resolution.h, 50-100).
        int height = renderHeight(context);
        if (renut) {
            defaults.add("--rb2_render_scale=100");
            defaults.add("--sa2_render_height_handheld=" + height);
        } else {
            defaults.add("--rb2_render_scale=" + Math.max(50, Math.min(100, height * 100 / 720)));
        }
        android.content.SharedPreferences opts = context.getSharedPreferences("options", Context.MODE_PRIVATE);
        // Dragon Blast launcher options. The game puts its music and voices on the 5.1 center
        // channel; folding to stereo ourselves keeps them on phone speakers.
        defaults.add("--audio_force_stereo=" + opts.getBoolean("audio_stereo", true));
        defaults.add("--user_language=" + gameLanguageId(context));
        // Mods (launcher Mods tab): the enabled replacement mods, laid over the game files in memory by the engine.
        File modsActive = new File(new File(root, "mods"), "active.txt");
        if (opts.getBoolean("mods_enabled", true) && modsActive.isFile() && modsActive.length() > 0) {
            defaults.add("--mods_overlay_list=" + modsActive);
        }
        if (opts.getBoolean("verbose_log", false)) {
            defaults.add("--log_level=debug");
        }
        if (showFps(context) || opts.getBoolean("gpu_stats", false)) {
            defaults.add("--show_debug_overlay=true");
        }
        // The in-game menu switches frame generation and the frame rate while the game runs, so the
        // generator always exists and presentation stays FIFO.
        defaults.add("--gpu_frame_generation_available=true");
        int fpsMode = fpsMode(context);
        defaults.add("--gpu_frame_generation=" + frameGeneration(fpsMode));
        if (sixty(fpsMode)) {
            defaults.add("--gpu_swap_fps_cap=60");
            // Xenia: the GPU command processor alone on the prime core. The Renut has no command processor: mode 1,
            // every hot thread on any performance core (Mi A3, Snapdragon 665: 30 FPS in mode 2, 55-59 in mode 1,
            // 53-57 in mode 7; the game's main thread waits on its worker threads).
            defaults.add("--android_affinity_mode=" + affinityMode(context));
            if (!frameGeneration(fpsMode)) {
                // A frame still being emulated at a vblank holds that vblank until it is ready.
                defaults.add("--gpu_vblank_hold_us=15000");
            }
        } else {
            defaults.add("--gpu_swap_fps_cap=30");
            defaults.add("--rb2_vsync_hz=30");
        }
        for (String arg : defaults) {
            args.put(optionName(arg), arg);
        }
        // Launcher "extra launch options" (Debug tab), one per line; args.txt still wins.
        for (String line : opts.getString("extra_args", "").split("\n")) {
            line = line.trim();
            if (line.startsWith("--")) {
                args.put(optionName(line), line);
            }
        }

        File override = new File(root, "args.txt");
        if (override.isFile()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(override))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.startsWith("#")) {
                        args.put(optionName(line), line);
                    }
                }
            } catch (Exception e) {
                android.util.Log.w("rb2", "could not read args.txt", e);
            }
        }
        return args.values().toArray(new String[0]);
    }
}
