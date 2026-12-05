# PS4 mode

PocketOberon's PS4 mode runs the shadPS4 emulator core from the Bachata S4 project
(<https://github.com/zenithblue-oss/shadps4-arm64>, GPL-2.0-or-later) as a separate Linux
process on the phone:

- `CORE_REVISION` pins the core commit that `.github/workflows/build-ps4-runtime.yml` builds.
- `patches/*.patch` are applied to that checkout, in name order, before building.
- The workflow publishes `runtime.zip`, `manifest.json` and the glibc loader as the
  `ps4-runtime` release; the APK workflow bundles them.

On the Android side the game's X11 window is served by the Bachata X server
(`org.bachatas4.xserver`, LGPL-2.1, from <https://github.com/JICA98/bachata-xserver>), and its
Vulkan calls are forwarded to the phone's driver (or a Turnip driver) by the Vortek renderer
server (`android/app/src/main/cpp/vortek`, LGPL-2.1, from Winlator via
<https://github.com/JICA98/vortek>, branch `bachata-server`).

## Ahead-of-time translation

PS4 games are x86-64 code, and FEX normally translates it to ARM64 while the game runs. Patch
`0015-aot-code-caches.patch` lets the core do that translation once, ahead of time, using FEX's
code cache format:

- **Translate ahead of time** (a PS4 game's options in the library) starts the core with
  `POCKETOBERON_AOT_GENERATE=1`. It loads the game's modules (including the `.prx` files the game
  only loads later, such as Unity's `Il2CppUserAssemblies.prx`), translates every function listed
  in their unwind tables, writes the caches and exits.
- When playing, the core maps those caches and relocates each page of cached code the first time
  it runs. Anything the cache lacks is still translated just in time and recorded in a
  `codemap-*.bin` file, so the next **Translate ahead of time** covers it as well.
- Everything is made on the phone from the player's own game files and kept in the app's
  storage (`files/ps4/aot/<runtime version>/<title id>/`). A new core version starts from scratch.

`runtime/patches/fex-pocketoberon-aot.patch` (added by patch 0015) is a small FEXCore change that
reports how full the code buffer is, so the generator saves each cache file before FEX would
start a new buffer.
