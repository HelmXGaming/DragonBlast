// Raging Blast 2 game hooks (one translation unit includes this: the app registration file).
//
// From WistfulHopes/RB2 src/hooks.cpp, ported to the SDK 0.10 hook API. The CRT replacements
// (memcpy/memset/strings, heap, file I/O) moved to the manifest's [entrypoint.rexcrt] table; the
// printf-family hooks were dropped (they passed guest va_lists to the host CRT).

#pragma once

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <thread>

#include <rex/cvar.h>
#include <rex/hook.h>

REXCVAR_DEFINE_BOOL(rb2_vsync_timer, true, "RB2",
                    "Replace SpGameServer::_vsyncWait with a sleep to the next 1/rb2_vsync_hz "
                    "boundary (the original project's frame-rate fix); false = the game's own wait");
REXCVAR_DEFINE_UINT32(rb2_vsync_hz, 60, "RB2", "Tick rate of the replaced vsync wait");
REXCVAR_DEFINE_BOOL(rb2_renut_skip_vsync_timer, true, "RB2",
                    "Renut: skip the rb2_vsync_timer sleep (Renut paces Swap itself; avoids double pacing)")
    .lifecycle(rex::cvar::Lifecycle::kHotReload);
REXCVAR_DEFINE_UINT32(rb2_yield_backoff_us, 50, "RB2",
                      "Backoff sleep in microseconds when a guest thread spins in NtYieldExecution "
                      "(0 = raw sched_yield; reduces CPU usage and heat on Android)")
    .range(0, 1000)
    .lifecycle(rex::cvar::Lifecycle::kHotReload);
REXCVAR_DEFINE_BOOL(rb2_yield_stats, false, "RB2",
                    "Log NtYieldExecution spin-wait counts every 5 s (diagnostic)")
    .lifecycle(rex::cvar::Lifecycle::kHotReload);

REXCVAR_DEFINE_BOOL(rb2_trace_loads, false, "RB2",
                    "Log the middleware's asynchronous file loads (path, destination, status)");

extern "C" REX_FUNC(__imp__sub_8249B680);
extern "C" REX_FUNC(__imp__sub_823F08D0);
extern "C" REX_FUNC(__imp__sub_82469320);
extern "C" REX_FUNC(__imp__sub_82469150);

// Boot loader: sub_823E24F0 starts an asynchronous load (sub_82469320(loader, path, 0, dest)) and
// polls sub_82469150(loader) until it is not 2 (busy); 4 = error, which makes the game's init fail.
REX_HOOK_RAW(sub_82469320) {
  REX_FUNC_PROLOGUE();
  if (REXCVAR_GET(rb2_trace_loads)) {
    const char* path = ctx.r4.u32 ? reinterpret_cast<const char*>(base + ctx.r4.u32) : "(null)";
    REXLOG_INFO("rb2 load: loader={:08X} path='{}' r5={:08X} r6={:08X}", ctx.r3.u32, path,
                ctx.r5.u32, ctx.r6.u32);
  }
  __imp__sub_82469320(ctx, base);
}

REX_HOOK_RAW(sub_82469150) {
  REX_FUNC_PROLOGUE();
  const uint32_t loader = ctx.r3.u32;
  __imp__sub_82469150(ctx, base);
  if (REXCVAR_GET(rb2_trace_loads)) {
    static thread_local uint32_t last = 0xFFFFFFFFu;
    if (ctx.r3.u32 != last) {
      REXLOG_INFO("rb2 load: loader={:08X} status {}", loader, ctx.r3.u32);
      last = ctx.r3.u32;
    }
  }
}

#if defined(__ANDROID__)
// android/native/src/android_main.cpp: blocks while the app is in the background.
extern "C" void rex_wait_while_in_background();
#endif

#if defined(DB_RENUT)
#include "renut_engine/gpu/banjo_renut_select.h"
#endif

// SpGameServer::_vsyncWait
REX_HOOK_RAW(sub_8249B680) {
  REX_FUNC_PROLOGUE();
#if defined(__ANDROID__)
  rex_wait_while_in_background();
#endif
#if defined(DB_RENUT)
  // Renut paces Swap on its own VBlank/display_sync grid (sa2_renut_pacing.cpp); sleeping to an
  // independent steady_clock boundary here causes double pacing and drops ~5% of frames.
  if (banjo::renut_gpu::Active() && REXCVAR_GET(rb2_renut_skip_vsync_timer)) {
    return;
  }
#endif
  if (!REXCVAR_GET(rb2_vsync_timer)) {
    __imp__sub_8249B680(ctx, base);
    return;
  }
  const uint32_t hz = REXCVAR_GET(rb2_vsync_hz) ? REXCVAR_GET(rb2_vsync_hz) : 60;
  const auto interval = std::chrono::nanoseconds(1000000000LL / hz);
  const auto now = std::chrono::steady_clock::now();
  std::this_thread::sleep_until(now + (interval - now.time_since_epoch() % interval));
}

// Guest NtYieldExecution wrapper (sub_823F08D0): RB2 uses tight spin-wait loops around this call
// in its job system, command-buffer sync, and Present VBlank wait. On Android, sched_yield() on an
// uncontended big core returns in ~1 us, pinning 3+ cores at 80-100% and raising temperature.
// After a few consecutive yields within 150 us, back off with a short sleep so waiting threads
// actually idle without hurting frame pacing.
REX_HOOK_RAW(sub_823F08D0) {
  REX_FUNC_PROLOGUE();
  const uint32_t backoff_us = REXCVAR_GET(rb2_yield_backoff_us);
  if (backoff_us == 0) {
    __imp__sub_823F08D0(ctx, base);
    return;
  }
  using clock = std::chrono::steady_clock;
  thread_local clock::time_point last_yield{};
  thread_local uint32_t spin_streak = 0;
  const auto now = clock::now();
  const auto dt_us = std::chrono::duration_cast<std::chrono::microseconds>(now - last_yield).count();
  if (dt_us >= 0 && dt_us <= 200) {
    ++spin_streak;
  } else {
    spin_streak = 0;
  }
  static std::atomic<uint64_t> total_yields{0}, slept_yields{0};
  total_yields.fetch_add(1, std::memory_order_relaxed);
  if (spin_streak >= 4) {
    // Progressive backoff: backoff_us -> 2x -> 4x (capped at 400 us) while spinning continuously.
    const uint32_t shift = spin_streak >= 32 ? 2u : (spin_streak >= 12 ? 1u : 0u);
    const uint32_t sleep_us = std::min<uint32_t>(backoff_us << shift, 400u);
    std::this_thread::sleep_for(std::chrono::microseconds(sleep_us));
    slept_yields.fetch_add(1, std::memory_order_relaxed);
  } else {
    __imp__sub_823F08D0(ctx, base);
  }
  last_yield = clock::now();
  if (REXCVAR_GET(rb2_yield_stats)) {
    static std::atomic<int64_t> last_log_ms{0};
    const int64_t now_ms = std::chrono::duration_cast<std::chrono::milliseconds>(last_yield.time_since_epoch()).count();
    int64_t prev = last_log_ms.load(std::memory_order_relaxed);
    if (now_ms - prev >= 5000 && last_log_ms.compare_exchange_strong(prev, now_ms, std::memory_order_relaxed)) {
      REXLOG_INFO("rb2 yield (5s): total={}, backed_off={}, backoff_us={}",
                  total_yields.exchange(0, std::memory_order_relaxed),
                  slept_yields.exchange(0, std::memory_order_relaxed), backoff_us);
    }
  }
}

// --- Middleware error trace (rb2_trace_cri) --------------------------------------------------
// The CRI ADX / file-system libraries report problems by passing message strings to a handful of
// error sinks (found by mapping the "E2005..."-style strings to their callees). With the cvar on,
// every distinct message is logged (first 20 times each).
REXCVAR_DEFINE_BOOL(rb2_trace_cri, false, "RB2",
                    "Log the CRI ADX / file-system middleware's error messages");

#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>

namespace rb2 {
inline const char* GuestStr(uint8_t* base, uint32_t addr) {
  if (addr < 0x40000000u || addr >= 0xA0000000u) return nullptr;
  const char* s = reinterpret_cast<const char*>(base + addr);
  for (int i = 0; i < 4; ++i)
    if (static_cast<unsigned char>(s[i]) < 0x20 || static_cast<unsigned char>(s[i]) > 0x7E)
      return nullptr;
  return s;
}
inline void TraceCri(const char* sink, uint8_t* base, uint32_t a, uint32_t b, uint32_t c) {
  const char* s[3] = {GuestStr(base, a), GuestStr(base, b), GuestStr(base, c)};
  if (!s[0] && !s[1] && !s[2]) return;
  std::string msg;
  for (auto* p : s) {
    if (!p) continue;
    if (!msg.empty()) msg += " | ";
    msg.append(p, strnlen(p, 200));
  }
  static std::mutex m;
  static std::unordered_map<std::string, uint32_t> seen;
  uint32_t n;
  {
    std::lock_guard<std::mutex> lock(m);
    n = ++seen[msg];
  }
  if (n <= 20) REXLOG_WARN("rb2 cri {} #{}: {}", sink, n, msg);
}
}  // namespace rb2

#define RB2_CRI_SINK(addr)                                                      \
  extern "C" REX_FUNC(__imp__sub_##addr);                                       \
  REX_HOOK_RAW(sub_##addr) {                                                    \
    REX_FUNC_PROLOGUE();                                                        \
    if (REXCVAR_GET(rb2_trace_cri))                                             \
      rb2::TraceCri(#addr, base, ctx.r3.u32, ctx.r4.u32, ctx.r5.u32);           \
    __imp__sub_##addr(ctx, base);                                               \
  }

RB2_CRI_SINK(8246B350)  // criErr notify (151 messages)
RB2_CRI_SINK(82472CD8)  // ADXERR 1-string
RB2_CRI_SINK(82472D60)  // ADXERR 2-string
RB2_CRI_SINK(82476BA8)
RB2_CRI_SINK(8247B9C0)
RB2_CRI_SINK(82479BE0)
RB2_CRI_SINK(8246FB98)  // SVM
RB2_CRI_SINK(824775F0)  // "IXAudio2SourceVoice_SubmitSourceBuffer failed" (message in r5)
RB2_CRI_SINK(82477640)
RB2_CRI_SINK(8246FAD8)
RB2_CRI_SINK(82479B48)

#include "rb2_resolution.h"
