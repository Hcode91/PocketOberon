/* PocketOberon: the Vortek server was written against Winlator's native library header. The
 * Bachata X server's header is the same apart from these two paths, which Winlator hardcodes. */
#ifndef WINLATOR_H
#define WINLATOR_H

#include "bachata_xserver.h"

/* Texture-decoder disk cache. PocketOberon passes imageCacheSize = 0, so nothing is written;
 * reads of a missing directory simply miss. */
#define APP_CACHE_DIR "/data/data/com.hcode91.pocketoberon/cache"
#define LIBVULKAN_PATH "/system/lib64/libvulkan.so"

#endif
