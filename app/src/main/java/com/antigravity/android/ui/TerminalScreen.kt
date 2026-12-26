package com.antigravity.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.antigravity.android.core.runtime.TerminalSessionState

/**
 * Full interactive terminal screen with live shell output, auto-scroll,
 * control quick-keys, and command history navigation.
 */
@Composable
fun TerminalScreen(
    state: TerminalSessionState,
    lines: List<String>,
    history: List<String>,
    onStartSession: () -> Unit,
    onStopSession: () -> Unit,
    onSendCommand: (String) -> Unit,
    onCtrlC: () -> Unit,
    onCtrlD: () -> Unit,
    onTab: () -> Unit,
    onEscape: () -> Unit,
    onClear: () -> Unit,
    onCopyAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by remember { mutableStateOf("") }
    var historyIndex by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    val badgeColor = when (state) {
        TerminalSessionState.RUNNING -> MaterialTheme.colorScheme.tertiary
        TerminalSessionState.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }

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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("NEON//SHELL", style = MaterialTheme.typography.headlineSmall)
                Surface(
                    color = badgeColor.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        text = state.label,
                        color = badgeColor,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state == TerminalSessionState.RUNNING) {
                    OutlinedButton(onClick = onStopSession) { Text("Stop") }
                } else {
                    Button(onClick = onStartSession) { Text("Start") }
                }
                OutlinedButton(onClick = onClear) { Text("Clear") }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background, RoundedCornerShape(8.dp))
                .padding(10.dp),
        ) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(lines) { line ->
                    Text(
                        text = line,
                        color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(onClick = onTab) { Text("TAB") }
            OutlinedButton(onClick = onCtrlC) { Text("CTRL+C") }
            OutlinedButton(onClick = onCtrlD) { Text("CTRL+D") }
            OutlinedButton(onClick = onEscape) { Text("ESC") }
            OutlinedButton(
                onClick = {
                    if (history.isNotEmpty()) {
                        val next = if (historyIndex == -1) history.lastIndex else (historyIndex - 1).coerceAtLeast(0)
                        historyIndex = next
                        input = history[next]
                    }
                },
            ) { Text("↑") }
            OutlinedButton(
                onClick = {
                    if (history.isNotEmpty() && historyIndex != -1) {
                        val next = historyIndex + 1
                        if (next >= history.size) {
                            historyIndex = -1
                            input = ""
                        } else {
                            historyIndex = next
                            input = history[next]
                        }
                    }
                },
            ) { Text("↓") }
            OutlinedButton(onClick = onCopyAll) { Text("COPY") }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Enter command…") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val toSend = input
                    input = ""
                    historyIndex = -1
                    if (state != TerminalSessionState.RUNNING) {
                        onStartSession()
                    }
                    onSendCommand(toSend)
                },
            ) {
                Text("Send")
            }
        }
    }
}
