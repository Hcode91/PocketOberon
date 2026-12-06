// SPDX-FileCopyrightText: Copyright 2026 PocketOberon
// SPDX-License-Identifier: GPL-2.0-only

package org.capyps5.emulator.ps4

import android.content.Context
import android.content.Intent
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Process
import android.view.InputDevice
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.capyps5.emulator.ButtonLayout
import org.capyps5.emulator.CapyActivity
import org.capyps5.emulator.GpuDrivers
import org.capyps5.emulator.InputRouter
import org.capyps5.emulator.PadSink
import org.capyps5.emulator.R
import org.capyps5.emulator.Settings
import org.capyps5.emulator.TouchControlsMode
import org.capyps5.emulator.ui.components.VirtualGamepad
import org.capyps5.emulator.ui.theme.CapyPS5Theme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Runs one PS4 game with the shadPS4 core in its own process (":ps4"). The Kyty library is never
 * loaded here: input goes to [Ps4Session] through [InputRouter.padSink].
 */
class Ps4GameActivity : CapyActivity() {

    companion object {
        private const val EXTRA_TITLE_ID = "title_id"
        private const val EXTRA_TITLE_NAME = "title_name"
        private const val EXTRA_ELF = "game_elf"
        private const val EXTRA_AOT_GENERATE = "aot_generate"

        /** [translate]: translate the game's code ahead of time instead of playing it. */
        fun launch(context: Context, titleId: String, titleName: String, elfPath: String, translate: Boolean = false) {
            context.startActivity(
                Intent(context, Ps4GameActivity::class.java)
                    .putExtra(EXTRA_TITLE_ID, titleId)
                    .putExtra(EXTRA_TITLE_NAME, titleName)
                    .putExtra(EXTRA_ELF, elfPath)
                    .putExtra(EXTRA_AOT_GENERATE, translate)
            )
        }
    }

    private sealed interface Phase {
        data class Unpacking(val files: Int) : Phase
        data object Starting : Phase
        data object Running : Phase
        data class Translating(val done: Int, val total: Int) : Phase
        data object Translated : Phase
        data class Failed(val message: String, val logTail: String, val logPath: String) : Phase
    }

    private var session: Ps4Session? = null
    private var phase by mutableStateOf<Phase>(Phase.Unpacking(0))
    private var showMenu by mutableStateOf(false)
    private var lastError: String? = null
    private lateinit var logFile: File

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val elf = intent.getStringExtra(EXTRA_ELF) ?: run { finish(); return }
        val titleId = intent.getStringExtra(EXTRA_TITLE_ID) ?: ""
        val titleName = intent.getStringExtra(EXTRA_TITLE_NAME) ?: File(elf).parentFile?.name ?: "PS4"
        val settings = Settings(this)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        logFile = File(File(settings.libraryPaths.first(), "logs"), "ps4-${titleId.ifBlank { "game" }}-$stamp.txt")

        InputRouter.padSink = PadMerger()
        InputRouter.setRouteToUi(false)
        InputRouter.onPauseRequested = { showMenu = true; InputRouter.setRouteToUi(true) }
        swapFaceButtons = settings.buttonLayout == ButtonLayout.Nintendo

        val driver = GpuDrivers.find(this, settings.effectiveGpuDriver(titleId))
        val driverLibrary = driver?.let { File(it.dir, it.library).path }

        val translate = intent.getBooleanExtra(EXTRA_AOT_GENERATE, false)
        val newSession = Ps4Session(
            this, elf, driverLibrary, logFile,
            aotDir = Ps4Runtime.aotDir(this, titleId),
            aotGenerate = translate,
            memoryLimitMb = settings.ps4MemoryLimit(titleId),
            textureQuality = settings.ps4TextureQuality(titleId),
        )
        session = newSession
        // The renderer has to be set before the view is attached (its surface callbacks need it).
        val view = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
        }
        val renderer = XDisplayRenderer(newSession.xServer, view)
        view.setRenderer(renderer)
        view.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        newSession.glThread = VortekRenderer.GlThread { task -> view.queueEvent(task) }
        newSession.listener = object : Ps4Session.Listener {
            override fun onFramePresented() {
                renderer.requestFrame()
                if (phase == Phase.Starting) runOnUiThread { if (phase == Phase.Starting) phase = Phase.Running }
            }

            override fun onError(code: String) {
                lastError = code
            }

            override fun onAotProgress(done: Int, total: Int) {
                runOnUiThread { if (phase !is Phase.Failed) phase = Phase.Translating(done, total) }
            }

            override fun onExited(exitCode: Int) {
                if (translate && exitCode == 0) {
                    runOnUiThread { phase = Phase.Translated; InputRouter.setRouteToUi(true) }
                    return
                }
                val reason = when (exitCode) {
                    128 + 31 -> getString(R.string.ps4_exit_sigsys)
                    128 + 9 -> getString(R.string.ps4_exit_killed)
                    128 + 11 -> getString(R.string.ps4_exit_segv)
                    else -> lastError ?: "-"
                }
                runOnUiThread { fail(getString(R.string.ps4_core_exited, exitCode, reason)) }
            }
        }

        setContent {
            CapyPS5Theme {
                Ps4Screen(
                    titleId = titleId,
                    titleName = titleName,
                    settings = settings,
                    glView = view,
                    onMenu = { showMenu = true; InputRouter.setRouteToUi(true) },
                    onResume = { showMenu = false; InputRouter.setRouteToUi(false) },
                    onExit = ::exitGame,
                )
            }
        }

        lifecycleScope.launch {
            val installed = withContext(Dispatchers.IO) {
                runCatching { Ps4Runtime.ensureInstalled(this@Ps4GameActivity) { phase = Phase.Unpacking(it) } }
            }
            installed.exceptionOrNull()?.let {
                fail(getString(R.string.ps4_unpack_failed, it.message ?: it.javaClass.simpleName))
                return@launch
            }
            phase = if (translate) Phase.Translating(0, 0) else Phase.Starting
            val started = withContext(Dispatchers.IO) { runCatching { newSession.start() } }
            started.exceptionOrNull()?.let {
                android.util.Log.e("PocketOberon-PS4", "start failed", it)
                fail(getString(R.string.ps4_start_failed, it.message ?: it.javaClass.simpleName))
            }
        }
    }

    private fun fail(message: String) {
        val tail = runCatching { logFile.readLines().takeLast(40).joinToString("\n") }.getOrDefault("")
        phase = Phase.Failed(message, tail, logFile.path)
        InputRouter.setRouteToUi(true)
    }

    private fun exitGame() {
        runCatching { session?.stop() }
        InputRouter.padSink = null
        finish()
        // Leaving ends this process (and with it the core process and every server thread).
        Process.killProcess(Process.myPid())
    }

    override fun onDestroy() {
        runCatching { session?.stop() }
        super.onDestroy()
    }

    /** Merges the physical pad, the on-screen pad and the touchpad into one PS4 pad state. */
    private inner class PadMerger : PadSink {
        private val physical = FloatArray(6)
        private val virtual = FloatArray(6)
        private var physicalButtons = 0
        private var virtualButtons = 0
        private var touchDown = false
        private var touchX = 0f
        private var touchY = 0f
        private var touchClick = false

        @Synchronized
        override fun physicalPad(buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float) {
            physicalButtons = buttons
            physical[0] = lx; physical[1] = ly; physical[2] = rx; physical[3] = ry; physical[4] = l2; physical[5] = r2
            flush()
        }

        @Synchronized
        override fun virtualPad(buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float) {
            virtualButtons = buttons
            virtual[0] = lx; virtual[1] = ly; virtual[2] = rx; virtual[3] = ry; virtual[4] = l2; virtual[5] = r2
            flush()
        }

        @Synchronized
        override fun touch(finger: Int, down: Boolean, x: Float, y: Float) {
            if (finger != 0) return
            touchDown = down
            touchX = x
            touchY = y
            flush()
        }

        @Synchronized
        override fun touchpadClick(down: Boolean) {
            touchClick = down
            flush()
        }

        private fun pick(i: Int) = if (abs(virtual[i]) > abs(physical[i])) virtual[i] else physical[i]

        private fun flush() {
            var buttons = physicalButtons or virtualButtons
            if (touchClick) buttons = buttons or (1 shl 16)
            session?.sendController(
                buttons, pick(0), pick(1), pick(2), pick(3), pick(4), pick(5),
                touchDown, touchX, touchY,
            )
        }
    }

    @Composable
    private fun Ps4Screen(
        titleId: String,
        titleName: String,
        settings: Settings,
        glView: GLSurfaceView,
        onMenu: () -> Unit,
        onResume: () -> Unit,
        onExit: () -> Unit,
    ) {
        var gamepadConnected by remember { mutableStateOf(hasPhysicalGamepad()) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(2000)
                gamepadConnected = hasPhysicalGamepad()
            }
        }
        val showTouch = when (settings.touchControls) {
            TouchControlsMode.Always -> true
            TouchControlsMode.Never -> false
            TouchControlsMode.Auto -> !gamepadConnected
        }
        val padLayout = remember { settings.vpadLayout(titleId) }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { glView })

            when (val p = phase) {
                is Phase.Unpacking -> StatusText(stringResource(R.string.ps4_unpacking, p.files))
                Phase.Starting -> StatusText(stringResource(R.string.ps4_starting, titleName))
                Phase.Running -> {}
                is Phase.Translating -> StatusText(
                    if (p.total > 0) stringResource(R.string.ps4_aot_progress, titleName, p.done * 100 / p.total)
                    else stringResource(R.string.ps4_aot_starting, titleName)
                )
                Phase.Translated -> TranslatedPanel(onExit)
                is Phase.Failed -> FailurePanel(p, onExit)
            }

            val playing = phase == Phase.Starting || phase == Phase.Running
            if (playing && showTouch && !showMenu) {
                VirtualGamepad(
                    modifier = Modifier.fillMaxSize(),
                    alpha = settings.controlsOpacity,
                    showTouchpad = settings.touchpadOverlay != TouchControlsMode.Never,
                    onMenuClick = onMenu,
                    layout = padLayout,
                )
            }

            if (showMenu && phase !is Phase.Failed && phase != Phase.Translated) {
                Surface(
                    modifier = Modifier.align(Alignment.Center).widthIn(max = 360.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xEE111827),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(titleName, color = Color.White, fontSize = 18.sp)
                        Text(stringResource(R.string.ps4_core_label), color = Color(0xFF9CA3AF), fontSize = 13.sp)
                        Button(onClick = onResume, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.ps4_resume))
                        }
                        OutlinedButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.ps4_exit))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StatusText(text: String) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text, color = Color.White, fontSize = 16.sp)
        }
    }

    @Composable
    private fun TranslatedPanel(onExit: () -> Unit) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF0000000)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.ps4_aot_done), color = Color.White, fontSize = 16.sp)
            Button(onClick = onExit) { Text(stringResource(R.string.ps4_exit)) }
        }
    }

    @Composable
    private fun FailurePanel(p: Phase.Failed, onExit: () -> Unit) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF0000000)).padding(24.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(p.message, color = Color.White, fontSize = 16.sp)
            Text(stringResource(R.string.ps4_log_saved, p.logPath), color = Color(0xFF9CA3AF), fontSize = 12.sp)
            if (p.logTail.isNotBlank()) {
                Text(p.logTail, color = Color(0xFFD1D5DB), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            }
            Row { Button(onClick = onExit) { Text(stringResource(R.string.ps4_exit)) } }
        }
    }

    private fun hasPhysicalGamepad(): Boolean = InputDevice.getDeviceIds().any { id ->
        val device = InputDevice.getDevice(id) ?: return@any false
        !device.isVirtual && (device.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    }
}
