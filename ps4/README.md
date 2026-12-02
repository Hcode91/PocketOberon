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
