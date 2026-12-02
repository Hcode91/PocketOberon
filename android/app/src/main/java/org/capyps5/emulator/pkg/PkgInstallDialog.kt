// SPDX-FileCopyrightText: Copyright 2026 PocketOberon
// SPDX-License-Identifier: GPL-2.0-only

package org.capyps5.emulator.pkg

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.capyps5.emulator.R
import org.capyps5.emulator.ui.NavKey
import org.capyps5.emulator.ui.OnNavKey
import org.capyps5.emulator.ui.theme.Capy

/** What the PKG install card shows. */
data class PkgInstallState(
    val name: String,
    val done: Long = 0,
    val total: Long = 0,
    val currentFile: String = "",
    /** Set when finished: the success text, or the error. */
    val result: String? = null,
    val failed: Boolean = false,
)

@Composable
fun PkgInstallDialog(state: PkgInstallState, onCancel: () -> Unit, onClose: () -> Unit) {
    val finished = state.result != null
    OnNavKey { key ->
        when (key) {
            NavKey.Confirm, NavKey.Back -> if (finished) onClose() else if (key == NavKey.Back) onCancel()
            else -> Unit
        }
    }
    Box(Modifier.fillMaxSize().background(Capy.Scrim), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(16.dp)
                .background(Capy.Surface, RoundedCornerShape(16.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.pkg_installing_title, state.name),
                style = MaterialTheme.typography.titleLarge,
                color = if (state.failed) Capy.Bad else Capy.TextPrimary,
            )
            if (!finished) {
                val fraction = if (state.total > 0) (state.done.toFloat() / state.total).coerceIn(0f, 1f) else 0f
                if (state.total > 0) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    stringResource(R.string.pkg_progress, formatSize(state.done), formatSize(state.total), (fraction * 100).toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Capy.TextSecondary,
                )
                if (state.currentFile.isNotEmpty()) {
                    Text(state.currentFile, style = MaterialTheme.typography.bodySmall, color = Capy.TextSecondary, maxLines = 1)
                }
                Text(stringResource(R.string.pkg_keep_open), style = MaterialTheme.typography.bodySmall, color = Capy.TextSecondary)
                PillAction(stringResource(R.string.cancel), onCancel)
            } else {
                Text(state.result.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Capy.TextPrimary)
                PillAction(stringResource(R.string.close), onClose)
            }
        }
    }
}

@Composable
private fun PillAction(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = Color.White,
        modifier = Modifier
            .background(Capy.Accent, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    )
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%d KB".format(bytes / 1024)
}
