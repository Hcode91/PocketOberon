# Vortek renderer server source (bachata-server branch)

Orphan branch holding only the Vortek Vulkan-transport **server** tree, re-homed so Bachata S4
no longer needs the winlator-app repository for builds.

## Provenance

- Byte-exact copy of https://github.com/JICA98/winlator-app.git at
  72ec347c9ced676e206fbc3762b9d567852cb3e3, path `app/src/main/cpp/vortekrenderer`
  (flattened to this branch's root).
- Protocol headers (`include/request_codes.h`, `include/vortek_serializer.h`) must remain
  byte-identical to the pinned vortek-client revision; verified by
  `runtime/scripts/vendor-vortek.sh` in Bachata S4.
- License: LGPL-2.1 (same origin tree as the Winlator/Vortek components).
