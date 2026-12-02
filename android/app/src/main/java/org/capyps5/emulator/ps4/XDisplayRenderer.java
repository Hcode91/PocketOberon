// SPDX-FileCopyrightText: Copyright 2026 PocketOberon
// SPDX-License-Identifier: GPL-2.0-only

package org.capyps5.emulator.ps4;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;

import org.bachatas4.xserver.core.Bitmask;
import org.bachatas4.xserver.renderer.Texture;
import org.bachatas4.xserver.xserver.Drawable;
import org.bachatas4.xserver.xserver.Window;
import org.bachatas4.xserver.xserver.WindowManager;
import org.bachatas4.xserver.xserver.XLock;
import org.bachatas4.xserver.xserver.XServer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Shows the game: draws the largest mapped X window (shadPS4's SDL window) scaled to fit the
 * screen, keeping its aspect ratio. The game renders through Vortek into that window's
 * AHardwareBuffer, so drawing it is a single textured quad per frame.
 */
public class XDisplayRenderer implements GLSurfaceView.Renderer, WindowManager.OnWindowModificationListener {
    private static final String VERTEX_SHADER =
        "attribute vec2 position;\n" +
        "uniform vec4 rect;\n" +
        "uniform float flipY;\n" +
        "varying vec2 uv;\n" +
        "void main() {\n" +
        "  uv = vec2(position.x, mix(position.y, 1.0 - position.y, flipY));\n" +
        "  vec2 p = rect.xy + position * rect.zw;\n" +
        "  gl_Position = vec4(p.x * 2.0 - 1.0, 1.0 - p.y * 2.0, 0.0, 1.0);\n" +
        "}\n";
    private static final String FRAGMENT_SHADER =
        "precision mediump float;\n" +
        "uniform sampler2D tex;\n" +
        "varying vec2 uv;\n" +
        "void main() {\n" +
        "  gl_FragColor = vec4(texture2D(tex, uv).rgb, 1.0);\n" +
        "}\n";

    private final XServer xServer;
    private final GLSurfaceView view;
    private final FloatBuffer quad;
    private int program;
    private int positionAttr;
    private int rectUniform;
    private int flipUniform;
    private int texUniform;
    private int surfaceWidth = 1;
    private int surfaceHeight = 1;
    private volatile long framesDrawn = 0;

    public XDisplayRenderer(XServer xServer, GLSurfaceView view) {
        this.xServer = xServer;
        this.view = view;
        float[] vertices = {0f, 0f, 0f, 1f, 1f, 0f, 1f, 1f};
        quad = ByteBuffer.allocateDirect(vertices.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(vertices).position(0);
        xServer.windowManager.addOnWindowModificationListener(this);
    }

    public long getFramesDrawn() {
        return framesDrawn;
    }

    public void requestFrame() {
        view.requestRender();
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        program = link(compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER), compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER));
        positionAttr = GLES20.glGetAttribLocation(program, "position");
        rectUniform = GLES20.glGetUniformLocation(program, "rect");
        flipUniform = GLES20.glGetUniformLocation(program, "flipY");
        texUniform = GLES20.glGetUniformLocation(program, "tex");
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glClearColor(0f, 0f, 0f, 1f);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        surfaceWidth = Math.max(1, width);
        surfaceHeight = Math.max(1, height);
        GLES20.glViewport(0, 0, width, height);
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
            Window window = largestWindow(xServer.windowManager.rootWindow, null);
            if (window == null) return;
            Drawable drawable = window.getContent();
            if (drawable == null) return;
            synchronized (drawable.renderLock) {
                Texture texture = drawable.getTexture();
                if (texture == null) return;
                texture.updateFromDrawable();
                if (!texture.isAllocated()) return;
                draw(texture, drawable.width, drawable.height);
            }
        }
        framesDrawn++;
    }

    private void draw(Texture texture, int width, int height) {
        float scale = Math.min((float)surfaceWidth / width, (float)surfaceHeight / height);
        float w = width * scale / surfaceWidth;
        float h = height * scale / surfaceHeight;
        GLES20.glUseProgram(program);
        GLES20.glUniform4f(rectUniform, (1f - w) / 2f, (1f - h) / 2f, w, h);
        GLES20.glUniform1f(flipUniform, texture.isFlipY() ? 1f : 0f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
        GLES20.glUniform1i(texUniform, 0);
        GLES20.glEnableVertexAttribArray(positionAttr);
        GLES20.glVertexAttribPointer(positionAttr, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(positionAttr);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    /** The biggest viewable window below [parent] (the game's window, normally the only one). */
    private Window largestWindow(Window parent, Window best) {
        for (Window child : parent.getChildren()) {
            if (!child.attributes.isMapped()) continue;
            if (child.isInputOutput() && child.getContent() != null) {
                int area = child.getWidth() * child.getHeight();
                if (best == null || area >= best.getWidth() * best.getHeight()) best = child;
            }
            best = largestWindow(child, best);
        }
        return best;
    }

    private static int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        return shader;
    }

    private static int link(int vertex, int fragment) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vertex);
        GLES20.glAttachShader(p, fragment);
        GLES20.glLinkProgram(p);
        return p;
    }

    @Override
    public void onMapWindow(Window window) { view.requestRender(); }

    @Override
    public void onUnmapWindow(Window window) { view.requestRender(); }

    @Override
    public void onChangeWindowZOrder(Window window) { view.requestRender(); }

    @Override
    public void onUpdateWindowContent(Window window) { view.requestRender(); }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) { view.requestRender(); }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {}
}
