package com.proxdash.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.proxdash.data.OrientationChoice
import com.proxdash.data.PaletteChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.rememberCoroutineScope
import java.util.Locale
import android.os.SystemClock

private enum class LinuxTab { OVERVIEW, STORAGE, PROCESSES, APPS }
private enum class ProcessView { PROCESSES, DOCKER, TERMINAL }

@Composable
fun LinuxHome(config: ServerConfig, store: ConnectionStore, settings: AppSettings,
    visible: Boolean, onEdit: () -> Unit, onOrientation: (OrientationChoice) -> Unit,
    onTheme: (ThemeChoice) -> Unit,
    onPalette: (PaletteChoice) -> Unit) {
    val ssh = remember { LinuxSsh() }
    val scope = rememberCoroutineScope()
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
    var processView by remember { mutableStateOf(ProcessView.PROCESSES) }
    var showSettings by remember { mutableStateOf(false) }
    var showPower by remember { mutableStateOf(false) }
    var powerBusy by remember { mutableStateOf(false) }
    var powerMessage by remember { mutableStateOf<String?>(null) }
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
    Surface(Modifier.fillMaxSize(), color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground) { Box(Modifier.fillMaxSize()) {
        LiveBackground(com.proxdash.data.backgroundBudget(settings.background,
            com.proxdash.data.EffectsTier.FULL, settings.animations, true), visible, settings.palette)
        Row(Modifier.fillMaxSize()) {
        if (landscape) Column(Modifier.width(66.dp).fillMaxHeight().background(
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f)).verticalScroll(rememberScrollState())
            .padding(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LinuxTab.entries.forEach { target -> LinuxDockButton(target, tab == target) { tab = target } }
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinuxPowerIcon { powerMessage = null; showPower = true }
                        LinuxSettingsIcon { showSettings = true }
                    }
                }
            }
            if (!landscape) item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                LinuxTab.entries.forEach { target -> LinuxDockButton(target, tab == target) { tab = target } }
            } }
            if (loading && sample == null) item { LinuxCard {
                Text("Connecting securely…")
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text("Verifying the SSH host and collecting the first sample.")
            } }
            error?.let { problem -> item { LinuxCard { Text(problem, color = MaterialTheme.colorScheme.error) } } }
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
                    item { LinuxCard {
                        Text("Temperature history", style = MaterialTheme.typography.titleLarge)
                        Text(current.temperatureC?.let { "${fmt(it)} °C" } ?: "Sensor unavailable")
                        if (temperatures.any { it != null }) TemperatureGraph(temperatures)
                        else Text("Linux did not expose a readable temperature sensor.")
                    } }
                    val elapsed = (sampledAt - previousAt) / 1000.0
                    val rates = current.networkRates(previous, elapsed).associateBy { it.first }
                    if (current.network.isNotEmpty()) item { LinuxCard {
                        Text("Network", style = MaterialTheme.typography.titleLarge)
                        current.network.forEach { network ->
                            val rate = rates[network.name]?.second
                            Text("${network.name}: " + (if (rate == null) "Collecting rate…" else
                                "↓ ${bytes(rate.first.toLong())}/s  ↑ ${bytes(rate.second.toLong())}/s"))
                        }
                    } }
                }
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
                LinuxTab.PROCESSES -> {
                    item { Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProcessView.entries.forEach { choice -> FilterChip(selected = processView == choice,
                            onClick = { processView = choice }, label = { Text(choice.name.lowercase()
                                .replaceFirstChar { it.uppercase() }) }) }
                    } }
                    when (processView) {
                    ProcessView.PROCESSES -> {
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
                    ProcessView.DOCKER -> {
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
                    ProcessView.TERMINAL -> item { LinuxCard {
                        Text("Read-only system console", style = MaterialTheme.typography.titleMedium)
                        Text("$ hostname\n${current.hostname}\n$ uname -r\n${current.kernel}\n$ uptime\n${current.uptimeSeconds / 3600} hours\n$ docker ps\n${current.containers.size} running",
                            fontFamily = FontFamily.Monospace)
                        Text("Live values are gathered through pinned SSH. This view does not execute typed commands.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }
                    }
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
            }
        }
        }
        if (showSettings) AlertDialog(onDismissRequest = { showSettings = false },
            title = { Text("Linux settings") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Orientation")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    OrientationChoice.entries.forEach { choice ->
                        val label = when (choice) {
                            OrientationChoice.LANDSCAPE -> "Landscape"
                            OrientationChoice.REVERSE_LANDSCAPE -> "Reverse"
                            OrientationChoice.PORTRAIT -> "Portrait"
                            OrientationChoice.AUTO_ROTATE -> "Auto-rotate"
                        }
                        FilterChip(selected = settings.orientation == choice,
                            onClick = { onOrientation(choice) }, label = { Text(label) },
                            modifier = Modifier.padding(end = 8.dp))
                    }
                }
                Text("Appearance")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    ThemeChoice.entries.forEach { choice -> FilterChip(selected = settings.theme == choice,
                        onClick = { onTheme(choice) }, label = { Text(choice.name.lowercase()) },
                        modifier = Modifier.padding(end = 8.dp)) }
                }
                FilterChip(selected = settings.palette == PaletteChoice.MATRIX,
                    onClick = { onPalette(if (settings.palette == PaletteChoice.MATRIX)
                        PaletteChoice.VERY_PERI else PaletteChoice.MATRIX) }, label = { Text("Matrix green") })
                TextButton(onClick = { showSettings = false; onEdit() }) { Text("Edit connection") }
            } }, confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } })
        AnimatedVisibility(showPower, enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Power off ${sample?.hostname ?: config.displayName}?",
                        style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(18.dp))
                    Text("Hold for 3 seconds. The SSH connection will end when the server powers off.")
                    Spacer(Modifier.height(28.dp))
                    if (powerMessage == null) LinuxHoldPowerButton(!powerBusy) {
                        powerBusy = true
                        scope.launch {
                            powerMessage = try {
                                ssh.shutdown(config.localAddress, config.username,
                                    store.secretFor(config).orEmpty(), config.sshFingerprint)
                                "Shutdown request sent. The server may disconnect now."
                            } catch (failure: Exception) {
                                failure.message ?: "Shutdown could not be sent."
                            }
                            powerBusy = false
                        }
                    }
                    if (powerBusy) LinearProgressIndicator(Modifier.width(220.dp))
                    powerMessage?.let { Text(it, modifier = Modifier.padding(top = 18.dp)) }
                    Spacer(Modifier.height(18.dp))
                    TextButton(onClick = { if (!powerBusy) showPower = false }, enabled = !powerBusy) {
                        Text(if (powerMessage == null) "Cancel" else "Close")
                    }
                }
            }
        }
    } }
}

@Composable private fun LinuxDockButton(tab: LinuxTab, selected: Boolean, onClick: () -> Unit) {
    val ink = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary
    val fill = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    Box(Modifier.size(52.dp).background(fill, RoundedCornerShape(18.dp))
        .semantics { contentDescription = tab.name.lowercase().replaceFirstChar { it.uppercase() } }
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(25.dp)) {
            val u = size.width / 24f
            val stroke = 2.2f * u
            when (tab) {
                LinuxTab.OVERVIEW -> for (x in listOf(2f, 13f)) for (y in listOf(2f, 13f))
                    drawRoundRect(ink, Offset(x * u, y * u), Size(9 * u, 9 * u),
                        androidx.compose.ui.geometry.CornerRadius(2 * u))
                LinuxTab.STORAGE -> {
                    for (y in listOf(3f, 13f)) {
                        drawRoundRect(ink, Offset(2 * u, y * u), Size(20 * u, 8 * u),
                            androidx.compose.ui.geometry.CornerRadius(2 * u), style = Stroke(stroke))
                        drawCircle(ink, 1.2f * u, Offset(6 * u, (y + 4) * u))
                    }
                }
                LinuxTab.PROCESSES -> {
                    for (y in listOf(5f, 11f, 17f)) {
                        drawCircle(ink, 1.5f * u, Offset(4 * u, y * u))
                        drawLine(ink, Offset(8 * u, y * u), Offset(22 * u, y * u), stroke)
                    }
                }
                LinuxTab.APPS -> for (x in listOf(2f, 13f)) for (y in listOf(2f, 13f))
                    drawRoundRect(ink, Offset(x * u, y * u), Size(9 * u, 9 * u),
                        androidx.compose.ui.geometry.CornerRadius(2 * u), style = Stroke(stroke))
            }
        }
    }
}

@Composable private fun LinuxPowerIcon(onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.error
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
        RoundedCornerShape(16.dp)).semantics { contentDescription = "Power off server" }
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(25.dp)) {
            drawArc(ink, 135f, 270f, false, style = Stroke(2.5.dp.toPx()))
            drawLine(ink, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height * 0.53f),
                2.5.dp.toPx())
        }
    }
}

@Composable private fun LinuxSettingsIcon(onClick: () -> Unit) {
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
        RoundedCornerShape(16.dp)).semantics { contentDescription = "Settings" }
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text("⚙", style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable private fun LinuxHoldPowerButton(enabled: Boolean, onConfirmed: () -> Unit) {
    val fill = remember { Animatable(0f) }
    Box(Modifier.background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(22.dp))
        .semantics { contentDescription = "Hold for 3 seconds to power off server" }
        .pointerInput(enabled) {
            detectTapGestures(onPress = {
                if (enabled) coroutineScope {
                    val job = launch {
                        fill.animateTo(1f, tween(3000))
                        onConfirmed()
                    }
                    tryAwaitRelease()
                    job.cancel()
                    fill.snapTo(0f)
                }
            })
        }.padding(horizontal = 26.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Hold to power off", color = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { fill.value }, modifier = Modifier.width(190.dp))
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
