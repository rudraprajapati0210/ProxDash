package com.proxdash.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import android.content.res.Configuration
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.proxdash.data.AppSettings
import com.proxdash.data.ConnectionStore
import com.proxdash.data.LinuxSample
import com.proxdash.data.LinuxSsh
import com.proxdash.data.ServerConfig
import com.proxdash.data.ThemeChoice
import com.proxdash.data.PaletteChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale
import android.os.SystemClock

private enum class LinuxTab { OVERVIEW, TEMPERATURE, STORAGE, NETWORK, PROCESSES, DOCKER, APPS, TERMINAL, THEME }

@Composable
fun LinuxHome(config: ServerConfig, store: ConnectionStore, settings: AppSettings,
    visible: Boolean, onEdit: () -> Unit, onTheme: (ThemeChoice) -> Unit,
    onPalette: (PaletteChoice) -> Unit) {
    val ssh = remember { LinuxSsh() }
    val uriHandler = LocalUriHandler.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var sample by remember(config.localAddress, config.username) { mutableStateOf<LinuxSample?>(null) }
    var previous by remember(config.localAddress, config.username) { mutableStateOf<LinuxSample?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(LinuxTab.OVERVIEW) }
    var loading by remember { mutableStateOf(true) }
    var sampledAt by remember { mutableStateOf(0L) }
    var previousAt by remember { mutableStateOf(0L) }
    var searchOpen by remember { mutableStateOf(false) }
    var processQuery by remember { mutableStateOf("") }
    var temperatures by remember(config.localAddress) { mutableStateOf<List<Double?>>(emptyList()) }
    LaunchedEffect(config, settings.refreshSeconds, visible) {
        if (!visible) return@LaunchedEffect
        while (true) {
            try {
                val secret = store.secretFor(config).orEmpty()
                val next = ssh.sample(config.localAddress, config.username, secret, config.sshFingerprint)
                previous = sample
                previousAt = sampledAt
                sample = next
                temperatures = (temperatures + next.temperatureC).takeLast(60)
                sampledAt = SystemClock.elapsedRealtime()
                error = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = failure.message ?: "SSH refresh failed." }
            loading = false
            delay(settings.refreshSeconds.coerceAtLeast(2) * 1000L)
        }
    }
    Box(Modifier.fillMaxSize()) {
        LiveBackground(com.proxdash.data.backgroundBudget(settings.background,
            com.proxdash.data.EffectsTier.FULL, settings.animations, true), visible, settings.palette)
        Row(Modifier.fillMaxSize()) {
        if (landscape) Column(Modifier.width(148.dp).fillMaxHeight().background(
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)).verticalScroll(rememberScrollState())
            .padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("PD", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp))
            listOf(LinuxTab.OVERVIEW, LinuxTab.TEMPERATURE, LinuxTab.STORAGE,
                LinuxTab.PROCESSES, LinuxTab.DOCKER, LinuxTab.APPS, LinuxTab.THEME).forEach { target ->
                FilterChip(selected = tab == target, onClick = { tab = target },
                    label = { Text(target.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    modifier = Modifier.fillMaxWidth())
            }
            if (!sample?.containers.isNullOrEmpty()) {
                Text("RUNNING", style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 12.dp, start = 12.dp))
                sample?.containers?.filter { it.webUrl(config.localAddress) != null }?.forEach { container ->
                    TextButton(onClick = { container.webUrl(config.localAddress)?.let(uriHandler::openUri) },
                        modifier = Modifier.fillMaxWidth()) { Text(container.name, maxLines = 1) }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxSize(), contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("${config.displayName} / Linux", style = MaterialTheme.typography.headlineLarge)
                        Text(sample?.hostname ?: config.localAddress,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onEdit) { Text("⚙ Settings") }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinuxTab.entries.forEach { choice ->
                        FilterChip(selected = tab == choice, onClick = { tab = choice },
                            label = { Text(choice.name.lowercase().replaceFirstChar { it.uppercase() }) })
                    }
                }
            }
            if (loading && sample == null) item { LinuxCard {
                Text("Connecting securely…")
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Verifying the SSH host and collecting the first sample.")
            } }
            error?.let { problem -> item { LinuxCard { Text(problem, color = MaterialTheme.colorScheme.error) } } }
            if (tab == LinuxTab.THEME) item { LinuxCard {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    ThemeChoice.entries.forEach { choice ->
                        FilterChip(selected = settings.theme == choice, onClick = { onTheme(choice) },
                            label = { Text(choice.name.lowercase()) }, modifier = Modifier.padding(end = 8.dp))
                    }
                }
                FilterChip(selected = settings.palette == PaletteChoice.MATRIX,
                    onClick = { onPalette(if (settings.palette == PaletteChoice.MATRIX)
                        PaletteChoice.VERY_PERI else PaletteChoice.MATRIX) },
                    label = { Text("Matrix green") })
            } }
            val current = sample
            if (current != null) when (tab) {
                LinuxTab.OVERVIEW -> {
                    item { LinuxMetric("CPU", current.cpuPercent(previous)?.let { "${fmt(it)}%" } ?: "Collecting sample…",
                        current.cpuPercent(previous)?.div(100)) }
                    item { LinuxMetric("RAM", "${bytes(current.memoryTotal - current.memoryAvailable)} / ${bytes(current.memoryTotal)}",
                        if (current.memoryTotal > 0) (current.memoryTotal - current.memoryAvailable).toDouble() / current.memoryTotal else null) }
                    item { LinuxCard {
                        Text("System", style = MaterialTheme.typography.titleLarge)
                        Text("Kernel ${current.kernel}  ·  Up ${current.uptimeSeconds / 3600} h")
                        current.cpuModel?.let { Text("$it  ·  ${current.cpuCores ?: "?"} cores") }
                        current.load?.let { Text("Load $it") }
                        Text("Temperature ${current.temperatureC?.let { "${fmt(it)} °C" } ?: "Unavailable"}")
                        if (current.swapTotal > 0) Text("Swap ${bytes(current.swapTotal - current.swapFree)} / ${bytes(current.swapTotal)}")
                        Text("${current.disks.size} storage mounts  ·  ${current.containers.size} running containers")
                    } }
                }
                LinuxTab.TEMPERATURE -> item { LinuxCard {
                    Text("Temperature history", style = MaterialTheme.typography.titleLarge)
                    Text(current.temperatureC?.let { "${fmt(it)} °C" } ?: "Sensor unavailable")
                    if (temperatures.any { it != null }) TemperatureGraph(temperatures)
                    else Text("Linux did not expose a readable temperature sensor.")
                } }
                LinuxTab.THEME -> Unit
                LinuxTab.STORAGE -> {
                    items(current.drives) { drive -> LinuxCard {
                        Text("${drive.name}  ·  ${drive.model ?: "Drive"}", style = MaterialTheme.typography.titleMedium)
                        Text("${bytes(drive.size)}  ·  ${drive.transport ?: "unknown bus"}  ·  ${when (drive.rotational) { false -> "SSD / flash"; true -> "rotational"; null -> "type unknown" }}")
                    } }
                    items(current.disks) { disk ->
                        LinuxMetric("${disk.source}  ·  ${disk.mount}", "${bytes(disk.used)} / ${bytes(disk.size)}",
                            if (disk.size > 0) disk.used.toDouble() / disk.size else null)
                    }
                }
                LinuxTab.NETWORK -> {
                    val elapsed = (sampledAt - previousAt) / 1000.0
                    val rates = current.networkRates(previous, elapsed).associateBy { it.first }
                    items(current.network) { item -> LinuxCard {
                        Text(item.name, style = MaterialTheme.typography.titleMedium)
                        val rate = rates[item.name]?.second
                        Text(if (rate == null) "Collecting rate…" else
                            "↓ ${bytes(rate.first.toLong())}/s   ↑ ${bytes(rate.second.toLong())}/s")
                        Text("Total ↓ ${bytes(item.received)}   ↑ ${bytes(item.sent)}")
                    } }
                }
                LinuxTab.PROCESSES -> {
                    item { Row(Modifier.fillMaxWidth().animateContentSize()) {
                        if (searchOpen) OutlinedTextField(processQuery, onValueChange = { processQuery = it },
                            label = { Text("Find process") }, modifier = Modifier.weight(1f), singleLine = true)
                        TextButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) processQuery = "" }) {
                            Text(if (searchOpen) "Close" else "Search")
                        }
                    } }
                    items(current.processes.filter { processQuery.isBlank() ||
                        it.name.contains(processQuery, ignoreCase = true) || it.pid.toString().contains(processQuery) }) { process ->
                        LinuxCard {
                            Text("${process.name}  #${process.pid}", fontWeight = FontWeight.SemiBold)
                            Text("CPU ${fmt(process.cpu)}%   RAM ${fmt(process.memory)}%")
                        }
                    }
                }
                LinuxTab.DOCKER -> {
                    if (current.containers.isEmpty()) item { LinuxCard {
                        Text(current.dockerError ?: "No running Docker containers.")
                    } }
                    items(current.containers) { container -> LinuxCard {
                        Text(container.name, style = MaterialTheme.typography.titleMedium)
                        Text("${container.image}  ·  ${container.status}")
                        if (container.ports.isNotBlank()) Text(container.ports)
                        if (!container.cpu.isNullOrBlank() || !container.memory.isNullOrBlank())
                            Text("CPU ${container.cpu ?: "—"}   RAM ${container.memory ?: "—"}")
                    } }
                }
                LinuxTab.APPS -> {
                    item { Text("Running Docker apps", style = MaterialTheme.typography.titleLarge) }
                    if (current.containers.isEmpty()) item { LinuxCard {
                        Text(current.dockerError ?: "No running containers found.")
                    } }
                    items(current.containers) { container -> LinuxCard {
                        Text(container.name, style = MaterialTheme.typography.titleMedium)
                        Text(container.image)
                        val url = container.webUrl(config.localAddress)
                        if (url == null) Text("No published web port; cannot open from this device.")
                        else TextButton(onClick = { uriHandler.openUri(url) }) { Text("Open $url") }
                    } }
                }
                LinuxTab.TERMINAL -> item { LinuxCard {
                    Text("Read-only system console", style = MaterialTheme.typography.titleMedium)
                    Text("$ hostname\n${current.hostname}\n$ uname -r\n${current.kernel}\n$ uptime\n${current.uptimeSeconds / 3600} hours\n$ docker ps\n${current.containers.size} running",
                        fontFamily = FontFamily.Monospace)
                    Text("Live values are gathered through pinned SSH. This view does not execute typed commands.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            }
        }
        }
    }
}

@Composable private fun TemperatureGraph(samples: List<Double?>) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().padding(vertical = 12.dp).then(Modifier.height(140.dp))) {
        val valid = samples.filterNotNull()
        if (valid.size < 2) return@Canvas
        val low = (valid.minOrNull() ?: 0.0) - 2.0
        val span = ((valid.maxOrNull() ?: 1.0) - low + 2.0).coerceAtLeast(4.0)
        val path = Path()
        var drawing = false
        samples.forEachIndexed { index, value ->
            if (value == null) { drawing = false; return@forEachIndexed }
            val x = size.width * index / (samples.size - 1).coerceAtLeast(1)
            val y = size.height * (1f - ((value - low) / span).toFloat())
            if (!drawing) path.moveTo(x, y) else path.lineTo(x, y)
            drawing = true
        }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
    }
}

@Composable private fun LinuxMetric(label: String, value: String, fraction: Double?) {
    val duration = LocalMotionPolicy.current.durationMs
    LinuxCard {
        Text(label, style = MaterialTheme.typography.titleMedium)
        AnimatedContent(value, transitionSpec = {
            (androidx.compose.animation.fadeIn(tween(duration)) + slideInVertically(tween(duration)) { it / 3 }) togetherWith
                (androidx.compose.animation.fadeOut(tween(duration)) + slideOutVertically(tween(duration)) { -it / 3 })
        }, label = "metric") { Text(it, style = MaterialTheme.typography.headlineSmall) }
        fraction?.let { LinearProgressIndicator(progress = { it.coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth()) }
    }
}

@Composable private fun LinuxCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.68f))) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

private fun fmt(value: Double) = String.format(Locale.US, "%.1f", value)
private fun bytes(value: Long): String {
    val gib = value / 1_073_741_824.0
    return if (gib >= 1) "${fmt(gib)} GiB" else "${fmt(value / 1_048_576.0)} MiB"
}
