// SPDX-License-Identifier: LGPL-2.1-only
// Based on Winlator's VortekRendererComponent (brunodev85/winlator, LGPL-2.1) as seeded into
// Bachata S4; adapted to PocketOberon's PS4 session.

package org.capyps5.emulator.ps4;

import androidx.annotation.Keep;

import org.bachatas4.xserver.renderer.GPUImage;
import org.bachatas4.xserver.renderer.Texture;
import org.bachatas4.xserver.xconnector.ConnectedClient;
import org.bachatas4.xserver.xconnector.ConnectionHandler;
import org.bachatas4.xserver.xconnector.RequestHandler;
import org.bachatas4.xserver.xconnector.UnixSocketConfig;
import org.bachatas4.xserver.xconnector.XConnectorEpoll;
import org.bachatas4.xserver.xconnector.XInputStream;
import org.bachatas4.xserver.xserver.Drawable;
import org.bachatas4.xserver.xserver.Window;
import org.bachatas4.xserver.xserver.XServer;

import java.io.IOException;

/**
 * Android end of Vortek: the game's Vulkan calls arrive over a Unix socket and are replayed on
 * the phone's Vulkan driver (the system one, or a custom Turnip loaded through adrenotools).
 * Presented frames land in the X window's AHardwareBuffer, which {@link XDisplayRenderer} draws.
 */
public class VortekRenderer implements ConnectionHandler, RequestHandler {
    private static final int REQUEST_CODE_CREATE_CONTEXT = 1;
    private static final int REQUEST_CODE_SEND_EXTRA_DATA = 2;
    public static final short IMAGE_CACHE_SIZE = 0;

    static {
        System.loadLibrary("vortekrenderer");
    }

    public static int vkMakeVersion(int major, int minor, int patch) {
        return (major << 22) | (minor << 12) | patch;
    }

    /** Read field by field from native code (vk_context.c); keep names and types. */
    @Keep
    public static class Options {
        public int vkMaxVersion = vkMakeVersion(1, 3, 128);
        public short maxDeviceMemory = 0;
        public short imageCacheSize = IMAGE_CACHE_SIZE;
        public byte resourceMemoryType = 0;
        public String[] exposedDeviceExtensions = null;
        /** Full path of a custom driver's .so, or null for the system driver. */
        public String libvulkanPath = null;
    }

    public interface FrameListener {
        void onWindowContentUpdated();
    }

    private final XServer xServer;
    private final UnixSocketConfig socketConfig;
    private final Options options;
    private XConnectorEpoll connector;
    private volatile FrameListener frameListener;
    private volatile GlThread glThread;

    /** Runs work on the GL thread (textures are GL objects). */
    public interface GlThread {
        void queue(Runnable task);
    }

    public VortekRenderer(XServer xServer, UnixSocketConfig socketConfig, Options options, String nativeLibraryDir) {
        this.xServer = xServer;
        this.socketConfig = socketConfig;
        this.options = options;
        initVulkanWrapper(nativeLibraryDir, options.libvulkanPath);
    }

    public void setFrameListener(FrameListener listener) {
        frameListener = listener;
    }

    public void setGlThread(GlThread thread) {
        glThread = thread;
    }

    public void start() {
        if (connector != null) return;
        connector = new XConnectorEpoll(socketConfig, this, this);
        connector.setInitialInputBufferCapacity(8);
        connector.setInitialOutputBufferCapacity(0);
        connector.start();
    }

    public void stop() {
        if (connector != null) {
            connector.destroy();
            connector = null;
        }
    }

    @Keep
    private int getWindowWidth(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        return window != null ? window.getWidth() : 0;
    }

    @Keep
    private int getWindowHeight(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        return window != null ? window.getHeight() : 0;
    }

    @Keep
    private long getWindowHardwareBuffer(int windowId, boolean useHALPixelFormatBGRA8888) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window == null) return 0;
        Drawable drawable = window.getContent();
        synchronized (drawable.renderLock) {
            Texture texture = drawable.getTexture();
            if (!(texture instanceof GPUImage)) {
                if (texture != null) {
                    GlThread thread = glThread;
                    if (thread != null) thread.queue(texture::destroy);
                }
                drawable.setTexture(new GPUImage(drawable, false, useHALPixelFormatBGRA8888));
            }
            return ((GPUImage)drawable.getTexture()).getHardwareBufferPtr();
        }
    }

    @Keep
    private void updateWindowContent(int windowId) {
        Window window = xServer.windowManager.getWindow(windowId);
        if (window != null) {
            Drawable drawable = window.getContent();
            synchronized (drawable.renderLock) {
                drawable.forceUpdate();
            }
        }
        FrameListener listener = frameListener;
        if (listener != null) listener.onWindowContentUpdated();
    }

    @Override
    public void handleConnectionShutdown(ConnectedClient client) {
        Object tag = client.getTag();
        if (tag != null) destroyVkContext((long)tag);
    }

    @Override
    public void handleNewConnection(ConnectedClient client) {}

    @Override
    public boolean handleRequest(ConnectedClient client) throws IOException {
        XInputStream inputStream = client.getInputStream();
        if (inputStream.available() < 8) return false;
        int requestCode = inputStream.readInt();
        int requestLength = inputStream.readInt();

        if (requestCode == REQUEST_CODE_CREATE_CONTEXT) {
            long contextPtr = createVkContext(client.fd, options);
            if (contextPtr > 0) {
                client.setTag(contextPtr);
            }
            else connector.killConnection(client);
        }
        else if (requestCode > Short.MAX_VALUE && (requestCode >> 16) == REQUEST_CODE_SEND_EXTRA_DATA) {
            int requestId = requestCode & 0xffff;
            Object tag = client.getTag();
            if (tag == null) throw new IOException("Extra data before a Vulkan context.");
            boolean success = handleExtraDataRequest((long)tag, requestId, requestLength);
            if (!success) throw new IOException("Failed to handle extra data request.");
        }

        return true;
    }

    private native long createVkContext(int clientFd, Options options);

    private native void destroyVkContext(long contextPtr);

    private native void initVulkanWrapper(String nativeLibraryDir, String libvulkanPath);

    private native boolean handleExtraDataRequest(long contextPtr, int requestCode, int requestLength);
}
