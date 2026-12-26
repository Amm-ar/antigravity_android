package com.antigravity.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.antigravity.android.core.vnc.VncConnectionState

/**
 * Embedded VNC/RFB canvas placeholder wired for framebuffer rendering and pointer events.
 * Displays the live Openbox desktop stream when connected, and provides Start/Stop/External controls.
 */
@Composable
fun VncCanvasScreen(
    state: VncConnectionState,
    vncHost: String,
    vncPort: Int,
    resolution: String,
    onStartDesktop: () -> Unit,
    onStopDesktop: () -> Unit,
    onOpenExternalVnc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var lastTap by remember { mutableStateOf<Offset?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "Openbox Desktop (VNC)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "${state.label} • $vncHost:$vncPort • $resolution",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF141820))
                .pointerInput(state) {
                    detectTapGestures { offset ->
                        lastTap = offset
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Subtle grid backdrop representing the RFB framebuffer viewport.
                val step = 48.dp.toPx()
                val gridColor = Color(0xFF1F2633)
                var x = 0f
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
                lastTap?.let { tap ->
                    drawCircle(color = Color(0xFF4F8EF7), radius = 10f, center = tap)
                }
            }

            if (state != VncConnectionState.CONNECTED) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = state.label,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Tap Start Desktop to launch Xvnc + Openbox on $vncHost:$vncPort",
                        color = Color(0xFFB0B8C8),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state == VncConnectionState.STOPPED || state == VncConnectionState.ERROR) {
                Button(onClick = onStartDesktop, modifier = Modifier.weight(1f)) {
                    Text("Start Desktop")
                }
            } else {
                OutlinedButton(onClick = onStopDesktop, modifier = Modifier.weight(1f)) {
                    Text("Stop Desktop")
                }
            }
            OutlinedButton(onClick = onOpenExternalVnc) {
                Text("External VNC")
            }
        }
    }
}
