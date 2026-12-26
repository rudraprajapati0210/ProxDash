package com.proxdash.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.proxdash.data.AppSettings
import com.proxdash.data.AnimationChoice
import com.proxdash.data.BackgroundChoice
import com.proxdash.data.EffectsChoice
import com.proxdash.data.EffectsTier
import com.proxdash.data.backgroundBudget
import com.proxdash.data.chartSamples
import com.proxdash.data.resolveEffects
import com.proxdash.data.AddressMode
import com.proxdash.data.ConnectionStore
import com.proxdash.data.DashboardState
import com.proxdash.data.GuestSnapshot
import com.proxdash.data.GuestDetailState
import com.proxdash.data.HistoryRange
import com.proxdash.data.LiveDashboard
import com.proxdash.data.OrientationChoice
import com.proxdash.data.PaletteChoice
import com.proxdash.data.PowerAction
import com.proxdash.data.PowerProgress
import com.proxdash.data.PowerTarget
import com.proxdash.data.RrdState
import com.proxdash.data.ServerConfig
import com.proxdash.data.ServerKind
import com.proxdash.data.SettingsRepository
import com.proxdash.data.TaskLogState
import com.proxdash.data.stitchHistory
import com.proxdash.data.ThemeChoice
import com.proxdash.network.ConnectionTester
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class Section(val title: String) {
    OVERVIEW("Overview"), PROXMOX("Proxmox"), VMS("VMs"),
    STATISTICS("Statistics"), APPS("Apps"), SETTINGS("Settings")
}

@Composable
fun ProxDashApp(repository: SettingsRepository, connectionStore: ConnectionStore, tester: ConnectionTester,
                dashboard: LiveDashboard, effectsRuntime: EffectsRuntime) {
    val settings by repository.settings.collectAsState(initial = AppSettings())
    val effectsTier = resolveEffects(settings.effects, effectsRuntime.inputs)
    val backgroundBudget = backgroundBudget(settings.background, effectsTier, settings.animations,
        effectsRuntime.systemAnimationsEnabled)
    val motion = motionPolicy(settings.animations, effectsTier, effectsRuntime.systemAnimationsEnabled)
    val config by connectionStore.config.collectAsState(initial = null)
    val live by dashboard.state.collectAsState()
    val detail by dashboard.detailState.collectAsState()
    val power by dashboard.powerState.collectAsState()
    val taskLog by dashboard.taskLogState.collectAsState()
    val rrd by dashboard.rrdState.collectAsState()
    val appScope = rememberCoroutineScope()
    var selectedName by rememberSaveable { mutableStateOf(Section.OVERVIEW.name) }
    var returnSectionName by rememberSaveable { mutableStateOf(Section.OVERVIEW.name) }
    var appPanelOpen by remember { mutableStateOf(false) }
    var selectedGuestKey by rememberSaveable { mutableStateOf<String?>(null) }
    var requestedAppId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingConnection by rememberSaveable { mutableStateOf(false) }
    val selected = Section.entries.firstOrNull { it.name == selectedName } ?: Section.OVERVIEW
    LaunchedEffect(selected) { if (selected != Section.APPS) appPanelOpen = false }
    val selectedGuest = live.snapshot?.guests?.firstOrNull { "${it.type}-${it.vmid}" == selectedGuestKey }
    LaunchedEffect(selectedGuestKey, selectedGuest?.vmid) {
        if (selectedGuest != null) dashboard.loadDetail(selectedGuest)
    }
    BackHandler(enabled = selectedGuestKey != null) { selectedGuestKey = null }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val savedConfig = config
    if (savedConfig == null) {
        ProxDashTheme(settings.theme, settings.palette) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {} }
        return
    }
    if (!savedConfig.completed || editingConnection) {
        SetupWizard(savedConfig, repository, connectionStore, tester, backgroundBudget, effectsRuntime.visible,
            editingConnection,
            onDone = { editingConnection = false }, onCancel = { editingConnection = false })
        return
    }
    if (savedConfig.kind == ServerKind.LINUX) {
        ProxDashTheme(settings.theme, settings.palette) {
            CompositionLocalProvider(LocalMotionPolicy provides motion) {
                LinuxHome(savedConfig, connectionStore, settings, effectsRuntime.visible,
                    onEdit = { editingConnection = true },
                    onOrientation = { choice -> appScope.launch { repository.setOrientation(choice) } },
                    onTheme = { choice -> appScope.launch { repository.setTheme(choice) } },
                    onPalette = { choice -> appScope.launch { repository.setPalette(choice) } })
            }
        }
        return
    }

    ProxDashTheme(settings.theme, settings.palette) {
        CompositionLocalProvider(LocalMotionPolicy provides motion) {
        Box(Modifier.fillMaxSize()) {
        LiveBackground(backgroundBudget, effectsRuntime.visible, settings.palette)
        Surface(Modifier.fillMaxSize(), color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground) {
            if (landscape) {
                Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    NavigationRail(selected, onSelect = { selectedName = it.name; selectedGuestKey = null })
                    Page(selected, settings, repository, savedConfig, connectionStore, live, selectedGuest, detail,
                        power, onPower = { target, action -> appScope.launch { dashboard.runPower(target, action) } },
                        taskLog, onTaskLog = { upid -> appScope.launch { dashboard.loadTaskLog(upid) } },
                        rrd, onLoadHistory = { range, guest, storage -> appScope.launch { dashboard.loadHistory(range, guest, storage) } },
                        onSelectGuest = { selectedGuestKey = "${it.type}-${it.vmid}" }, onGuestBack = { selectedGuestKey = null },
                        onEditConnection = { editingConnection = true },
                        requestedAppId, onAppConsumed = { requestedAppId = null },
                        onOpenApp = { requestedAppId = it; selectedName = Section.APPS.name },
                        effectsTier = effectsTier, onAppPanelVisibility = { appPanelOpen = it },
                        modifier = Modifier.weight(1f))
                }
            } else {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Page(selected, settings, repository, savedConfig, connectionStore, live, selectedGuest, detail,
                        power, onPower = { target, action -> appScope.launch { dashboard.runPower(target, action) } },
                        taskLog, onTaskLog = { upid -> appScope.launch { dashboard.loadTaskLog(upid) } },
                        rrd, onLoadHistory = { range, guest, storage -> appScope.launch { dashboard.loadHistory(range, guest, storage) } },
                        onSelectGuest = { selectedGuestKey = "${it.type}-${it.vmid}" }, onGuestBack = { selectedGuestKey = null },
                        onEditConnection = { editingConnection = true },
                        requestedAppId, onAppConsumed = { requestedAppId = null },
                        onOpenApp = { requestedAppId = it; selectedName = Section.APPS.name },
                        effectsTier = effectsTier, onAppPanelVisibility = { appPanelOpen = it },
                        modifier = Modifier.weight(1f))
                    BottomNavigation(selected, onSelect = { selectedName = it.name; selectedGuestKey = null })
                }
            }
        }
        if (!appPanelOpen) SettingsCornerButton(selected == Section.SETTINGS,
            onClick = {
                if (selected == Section.SETTINGS) selectedName = returnSectionName
                else { returnSectionName = selectedName; selectedName = Section.SETTINGS.name }
                selectedGuestKey = null
            }, Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(top = 12.dp, end = 16.dp))
        }
        }
    }
}

@Composable
private fun NavigationRail(selected: Section, onSelect: (Section) -> Unit) {
    Column(
        Modifier.width(132.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.62f))
            .padding(vertical = 8.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("PD", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Section.entries.filter { it != Section.SETTINGS }.forEach { item ->
            NavItem(item, item == selected, onSelect, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun BottomNavigation(selected: Section, onSelect: (Section) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.62f))
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Section.entries.filter { it != Section.SETTINGS }.forEach { item ->
            NavItem(item, item == selected, onSelect, Modifier.weight(1f),
                if (item == Section.STATISTICS) "Stats" else item.title)
        }
    }
}

@Composable
private fun SettingsCornerButton(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val fill = if (selected) MaterialTheme.colorScheme.primaryContainer else
        MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.size(52.dp).background(fill, CircleShape)
        .semantics { contentDescription = "Settings" }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(24.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.25f
            drawCircle(ink, radius, center, style = Stroke(width = 2.2.dp.toPx()))
            drawCircle(ink, size.minDimension * 0.07f, center)
            repeat(8) { index ->
                val angle = index * (Math.PI / 4.0)
                val a = (size.minDimension * 0.35f)
                val b = (size.minDimension * 0.47f)
                drawLine(ink, Offset(center.x + kotlin.math.cos(angle).toFloat() * a,
                    center.y + kotlin.math.sin(angle).toFloat() * a),
                    Offset(center.x + kotlin.math.cos(angle).toFloat() * b,
                        center.y + kotlin.math.sin(angle).toFloat() * b),
                    strokeWidth = 2.2.dp.toPx())
            }
        }
    }
}

@Composable
private fun NavItem(item: Section, selected: Boolean, onSelect: (Section) -> Unit, modifier: Modifier, label: String = item.title) {
    val duration = LocalMotionPolicy.current.durationMs
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        animationSpec = tween(duration), label = "navigation pill")
    TextButton(onClick = { onSelect(item) }, modifier = modifier.height(52.dp), contentPadding = PaddingValues(0.dp)) {
        Column(
            Modifier.fillMaxWidth().background(container, RoundedCornerShape(20.dp)).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NavIcon(item)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun NavIcon(section: Section) {
    val ink = MaterialTheme.colorScheme.primary
    val cutout = MaterialTheme.colorScheme.surfaceContainer
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        val line = 2f * u
        when (section) {
            Section.OVERVIEW -> for (x in listOf(2f, 13f)) for (y in listOf(2f, 13f)) {
                drawRoundRect(ink, Offset(x * u, y * u), Size(9 * u, 9 * u), CornerRadius(2 * u))
            }
            Section.PROXMOX -> for (y in listOf(3f, 10f, 17f)) {
                drawRoundRect(ink, Offset(2 * u, y * u), Size(20 * u, 5 * u), CornerRadius(1.5f * u))
                drawCircle(cutout, u, Offset(5 * u, (y + 2.5f) * u))
            }
            Section.VMS -> {
                drawRoundRect(ink, Offset(2 * u, 3 * u), Size(14 * u, 13 * u), CornerRadius(2 * u), style = Stroke(line))
                drawRoundRect(ink, Offset(8 * u, 9 * u), Size(14 * u, 13 * u), CornerRadius(2 * u), style = Stroke(line))
            }
            Section.STATISTICS -> {
                drawLine(ink, Offset(2 * u, 22 * u), Offset(22 * u, 22 * u), line)
                drawRoundRect(ink, Offset(3 * u, 13 * u), Size(4 * u, 8 * u), CornerRadius(u))
                drawRoundRect(ink, Offset(10 * u, 8 * u), Size(4 * u, 13 * u), CornerRadius(u))
                drawRoundRect(ink, Offset(17 * u, 3 * u), Size(4 * u, 18 * u), CornerRadius(u))
            }
            Section.APPS -> for (x in listOf(3f, 13f)) for (y in listOf(3f, 13f)) {
                drawRoundRect(ink, Offset(x * u, y * u), Size(8 * u, 8 * u), CornerRadius(2 * u), style = Stroke(line))
            }
            Section.SETTINGS -> {
                drawCircle(ink, 7 * u, Offset(12 * u, 12 * u), style = Stroke(line))
                drawCircle(ink, 2.5f * u, Offset(12 * u, 12 * u))
                for (angle in 0..7) {
                    val radians = angle * Math.PI / 4
                    val dx = kotlin.math.cos(radians).toFloat()
                    val dy = kotlin.math.sin(radians).toFloat()
                    drawLine(ink, Offset((12 + 8 * dx) * u, (12 + 8 * dy) * u),
                        Offset((12 + 11 * dx) * u, (12 + 11 * dy) * u), line)
                }
            }
        }
    }
}

@Composable
private fun Page(
    section: Section, settings: AppSettings, repository: SettingsRepository,
    config: ServerConfig, connectionStore: ConnectionStore, live: DashboardState,
    selectedGuest: GuestSnapshot?, detail: GuestDetailState,
    power: PowerProgress?, onPower: (PowerTarget, PowerAction) -> Unit,
    taskLog: TaskLogState, onTaskLog: (String) -> Unit,
    rrd: RrdState, onLoadHistory: (HistoryRange, GuestSnapshot?, String?) -> Unit,
    onSelectGuest: (GuestSnapshot) -> Unit, onGuestBack: () -> Unit,
    onEditConnection: () -> Unit, requestedAppId: String?, onAppConsumed: () -> Unit,
    onOpenApp: (String) -> Unit, effectsTier: EffectsTier,
    onAppPanelVisibility: (Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    if (section == Section.VMS && selectedGuest != null) {
        GuestDetailPage(selectedGuest, config.nodeName, detail, live.history, power, onPower, onGuestBack, modifier)
        return
    }
    if (section == Section.APPS) {
        AppsPage(config, connectionStore, live, power, onPower, requestedAppId, onAppConsumed,
            onAppPanelVisibility, modifier)
        return
    }
    val scope = rememberCoroutineScope()
    val listState = remember(section) { LazyListState() }
    LazyColumn(
        modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            if (section == Section.OVERVIEW) OverviewHero(config, live)
            else Text(section.title, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 34.sp), fontWeight = FontWeight.Light)
        }
        if (section == Section.SETTINGS) {
            item { SettingsIntro() }
            item {
                SettingsCard("Proxmox connection", "${config.displayName} · ${config.nodeName}") {
                    Text("Last tested: ${config.lastActive?.name?.lowercase() ?: "none"}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onEditConnection) { Text("Edit connection") }
                }
            }
            item {
                ChoiceCard("Address mode", "Auto uses local first, then remote on network failure.",
                    AddressMode.entries.map { it to it.name.lowercase() }, config.addressMode,
                    onChoose = { scope.launch { connectionStore.setAddressMode(it) } })
            }
            item {
                ChoiceCard("Orientation", "Choose how ProxDash sits on your screen.",
                    OrientationChoice.entries.map { it to it.displayName() }, settings.orientation,
                    onChoose = { scope.launch { repository.setOrientation(it) } })
            }
            item {
                ToggleCard("Keep screen on", "Prevent the display from timing out while ProxDash is open.",
                    settings.keepScreenOn) { scope.launch { repository.setKeepScreenOn(it) } }
            }
            item {
                ChoiceCard("Dim after inactivity", "Lower brightness after no touch activity; the screen stays on.",
                    listOf(0 to "Off", 1 to "1 min", 5 to "5 min", 10 to "10 min", 30 to "30 min"),
                    settings.dimAfterMinutes, onChoose = { scope.launch { repository.setDimAfterMinutes(it) } })
            }
            item {
                ToggleCard("Immersive full screen", "Hide system bars; swipe from an edge to reveal them.",
                    settings.immersive) { scope.launch { repository.setImmersive(it) } }
            }
            item {
                ChoiceCard("Theme", "Choose the display brightness and system behavior.",
                    ThemeChoice.entries.map { it to it.displayName() }, settings.theme,
                    onChoose = { scope.launch { repository.setTheme(it) } })
            }
            item {
                ChoiceCard("Colour palette", "Pantone-inspired tones, or your Android system colours.",
                    PaletteChoice.entries.filter { it != PaletteChoice.MATERIAL_YOU || android.os.Build.VERSION.SDK_INT >= 31 }
                        .map { it to it.displayName() }, settings.palette,
                    onChoose = { scope.launch { repository.setPalette(it) } })
            }
            item {
                ChoiceCard("Live background", "Soft palette colours drift behind the dashboard.",
                    BackgroundChoice.entries.map { it to it.displayName() }, settings.background,
                    onChoose = { scope.launch { repository.setBackground(it) } })
            }
            item {
                ChoiceCard("Effects quality", "Auto adapts to memory, battery and frame times. Current: ${effectsTier.name.lowercase()}.",
                    EffectsChoice.entries.map { it to it.displayName() }, settings.effects,
                    onChoose = { scope.launch { repository.setEffects(it) } })
            }
            item {
                ChoiceCard("Animations", "Off also follows Android's remove-animations setting.",
                    AnimationChoice.entries.map { it to it.displayName() }, settings.animations,
                    onChoose = { scope.launch { repository.setAnimations(it) } })
            }
            item {
                ChoiceCard("Refresh interval", "How often live data updates.",
                    listOf(2 to "2 s", 5 to "5 s", 10 to "10 s", 30 to "30 s", 60 to "60 s"),
                    settings.refreshSeconds, onChoose = { scope.launch { repository.setRefreshSeconds(it) } })
            }
        } else {
            if (section == Section.OVERVIEW) {
                item { OverviewStatus(config, live) }
                if (live.snapshot != null) {
                    item { OverviewMetrics(live) }
                }
                item { FavoriteApps(onOpenApp) }
                item {
                    ChoiceCard("Address mode", "Choose local, remote, or automatic switching.",
                        AddressMode.entries.map { it to it.name.lowercase() }, config.addressMode,
                        onChoose = { scope.launch { connectionStore.setAddressMode(it) } })
                }
            }
            if (section == Section.PROXMOX) {
                item { OverviewStatus(config, live) }
                if (live.snapshot != null) {
                    item { ProxmoxHostDetails(config.nodeName, live, power, onPower) }
                    item { HostIoCard(live) }
                    item { ClusterCard(live) }
                    item { DiskHealthCard(live) }
                    item { StorageCard(live) }
                    item { RecentTasksCard(live, taskLog, onTaskLog) }
                }
            } else if (section == Section.VMS) {
                item { OverviewStatus(config, live) }
                val guests = live.snapshot?.guests
                if (guests != null) {
                    if (guests.isEmpty()) item { SettingsCard("No guests", "Proxmox returned no VMs or containers.") {} }
                    items(guests, key = { "${it.type}-${it.vmid}" }) { guest ->
                        GuestCard(guest, live.history, onClick = { onSelectGuest(guest) })
                    }
                }
            } else if (section == Section.STATISTICS) {
                item { StatisticsContent(config.nodeName, live, rrd, onLoadHistory) }
            }
        }
    }
}

@Composable
private fun OverviewHero(config: ServerConfig, live: DashboardState) {
    val state = when {
        live.stale -> "Last known data"
        live.snapshot != null -> "Connected"
        live.loading -> "Connecting"
        else -> "Unavailable"
    }
    Column(Modifier.fillMaxWidth().padding(end = 72.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(DateFormat.getDateInstance(DateFormat.FULL).format(Date()),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Your server, at a glance", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 38.sp),
            fontWeight = FontWeight.Light)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(config.displayName, color = MaterialTheme.colorScheme.onBackground)
            Text(state, Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 5.dp),
                color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun OverviewStatus(config: ServerConfig, live: DashboardState) {
    val snapshot = live.snapshot
    SettingsCard(config.displayName, "Node: ${config.nodeName}") {
        Text(when {
            live.stale -> "Offline · last known data"
            snapshot != null -> "Online · ${snapshot.endpoint.name.lowercase()} address"
            live.loading -> "Connecting…"
            else -> "Unavailable"
        }, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        if (snapshot != null) {
            Text("Updated ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(snapshot.updatedAtMillis))}",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        live.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun OverviewMetrics(live: DashboardState) {
    val snapshot = live.snapshot ?: return
    SettingsCard("At a glance", "Live node status and guest counts") {
        val host = snapshot.host
        MetricGauge("CPU", host.cpuFraction, host.cpuFraction?.let { String.format(Locale.getDefault(), "%.1f%%", it * 100) } ?: "No data")
        MetricGauge("Memory", host.memory.used?.toDouble()?.div(host.memory.total?.takeIf { it > 0 }?.toDouble() ?: Double.NaN), usageText(host.memory.used, host.memory.total))
        MetricGauge("Root storage", host.rootDisk.used?.toDouble()?.div(host.rootDisk.total?.takeIf { it > 0 }?.toDouble() ?: Double.NaN), usageText(host.rootDisk.used, host.rootDisk.total))
        Text("Uptime · ${host.uptimeSeconds?.let { "${it / 86_400}d ${(it % 86_400) / 3_600}h" } ?: "No data"}")
        Text("Guests · ${snapshot.runningGuests} running · ${snapshot.stoppedGuests} stopped")
    }
    SettingsCard("CPU trend", "${live.history.size} recent live samples · newest at ${DateFormat.getTimeInstance().format(Date(snapshot.updatedAtMillis))}") {
        CpuMiniGraph(live.history)
    }
}

@Composable
private fun MetricGauge(label: String, fraction: Double?, value: String) {
    Text("$label · $value")
    val valid = fraction?.takeIf { it.isFinite() && it >= 0.0 }
    val track = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.primary
    val duration = LocalMotionPolicy.current.durationMs
    val animated by animateFloatAsState(valid?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f,
        animationSpec = tween(duration), label = "$label gauge")
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
        if (valid != null) drawRoundRect(ink, size = Size(size.width * animated, size.height),
            cornerRadius = CornerRadius(size.height / 2))
    }
}

@Composable
private fun CpuMiniGraph(history: List<com.proxdash.data.LiveSnapshot>) {
    MiniGraph(history.map { sample -> sample.updatedAtMillis to sample.host.cpuFraction })
}

@Composable
private fun MiniGraph(rawPoints: List<Pair<Long, Double?>>, fixedMax: Double? = 1.0,
                      emptyMessage: String = "Waiting for another live sample",
                      valueLabel: (Double?) -> String = { value ->
                          if (value == null) "No data" else if (fixedMax == 1.0) String.format(Locale.getDefault(), "%.1f%%", value * 100)
                          else String.format(Locale.getDefault(), "%.2f", value)
                      }) {
    val points = remember(rawPoints) { chartSamples(rawPoints.map { (time, value) ->
        time to value?.takeIf { it.isFinite() && it >= 0.0 }
    }) }
    if (points.isEmpty()) { Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant); return }
    val continuous = points.zipWithNext().any { (a, b) -> a.second != null && b.second != null }
    var selected by remember(points) { mutableStateOf<Pair<Long, Double?>?>(null) }
    val ink = MaterialTheme.colorScheme.primary
    val baseline = MaterialTheme.colorScheme.outlineVariant
    val scale = fixedMax ?: points.mapNotNull { it.second }.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    val durationMs = LocalMotionPolicy.current.durationMs
    val reveal = remember { Animatable(1f) }
    LaunchedEffect(points.lastOrNull()?.first, durationMs) {
        if (durationMs == 0) reveal.snapTo(1f) else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(durationMs))
        }
    }
    Canvas(Modifier.fillMaxWidth().height(88.dp).pointerInput(points) {
        detectTapGestures { offset ->
            val first = points.first().first
            val duration = (points.last().first - first).coerceAtLeast(1L)
            val tappedTime = first + (duration * (offset.x / size.width.coerceAtLeast(1))).toLong()
            selected = points.minByOrNull { kotlin.math.abs(it.first - tappedTime) }
        }
    }) {
        drawLine(baseline, Offset(0f, size.height), Offset(size.width, size.height))
        val first = points.first().first
        val duration = (points.last().first - first).coerceAtLeast(1L)
        val revealedX = size.width * reveal.value
        points.zipWithNext().forEach { (a, b) ->
            val aValue = a.second ?: return@forEach
            val bValue = b.second ?: return@forEach
            val x1 = ((a.first - first).toDouble() / duration * size.width).toFloat()
            val x2 = ((b.first - first).toDouble() / duration * size.width).toFloat()
            if (x1 > revealedX) return@forEach
            val y1 = size.height * (1f - (aValue / scale).coerceIn(0.0, 1.0).toFloat())
            val y2 = size.height * (1f - (bValue / scale).coerceIn(0.0, 1.0).toFloat())
            val drawnX2 = minOf(x2, revealedX)
            val drawnY2 = if (x2 > x1) y1 + (y2 - y1) * ((drawnX2 - x1) / (x2 - x1)) else y2
            drawLine(ink, Offset(x1, y1), Offset(drawnX2, drawnY2), strokeWidth = 3.dp.toPx())
        }
        selected?.let { (time, value) ->
            val x = ((time - first).toDouble() / duration * size.width).toFloat().coerceIn(0f, size.width)
            drawLine(baseline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            if (value != null) drawCircle(ink, 5.dp.toPx(), Offset(x,
                size.height * (1f - (value / scale).coerceIn(0.0, 1.0).toFloat())))
        }
    }
    if (!continuous) Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
    selected?.let { (time, value) ->
        Text("${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(time))} · ${valueLabel(value)}",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun usageText(used: Long?, total: Long?): String =
    if (used == null || total == null) "No data"
    else String.format(Locale.getDefault(), "%.1f / %.1f GiB", used / 1_073_741_824.0, total / 1_073_741_824.0)

@Composable
private fun GuestCard(guest: GuestSnapshot, history: List<com.proxdash.data.LiveSnapshot>, onClick: (() -> Unit)? = null) {
    SettingsCard(guest.name, "${guest.type.uppercase()} · ${guest.vmid} · ${guest.status}${guest.tags.takeIf { it.isNotEmpty() }?.joinToString(prefix = " · ", separator = ", ") ?: ""}", onClick) {
        MetricGauge("CPU", guest.cpuFraction, guest.cpuFraction?.let { String.format(Locale.getDefault(), "%.1f%% of allocated vCPUs", it * 100) } ?: "No data")
        MetricGauge("Memory (host reported)", guest.memory.used?.toDouble()?.div(guest.memory.total?.takeIf { it > 0 }?.toDouble() ?: Double.NaN),
            usageText(guest.memory.used, guest.memory.total))
        Text("Network in / out · ${rateText(guest.networkInBytesPerSecond)} / ${rateText(guest.networkOutBytesPerSecond)}")
        Text("Disk read / write · ${rateText(guest.diskReadBytesPerSecond)} / ${rateText(guest.diskWriteBytesPerSecond)}")
        val samples = history.mapNotNull { it.guests.firstOrNull { sample -> sample.vmid == guest.vmid && sample.type == guest.type } }
        RateGauge("Network", guest.networkInBytesPerSecond, guest.networkOutBytesPerSecond,
            samples.mapNotNull { a -> a.networkInBytesPerSecond?.let { left -> a.networkOutBytesPerSecond?.let { right -> left + right } } })
        RateGauge("Disk IO", guest.diskReadBytesPerSecond, guest.diskWriteBytesPerSecond,
            samples.mapNotNull { a -> a.diskReadBytesPerSecond?.let { left -> a.diskWriteBytesPerSecond?.let { right -> left + right } } })
        Text("Uptime · ${guest.uptimeSeconds?.let { "${it / 86_400}d ${(it % 86_400) / 3_600}h" } ?: "No data"}")
    }
}

@Composable
private fun RateGauge(label: String, first: Double?, second: Double?, history: List<Double>) {
    val total = first?.let { a -> second?.let { b -> a + b } }
    val peak = history.maxOrNull()?.takeIf { it > 0.0 }
    MetricGauge("$label rate", if (total != null && peak != null) total / peak else null,
        "${rateText(total)}${peak?.let { " / recent peak ${rateText(it)}" } ?: " · no scale yet"}")
}

@Composable
private fun GuestDetailPage(guest: GuestSnapshot, fallbackNode: String, state: GuestDetailState, history: List<com.proxdash.data.LiveSnapshot>, power: PowerProgress?, onPower: (PowerTarget, PowerAction) -> Unit, onBack: () -> Unit, modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { TextButton(onClick = onBack) { Text("← All VMs") } }
        item { Text(guest.name, style = MaterialTheme.typography.headlineLarge) }
        item { GuestCard(guest, history) }
        item {
            SettingsCard("CPU trend", "Live samples · percent of allocated vCPUs") {
                MiniGraph(history.map { sample -> sample.updatedAtMillis to sample.guests.firstOrNull { it.vmid == guest.vmid && it.type == guest.type }?.cpuFraction })
            }
        }
        item {
            SettingsCard("Memory trend", "Live used / allocated · host reported") {
                MiniGraph(history.map { sample ->
                    val usage = sample.guests.firstOrNull { it.vmid == guest.vmid && it.type == guest.type }?.memory
                    sample.updatedAtMillis to usage?.used?.toDouble()?.div(usage.total?.takeIf { it > 0 }?.toDouble() ?: Double.NaN)
                })
            }
        }
        item {
            SettingsCard("Network trend", "Combined ingress and egress · ${rateText(guest.networkInBytesPerSecond?.let { a -> guest.networkOutBytesPerSecond?.let { b -> a + b } })} now") {
                MiniGraph(history.map { sample ->
                    val g = sample.guests.firstOrNull { it.vmid == guest.vmid && it.type == guest.type }
                    sample.updatedAtMillis to g?.networkInBytesPerSecond?.let { a -> g.networkOutBytesPerSecond?.let { b -> a + b } }
                }, fixedMax = null, valueLabel = ::rateText)
            }
        }
        item {
            SettingsCard("Disk IO trend", "Combined reads and writes · ${rateText(guest.diskReadBytesPerSecond?.let { a -> guest.diskWriteBytesPerSecond?.let { b -> a + b } })} now") {
                MiniGraph(history.map { sample ->
                    val g = sample.guests.firstOrNull { it.vmid == guest.vmid && it.type == guest.type }
                    sample.updatedAtMillis to g?.diskReadBytesPerSecond?.let { a -> g.diskWriteBytesPerSecond?.let { b -> a + b } }
                }, fixedMax = null, valueLabel = ::rateText)
            }
        }
        item {
            val target = PowerTarget(guest.node ?: fallbackNode, guest.type, guest.vmid)
            val status = state.detail?.status ?: guest.status
            val actions = when (status) {
                "stopped" -> listOf(PowerAction.START)
                "running" -> listOf(PowerAction.SHUTDOWN, PowerAction.REBOOT, PowerAction.STOP, PowerAction.RESET)
                else -> emptyList()
            }
            PowerControls(target, power, actions, state.loading || state.detail == null || state.detail.lock != null, onPower)
        }
        when {
            state.guestKey != "${guest.type}-${guest.vmid}" || state.loading ->
                item { SettingsCard("Details", "Loading current status…") {} }
            state.error != null -> item { SettingsCard("Details unavailable", state.error) {} }
            state.detail != null -> {
                item {
                    val detail = state.detail
                    SettingsCard("Current status", "Reported by Proxmox") {
                        Text("State · ${detail.status ?: "No data"}")
                        Text("Lock · ${detail.lock ?: "None reported"}")
                        Text("CPU · ${detail.cpuFraction?.let { String.format(Locale.getDefault(), "%.1f%% of allocated vCPUs", it * 100) } ?: "No data"}")
                        Text("Memory · ${usageText(detail.memory.used, detail.memory.total)} (host reported)")
                        Text("Uptime · ${detail.uptimeSeconds?.let { "${it / 86_400}d ${(it % 86_400) / 3_600}h" } ?: "No data"}")
                    }
                }
                item {
                    val detail = state.detail
                    SettingsCard("Configuration", "Available guest settings") {
                        Text("Cores · ${detail.cores?.toString() ?: "No data"}")
                        Text("OS type · ${detail.osType ?: "No data"}")
                    }
                }
                item {
                    val snapshots = state.detail.snapshots
                    SettingsCard("Snapshots", when {
                        snapshots == null -> "Unavailable or no permission"
                        snapshots.isEmpty() -> "No snapshots reported"
                        else -> "${snapshots.size} reported"
                    }) { snapshots?.forEach { Text(it) } }
                }
                item {
                    val tasks = state.detail.tasks
                    SettingsCard("Recent VM tasks", when {
                        tasks == null -> "Unavailable or no permission"
                        tasks.isEmpty() -> "No recent tasks"
                        else -> "${tasks.size} reported"
                    }) { tasks?.forEach { Text("${it.type ?: "Task"} · ${it.status ?: "status unknown"}") } }
                }
                if (guest.type == "qemu") item {
                    val agent = state.detail.agent
                    SettingsCard("QEMU guest agent", if (agent == null) "Unavailable or not running" else "Reported by the guest") {
                        if (agent != null) {
                            Text("OS · ${agent.os ?: "No data"}")
                            Text("IP addresses · ${agent.addresses.takeIf { it.isNotEmpty() }?.joinToString() ?: "No data"}")
                            agent.filesystems.forEach { fs -> Text("${fs.mountpoint} · ${usageText(fs.usedBytes, fs.totalBytes)}") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PowerControls(target: PowerTarget, progress: PowerProgress?, actions: List<PowerAction>, locked: Boolean,
                          onPower: (PowerTarget, PowerAction) -> Unit) {
    var pending by remember { mutableStateOf<PowerAction?>(null) }
    var typedNode by remember { mutableStateOf("") }
    val busy = progress?.state in setOf("Submitting", "Running")
    SettingsCard(if (target.isHost) "Host power" else "Power actions",
        if (target.isHost) "Shutdown and reboot will make the host unreachable." else if (locked) "Actions wait for unlocked current status." else "Confirm before changing guest power.") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEach { action ->
                TextButton(onClick = { typedNode = ""; pending = action }, enabled = !busy && !locked && target.node.isNotBlank()) {
                    Text(action.label)
                }
            }
            if (target.isHost) TextButton(onClick = {}, enabled = false) { Text("Power on · Coming soon") }
        }
        if (progress?.target == target) {
            Text("${progress.action.label} · ${progress.state}${progress.upid?.let { " · $it" } ?: ""}")
            progress.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    pending?.let { action ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text("${action.label} ${if (target.isHost) "host" else "guest ${target.vmid}"}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (target.isHost) "The host and its guests will become unreachable. Type ${target.node} to confirm."
                        else "Proxmox will ${action.label.lowercase()} this guest. A force stop or reset can lose unsaved work.")
                    if (target.isHost) OutlinedTextField(typedNode, onValueChange = { typedNode = it }, label = { Text("Node name") }, singleLine = true)
                }
            },
            confirmButton = {
                if (target.isHost) HoldConfirmButton(typedNode == target.node, action.label) {
                    pending = null; onPower(target, action)
                } else TextButton(onClick = { pending = null; onPower(target, action) }) {
                    Text("Confirm ${action.label}")
                }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
}

@Composable
private fun HoldConfirmButton(enabled: Boolean, label: String, onConfirmed: () -> Unit) {
    val fill = remember { Animatable(0f) }
    val duration = if (LocalMotionPolicy.current.durationMs == 0) 1000 else 1200
    Box(Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (enabled) 0.8f else 0.35f),
        RoundedCornerShape(20.dp)).pointerInput(enabled, duration) {
        detectTapGestures(onPress = {
            if (enabled) {
                coroutineScope {
                    val hold = launch {
                        fill.animateTo(1f, tween(duration))
                        onConfirmed()
                    }
                    tryAwaitRelease()
                    hold.cancel()
                    fill.snapTo(0f)
                }
            }
        })
    }.padding(horizontal = 18.dp, vertical = 12.dp)) {
        Column {
            Text("Hold to $label", color = MaterialTheme.colorScheme.onPrimaryContainer)
            LinearProgressIndicator(progress = { fill.value }, modifier = Modifier.width(112.dp))
        }
    }
}

@Composable
private fun ProxmoxHostDetails(node: String, live: DashboardState, power: PowerProgress?, onPower: (PowerTarget, PowerAction) -> Unit) {
    val host = live.snapshot?.host ?: return
    SettingsCard("Host details", "Reported by ${live.snapshot.updatedAtMillis.let { DateFormat.getTimeInstance().format(Date(it)) }}") {
        Text("Version · ${host.pveVersion ?: "No data"}")
        Text("Kernel · ${host.kernelVersion ?: "No data"}")
        Text("CPU · ${host.cpuModel ?: "No data"}${host.cpuThreads?.let { " · $it threads" } ?: ""}")
        Text("Usage · ${host.cpuFraction?.let { String.format(Locale.getDefault(), "%.1f%%", it * 100) } ?: "No data"}")
        Text("Load average · ${host.loadAverage.takeIf { it.isNotEmpty() }?.joinToString(" / ") { value -> value?.let { String.format(Locale.getDefault(), "%.2f", it) } ?: "—" } ?: "No data"}")
        Text("Memory · ${usageText(host.memory.used, host.memory.total)}")
        Text("Swap · ${usageText(host.swap.used, host.swap.total)}")
        Text("Root storage · ${usageText(host.rootDisk.used, host.rootDisk.total)}")
        Text("Uptime · ${host.uptimeSeconds?.let { "${it / 86_400}d ${(it % 86_400) / 3_600}h" } ?: "No data"}")
        PowerControls(PowerTarget(node), power, listOf(PowerAction.SHUTDOWN, PowerAction.REBOOT), false, onPower)
    }
}

@Composable
private fun HostIoCard(live: DashboardState) {
    val point = live.snapshot?.hostRrd
    SettingsCard("Host network and disk IO", point?.let { "Proxmox RRD · ${DateFormat.getDateTimeInstance().format(Date(it.timeMillis))}" }
        ?: "Proxmox RRD unavailable") {
        Text("Network in / out · ${rateText(point?.value("netin"))} / ${rateText(point?.value("netout"))}")
        Text("Disk read / write · ${rateText(point?.value("diskread"))} / ${rateText(point?.value("diskwrite"))}")
    }
}

@Composable
private fun ClusterCard(live: DashboardState) {
    val cluster = live.snapshot?.cluster
    SettingsCard("Cluster status", cluster?.name ?: "No cluster name reported") {
        Text("Quorum · ${when (cluster?.quorate) { true -> "yes"; false -> "no"; null -> "No data" }}")
        Text("Nodes online · ${cluster?.onlineNodes?.toString() ?: "No data"} / ${cluster?.totalNodes?.toString() ?: "No data"}")
    }
}

@Composable
private fun DiskHealthCard(live: DashboardState) {
    val disks = live.snapshot?.disks
    SettingsCard("Physical disks", when {
        disks == null -> "Disk list unavailable or permission denied"
        disks.isEmpty() -> "No physical disks reported"
        else -> "${disks.size} disks reported"
    }) {
        disks?.forEach { disk ->
            Text("${disk.name} · ${disk.model ?: "model unknown"}", fontWeight = FontWeight.SemiBold)
            Text("${formatBytes(disk.size)} · health ${disk.health ?: "not reported"}${disk.wearout?.let { " · wearout $it%" } ?: ""}")
        }
    }
}

@Composable
private fun StorageCard(live: DashboardState) {
    val snapshot = live.snapshot ?: return
    SettingsCard("Storage pools", snapshot.storageUpdatedAtMillis?.let { "Updated ${DateFormat.getTimeInstance().format(Date(it))}" } ?: "Storage data unavailable") {
        val pools = snapshot.storage
        if (pools == null) Text("No storage data or permission to read it.")
        else if (pools.isEmpty()) Text("No storage pools reported.")
        else pools.forEach { pool ->
            Text("${pool.name} · ${pool.type ?: "Unknown type"} · ${when (pool.active) { true -> "active"; false -> "inactive"; null -> "status unknown" }}",
                fontWeight = FontWeight.SemiBold)
            Text("${usageText(pool.usage.used, pool.usage.total)} · ${pool.content ?: "content unknown"}",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecentTasksCard(live: DashboardState, taskLog: TaskLogState, onTaskLog: (String) -> Unit) {
    val snapshot = live.snapshot ?: return
    SettingsCard("Recent tasks", snapshot.tasksUpdatedAtMillis?.let { "Updated ${DateFormat.getTimeInstance().format(Date(it))}" } ?: "Task data unavailable") {
        val tasks = snapshot.tasks
        if (tasks == null) Text("No task data or permission to read it.")
        else if (tasks.isEmpty()) Text("No recent tasks reported.")
        else tasks.forEach { task ->
            TextButton(onClick = { onTaskLog(task.upid) }) {
                Text("${task.type ?: "Task"}${task.id?.let { " · $it" } ?: ""} · ${task.status ?: "status unknown"} · View log")
            }
        }
        taskLog.upid?.let { upid ->
            Text("Task log · $upid", fontWeight = FontWeight.SemiBold)
            if (taskLog.loading) Text("Loading log…")
            taskLog.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            taskLog.lines?.forEach { Text(it) }
        }
    }
}

private fun rateText(bytesPerSecond: Double?): String = when {
    bytesPerSecond == null -> "No data"
    bytesPerSecond >= 1_048_576 -> String.format(Locale.getDefault(), "%.1f MiB/s", bytesPerSecond / 1_048_576)
    bytesPerSecond >= 1_024 -> String.format(Locale.getDefault(), "%.1f KiB/s", bytesPerSecond / 1_024)
    else -> String.format(Locale.getDefault(), "%.0f B/s", bytesPerSecond)
}

private enum class StatsTab(val label: String) { HOST("Host"), PER_VM("Per VM"), STORAGE("Storage"), NETWORK("Network") }

@Composable
private fun StatisticsContent(node: String, live: DashboardState, rrd: RrdState,
                              onLoadHistory: (HistoryRange, GuestSnapshot?, String?) -> Unit) {
    val snapshot = live.snapshot
    var tabName by rememberSaveable { mutableStateOf(StatsTab.HOST.name) }
    var rangeName by rememberSaveable { mutableStateOf(HistoryRange.LIVE.name) }
    var guestKey by rememberSaveable { mutableStateOf<String?>(null) }
    var storageName by rememberSaveable { mutableStateOf<String?>(null) }
    val tab = StatsTab.entries.firstOrNull { it.name == tabName } ?: StatsTab.HOST
    val range = HistoryRange.entries.firstOrNull { it.name == rangeName } ?: HistoryRange.LIVE
    val guest = snapshot?.guests?.firstOrNull { "${it.type}-${it.vmid}" == guestKey } ?: snapshot?.guests?.firstOrNull()
    val storage = snapshot?.storage?.firstOrNull { it.name == storageName } ?: snapshot?.storage?.firstOrNull()
    val path = when (tab) {
        StatsTab.PER_VM -> guest?.let { "nodes/${it.node ?: node}/${it.type}/${it.vmid}/rrddata" }
        StatsTab.STORAGE -> storage?.let { "nodes/$node/storage/${it.name}/rrddata" }
        else -> "nodes/$node/rrddata"
    }
    LaunchedEffect(range, path, snapshot?.endpoint) {
        if (range != HistoryRange.LIVE && path != null) onLoadHistory(range,
            if (tab == StatsTab.PER_VM) guest else null,
            if (tab == StatsTab.STORAGE) storage?.name else null)
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsTab.entries.forEach { choice ->
                FilterChip(selected = tab == choice, onClick = { tabName = choice.name }, label = { Text(choice.label) })
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryRange.entries.forEach { choice ->
                FilterChip(selected = range == choice, onClick = { rangeName = choice.name }, label = { Text(choice.label) })
            }
        }
        if (snapshot == null) {
            SettingsCard("No live data", "Connect to Proxmox to see statistics.") {}
            return@Column
        }
        val historical = if (rrd.path == path && rrd.range == range) rrd.points else null
        fun chart(livePoints: List<Pair<Long, Double?>>, rrdPoints: List<Pair<Long, Double?>>): List<Pair<Long, Double?>> =
            if (range == HistoryRange.LIVE) livePoints else if (historical != null) stitchHistory(rrdPoints, livePoints) else emptyList()
        if (range != HistoryRange.LIVE) {
            when {
                rrd.path != path || rrd.range != range || rrd.loading -> Text("Loading ${range.label.lowercase()} history…")
                rrd.error != null -> Text(rrd.error, color = MaterialTheme.colorScheme.error)
                historical.isNullOrEmpty() -> Text("No history returned for this range.")
                else -> Text("${historical.size} Proxmox RRD points · latest ${DateFormat.getDateTimeInstance().format(Date(historical.last().timeMillis))}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else Text("Live samples · latest ${DateFormat.getTimeInstance().format(Date(snapshot.updatedAtMillis))}",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (tab) {
            StatsTab.HOST -> {
                val cpu = chart(live.history.map { it.updatedAtMillis to it.host.cpuFraction }, historical?.map { it.timeMillis to it.value("cpu") }.orEmpty())
                StatsChart("Host CPU", "Current: ${snapshot.host.cpuFraction?.let { String.format(Locale.getDefault(), "%.1f%%", it * 100) } ?: "No data"}", cpu)
                val mem = chart(live.history.map { it.updatedAtMillis to ratio(it.host.memory.used?.toDouble(), it.host.memory.total?.toDouble()) },
                    historical?.map { it.timeMillis to ratio(it.value("mem"), it.value("maxmem")) }.orEmpty())
                StatsChart("Memory", "Current: ${usageText(snapshot.host.memory.used, snapshot.host.memory.total)}", mem)
                val swap = chart(live.history.map { it.updatedAtMillis to ratio(it.host.swap.used?.toDouble(), it.host.swap.total?.toDouble()) },
                    historical?.map { it.timeMillis to ratio(it.value("swap"), it.value("maxswap")) }.orEmpty())
                StatsChart("Swap", "Current: ${usageText(snapshot.host.swap.used, snapshot.host.swap.total)}", swap)
                val load = chart(live.history.map { it.updatedAtMillis to it.host.loadAverage.firstOrNull() }, historical?.map { it.timeMillis to it.value("loadavg") }.orEmpty())
                StatsChart("Load average · 1 minute", "Current: ${snapshot.host.loadAverage.firstOrNull()?.let { String.format(Locale.getDefault(), "%.2f", it) } ?: "No data"}", load, fixedMax = null)
                val io = live.history.mapNotNull { it.hostRrd }.distinctBy { it.timeMillis }
                StatsChart("Host disk read", "Latest RRD: ${rateText(snapshot.hostRrd?.value("diskread"))}",
                    chart(io.map { it.timeMillis to it.value("diskread") }, historical?.map { it.timeMillis to it.value("diskread") }.orEmpty()), null)
                StatsChart("Host disk write", "Latest RRD: ${rateText(snapshot.hostRrd?.value("diskwrite"))}",
                    chart(io.map { it.timeMillis to it.value("diskwrite") }, historical?.map { it.timeMillis to it.value("diskwrite") }.orEmpty()), null)
            }
            StatsTab.PER_VM -> {
                val guests = snapshot.guests
                val hostThreads = snapshot.host.cpuThreads
                val allocated = guests.mapNotNull { it.allocatedCores }.sum()
                SettingsCard("Allocation", "Guest vCPUs vs host threads") {
                    Text(if (hostThreads != null && hostThreads > 0) "$allocated allocated vCPUs / $hostThreads host threads" else "Host thread count unavailable")
                    Text("Guest RAM allocated · ${formatBytes(guests.mapNotNull { it.memory.total }.sum().takeIf { guests.any { g -> g.memory.total != null } })}")
                    Text("Physical RAM · ${formatBytes(snapshot.host.memory.total)}")
                }
                val cpuShares = if (hostThreads != null && hostThreads > 0) guests.mapNotNull { g ->
                    val fraction = g.cpuFraction
                    val cores = g.allocatedCores
                    if (fraction != null && cores != null) g.name to (fraction * cores / hostThreads) else null
                } else emptyList()
                ShareBar("CPU share of host", cpuShares, guests.size - cpuShares.size)
                val ramTotal = snapshot.host.memory.total
                val ramShares = if (ramTotal != null && ramTotal > 0) guests.mapNotNull { g ->
                    g.memory.used?.let { g.name to (it.toDouble() / ramTotal) }
                } else emptyList()
                ShareBar("RAM share of host", ramShares, guests.size - ramShares.size)
                SettingsCard("Top CPU consumers", "Current core equivalents = vCPU fraction × allocated cores") {
                    val ranked = guests.mapNotNull { g -> g.cpuFraction?.let { c -> g.allocatedCores?.let { g to c * it } } }
                        .sortedByDescending { it.second }.take(5)
                    if (ranked.isEmpty()) Text("No CPU data") else ranked.forEach { (g, cores) ->
                        Text("${g.name} · ${String.format(Locale.ROOT, "%.2f", cores)} cores")
                    }
                }
                SettingsCard("Top RAM consumers", "Current host reported usage") {
                    val ranked = guests.filter { it.memory.used != null }.sortedByDescending { it.memory.used }.take(5)
                    if (ranked.isEmpty()) Text("No memory data") else ranked.forEach { g -> Text("${g.name} · ${formatBytes(g.memory.used)}") }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    guests.forEach { g -> FilterChip(selected = guest == g, onClick = { guestKey = "${g.type}-${g.vmid}" }, label = { Text(g.name) }) }
                }
                if (guest != null) {
                    SettingsCard("${guest.name} · ${guest.type.uppercase()} ${guest.vmid}", "Current usage") {
                        Text("CPU · ${guest.cpuFraction?.let { String.format(Locale.getDefault(), "%.1f%% of allocated vCPUs", it * 100) } ?: "No data"}")
                        Text("RAM · ${usageText(guest.memory.used, guest.memory.total)}")
                        Text("Disk read / write · ${rateText(guest.diskReadBytesPerSecond)} / ${rateText(guest.diskWriteBytesPerSecond)}")
                        Text("Network in / out · ${rateText(guest.networkInBytesPerSecond)} / ${rateText(guest.networkOutBytesPerSecond)}")
                        Text("Uptime · ${guest.uptimeSeconds?.let { "${it / 86_400}d ${(it % 86_400) / 3_600}h" } ?: "No data"}")
                    }
                    val cpu = chart(live.history.map { sample -> sample.updatedAtMillis to sample.guests.firstOrNull { it.type == guest.type && it.vmid == guest.vmid }?.cpuFraction },
                        historical?.map { it.timeMillis to it.value("cpu") }.orEmpty())
                    StatsChart("${guest.name} CPU", "Percent of allocated vCPUs", cpu)
                    val liveMemory = live.history.map { sample ->
                        val g = sample.guests.firstOrNull { it.type == guest.type && it.vmid == guest.vmid }
                        sample.updatedAtMillis to ratio(g?.memory?.used?.toDouble(), g?.memory?.total?.toDouble())
                    }
                    val memory = chart(liveMemory, historical?.map { it.timeMillis to ratio(it.value("mem"), it.value("maxmem")) }.orEmpty())
                    StatsChart("${guest.name} RAM", usageText(guest.memory.used, guest.memory.total), memory)
                }
            }
            StatsTab.STORAGE -> {
                val pools = snapshot.storage
                if (pools == null) Text("Storage data unavailable or permission denied")
                else {
                    pools.forEach { pool -> MetricGauge(pool.name, ratio(pool.usage.used?.toDouble(), pool.usage.total?.toDouble()),
                        "${usageText(pool.usage.used, pool.usage.total)} · ${pool.type ?: "type unknown"}") }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pools.forEach { pool -> FilterChip(selected = storage == pool, onClick = { storageName = pool.name }, label = { Text(pool.name) }) }
                    }
                    if (storage != null) {
                        val livePoints = live.history.map { sample ->
                            val pool = sample.storage?.firstOrNull { it.name == storage.name }
                            sample.updatedAtMillis to ratio(pool?.usage?.used?.toDouble(), pool?.usage?.total?.toDouble())
                        }
                        val points = chart(livePoints, historical?.map { it.timeMillis to ratio(it.value("used"), it.value("total")) }.orEmpty())
                        StatsChart("${storage.name} usage", usageText(storage.usage.used, storage.usage.total), points)
                    }
                }
            }
            StatsTab.NETWORK -> {
                Text("Host throughput from Proxmox RRD; live points update at the RRD cadence.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                val io = live.history.mapNotNull { it.hostRrd }.distinctBy { it.timeMillis }
                StatsChart("Host network in", "Latest: ${rateText(snapshot.hostRrd?.value("netin"))}",
                    chart(io.map { it.timeMillis to it.value("netin") }, historical?.map { it.timeMillis to it.value("netin") }.orEmpty()), null)
                StatsChart("Host network out", "Latest: ${rateText(snapshot.hostRrd?.value("netout"))}",
                    chart(io.map { it.timeMillis to it.value("netout") }, historical?.map { it.timeMillis to it.value("netout") }.orEmpty()), null)
                SettingsCard("Visible guest traffic", "Derived from cumulative guest counters over real elapsed time") {
                    Text("In · ${rateText(sumKnown(snapshot.guests.map { it.networkInBytesPerSecond }))}")
                    Text("Out · ${rateText(sumKnown(snapshot.guests.map { it.networkOutBytesPerSecond }))}")
                }
            }
        }
    }
}

private fun ratio(used: Double?, total: Double?): Double? =
    if (used == null || total == null || !used.isFinite() || !total.isFinite() || used < 0 || total <= 0) null else used / total

private fun sumKnown(values: List<Double?>): Double? = values.filterNotNull().takeIf { it.isNotEmpty() }?.sum()

private fun formatBytes(value: Long?): String = value?.let { String.format(Locale.getDefault(), "%.1f GiB", it / 1_073_741_824.0) } ?: "No data"

@Composable
private fun ShareBar(title: String, shares: List<Pair<String, Double>>, unknown: Int) {
    SettingsCard(title, "Measured guest use / host capacity") {
        if (shares.isEmpty()) {
            Text("No comparable data")
        } else {
            val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary,
                MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.error)
            val track = MaterialTheme.colorScheme.surfaceVariant
            Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                var start = 0f
                shares.forEachIndexed { index, (_, share) ->
                    val width = (size.width * share.coerceAtLeast(0.0).toFloat()).coerceAtMost(size.width - start)
                    if (width > 0f) drawRect(colors[index % colors.size], Offset(start, 0f), Size(width, size.height))
                    start += width
                }
            }
            shares.forEachIndexed { index, (name, share) ->
                Text("${index + 1}. $name · ${String.format(Locale.ROOT, "%.1f%%", share * 100)}",
                    color = colors[index % colors.size])
            }
        }
        if (unknown > 0) Text("$unknown guests have no comparable usage data", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StatsChart(title: String, value: String, points: List<Pair<Long, Double?>>, fixedMax: Double? = 1.0) {
    val rates = title.contains("network", ignoreCase = true) || title.contains("disk", ignoreCase = true)
    SettingsCard(title, "$value · ${points.size} timestamped points") {
        MiniGraph(points, fixedMax, "No continuous data in this range", valueLabel = { sample ->
            if (rates) rateText(sample) else if (sample == null) "No data"
            else if (fixedMax == 1.0) String.format(Locale.getDefault(), "%.1f%%", sample * 100)
            else String.format(Locale.getDefault(), "%.2f", sample)
        })
    }
}

@Composable
private fun SettingsIntro() {
    Text("Make the display yours", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun ToggleCard(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingsCard(title, detail) {
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChoiceCard(title: String, detail: String, choices: List<Pair<T, String>>, selected: T, onChoose: (T) -> Unit) {
    SettingsCard(title, detail) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { (value, label) ->
                FilterChip(selected = value == selected, onClick = { onChoose(value) }, label = { Text(label) })
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, detail: String, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Card(modifier = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

private fun OrientationChoice.displayName(): String = when (this) {
    OrientationChoice.LANDSCAPE -> "Landscape"
    OrientationChoice.REVERSE_LANDSCAPE -> "Reverse"
    OrientationChoice.PORTRAIT -> "Portrait"
    OrientationChoice.AUTO_ROTATE -> "Auto-rotate"
}

private fun ThemeChoice.displayName(): String = when (this) {
    ThemeChoice.LIGHT -> "Light"
    ThemeChoice.DARK -> "Dark"
    ThemeChoice.AMOLED -> "AMOLED"
    ThemeChoice.SYSTEM -> "System"
}

private fun PaletteChoice.displayName(): String = when (this) {
    PaletteChoice.VERY_PERI -> "Very Peri"
    PaletteChoice.ULTRA_VIOLET -> "Ultra Violet"
    PaletteChoice.CLASSIC_BLUE -> "Classic Blue"
    PaletteChoice.VIVA_MAGENTA -> "Viva Magenta"
    PaletteChoice.MOCHA_MOUSSE -> "Mocha Mousse"
    PaletteChoice.MATRIX -> "Matrix Green"
    PaletteChoice.MATERIAL_YOU -> "Material You"
}

private fun BackgroundChoice.displayName(): String = name.lowercase().replaceFirstChar { it.uppercase() }
private fun EffectsChoice.displayName(): String = name.lowercase().replaceFirstChar { it.uppercase() }
private fun AnimationChoice.displayName(): String = name.lowercase().replaceFirstChar { it.uppercase() }
