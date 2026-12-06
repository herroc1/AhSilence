package com.bted.ahsilence.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bted.ahsilence.data.engine.NoiseAnalyzer
import com.bted.ahsilence.data.engine.NoiseMode
import com.bted.ahsilence.presentation.ControlState
import com.bted.ahsilence.presentation.ControlViewModel
import java.util.Locale

private fun number(v: Float) = String.format(Locale.US, "%.1f", v)
private fun signed(v: Float) = String.format(Locale.US, "%+.1f", v)

@Composable
fun DashboardScreen(s: ControlState, vm: ControlViewModel, requestPermission: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val reading = if (s.active) s.live else s.baseline
    val target = s.baseline?.frequency ?: 0f
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("AhSilence 2", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Experimental active noise control", style = MaterialTheme.typography.bodyMedium, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NoiseMode.entries.forEach { mode ->
                    FilterChip(selected = s.mode == mode, onClick = { vm.setMode(mode) }, label = { Text(mode.label) })
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (s.active) "ENGINE RUNNING" else if (s.scanning) "SCANNING" else "ENGINE STOPPED",
                        color = accent, fontWeight = FontWeight.Bold)
                    Text(if (target > 0f) number(target) + " Hz" else "No target tone",
                        style = MaterialTheme.typography.headlineLarge)
                    Text(s.message)
                    if (s.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (!s.permission) Button(onClick = requestPermission, modifier = Modifier.fillMaxWidth()) { Text("Allow microphone") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.scan() }, enabled = s.permission && !s.active && !s.scanning, modifier = Modifier.weight(1f)) { Text("Rescan") }
                        Button(onClick = { if (s.active) vm.stop() else vm.start() },
                            enabled = s.active || (s.permission && !s.scanning && target > 0f),
                            modifier = Modifier.weight(1f)) { Text(if (s.active) "Stop" else "Start") }
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Microphone level", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column { Text("Before", color = muted); Text(s.baseline?.let { number(it.levelDb) } ?: "—", style = MaterialTheme.typography.headlineSmall) }
                        Column { Text(if (s.active) "Live" else "Last active", color = muted); Text(s.live?.let { number(it.levelDb) } ?: "—", style = MaterialTheme.typography.headlineSmall) }
                    }
                    val baseline = s.baseline
                    val live = s.live
                    if (baseline != null && live != null) Text("Change: " + signed(live.levelDb - baseline.levelDb) + " dB (mic reading only)")
                    Text("dBFS, not calibrated sound-pressure dB. A lower reading is not proof that your ears hear less.", style = MaterialTheme.typography.bodySmall, color = muted)
                    Text("Frequency bands · dBFS", style = MaterialTheme.typography.titleSmall)
                    val bars = reading?.bands ?: List(7) { -120f }
                    Row(Modifier.fillMaxWidth().height(105.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
                        bars.forEach { value ->
                            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                                val height = size.height * ((value + 100f) / 100f).coerceIn(0f, 1f)
                                drawRect(muted.copy(alpha = .16f))
                                drawRect(accent, topLeft = Offset(0f, size.height - height), size = Size(size.width, height))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        NoiseAnalyzer.LABELS.forEach { Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = muted) }
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cancellation strength · " + s.gain.toInt() + "%", style = MaterialTheme.typography.titleMedium)
                    Slider(value = s.gain, onValueChange = vm::setGain, valueRange = 0f..100f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Automatic phase"); Text("Adaptive engine; no manual phase trim", style = MaterialTheme.typography.bodySmall, color = muted) }
                        Switch(checked = s.autoPhase, onCheckedChange = vm::setAutoPhase)
                    }
                    if (!s.autoPhase) {
                        Text("Manual phase · " + s.phase.toInt() + "°")
                        Slider(value = s.phase, onValueChange = vm::setPhase, valueRange = 0f..360f)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text("Auto rescan while idle"); Text("Refreshes the target while cancellation is off.", style = MaterialTheme.typography.bodySmall, color = muted) }
                        Switch(checked = s.autoScan, onCheckedChange = vm::setAutoScan)
                    }
                }
            }
            Text(if (s.mode == NoiseMode.TRAFFIC) "Traffic mode looks for persistent 40–300 Hz rumble. Passing cars and tire hiss may not be cancellable."
                else "Steady hum mode looks for persistent 40–1000 Hz tones, such as a fan or AC.",
                style = MaterialTheme.typography.bodyMedium)
            Text("Use the built-in speaker or a low-latency wired speaker. Start with low system volume. Stop if the sound becomes louder or uncomfortable. Not hearing protection. Stops when you leave the app.", style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
