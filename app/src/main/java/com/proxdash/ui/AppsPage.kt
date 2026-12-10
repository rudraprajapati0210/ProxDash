package com.proxdash.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.input.TextFieldState
import com.proxdash.data.*
import com.proxdash.network.TlsPolicy
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

@Composable
internal fun AppsPage(config: ServerConfig, connectionStore: ConnectionStore, live: DashboardState,
                      power: PowerProgress?, onPower: (PowerTarget, PowerAction) -> Unit,
                      openRequestedId: String?, onOpenConsumed: () -> Unit,
                      onPanelVisibility: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val registry = remember(context) { AppRegistry(context) }
    val providers = remember(context) { ServiceProviders({ app ->
        app.encryptedSecret.takeIf { it.isNotBlank() }?.let(connectionStore::openDraftSecret)
    }) }
    var apps by remember(registry) { mutableStateOf(registry.all()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingPreset by rememberSaveable { mutableStateOf<String?>(null) }
    var newAppId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = editingId?.let { id -> apps.firstOrNull { it.id == id } }
        ?: editingPreset?.let { preset -> RegisteredApp(id = newAppId ?: return@let null, preset = AppPreset.valueOf(preset),
            name = if (preset == AppPreset.WEB.name) "" else AppPreset.valueOf(preset).title, localAddress = "") }
    var open by remember { mutableStateOf<Pair<RegisteredApp, String>?>(null) }
    LaunchedEffect(open != null) { onPanelVisibility(open != null) }
    var remove by remember { mutableStateOf<RegisteredApp?>(null) }
    val active = live.snapshot?.endpoint ?: config.lastActive
    LaunchedEffect(openRequestedId) {
        if (openRequestedId != null) {
            apps.firstOrNull { it.id == openRequestedId }?.let { app ->
                val address = app.address(config.addressMode, active)
                if (address.isNotBlank()) open = app to address
            }
            onOpenConsumed()
        }
    }
    if (open != null) {
        val (app, address) = open!!
        val pin = if (address == app.remoteAddress) app.remoteFingerprint else app.localFingerprint
        AppWebPanel(address, app.name, pin, onClose = { open = null })
        return
    }
    if (remove != null) {
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remove ${remove!!.name}?") },
            text = { Text("This removes the saved app and its credential from ProxDash.") },
            confirmButton = { TextButton(onClick = {
                registry.remove(remove!!.id); apps = registry.all(); remove = null
            }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
    }
    if (editing != null) {
        AppEditor(editing, config, connectionStore, providers, live.snapshot?.guests.orEmpty(),
            onSave = { registry.save(it); apps = registry.all(); editingId = null; editingPreset = null; newAppId = null },
            onCancel = { editingId = null; editingPreset = null; newAppId = null })
        return
    }
    if (picking) {
        LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Choose an app type", style = MaterialTheme.typography.headlineSmall) }
            items(AppPreset.entries) { preset ->
                OutlinedButton(onClick = {
                    newAppId = UUID.randomUUID().toString(); editingPreset = preset.name
                    picking = false
                }) { Text(preset.title) }
            }
            item { TextButton(onClick = { picking = false }) { Text("Back") } }
        }
        return
    }
    val grouped = apps.groupBy { app ->
        if (app.guestKey.isBlank()) "Standalone" else
            live.snapshot?.guests?.firstOrNull { "${it.type}-${it.vmid}" == app.guestKey }?.let { "${it.name} (${it.vmid})" }
                ?: "Guest ${app.guestKey}"
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Apps", style = MaterialTheme.typography.headlineLarge) }
        item { GlassButton(onClick = { picking = true }) { Text("Add app") } }
        if (apps.isEmpty()) item { Text("No apps added yet. Choose a preset or a custom web link.") }
        grouped.forEach { (group, entries) ->
            item { Text(group, style = MaterialTheme.typography.titleMedium) }
            items(entries, key = { it.id }) { app ->
                var status by remember(app.id, active, config.addressMode) { mutableStateOf<ServiceStatus?>(null) }
                var statusError by remember(app.id, active, config.addressMode) { mutableStateOf<String?>(null) }
                var actions by remember(app.id, active, config.addressMode) { mutableStateOf<List<ServiceAction>>(emptyList()) }
                var resolvedAddress by remember(app.id, active, config.addressMode) { mutableStateOf<String?>(null) }
                var pendingAction by remember(app.id) { mutableStateOf<ServiceAction?>(null) }
                var refresh by remember(app.id) { mutableIntStateOf(0) }
                val scope = rememberCoroutineScope()
                val address = app.address(config.addressMode, active)
                val guest = live.snapshot?.guests?.firstOrNull { "${it.type}-${it.vmid}" == app.guestKey }
                LaunchedEffect(app, address, refresh, guest?.status) {
                    if (address.isBlank()) { statusError = "No address for this mode"; return@LaunchedEffect }
                    if (guest?.status == "stopped") {
                        status = null; actions = emptyList(); statusError = "Guest stopped"; return@LaunchedEffect
                    }
                    runCatching {
                        val (result, selectedAddress) = providers.probe(app, config.addressMode)
                        resolvedAddress = selectedAddress
                        status = result
                        actions = providers.forPreset(app.preset, selectedAddress).actions(app)
                        statusError = null
                    }.onFailure { statusError = it.message ?: "Service unavailable" }
                }
                if (pendingAction != null) AlertDialog(onDismissRequest = { pendingAction = null },
                    title = { Text("${pendingAction!!.label}?") }, text = { Text("Send this action to ${app.name}?") },
                    confirmButton = { TextButton(onClick = {
                        val action = pendingAction!!; pendingAction = null
                        scope.launch {
                            providers.forPreset(app.preset, resolvedAddress ?: address).perform(app, action)
                                .onSuccess { statusError = "Action sent" }
                                .onFailure { statusError = it.message ?: "Action failed" }
                        }
                    }) { Text("Confirm") } },
                    dismissButton = { TextButton(onClick = { pendingAction = null }) { Text("Cancel") } })
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${app.icon.take(4)} ${app.name}".trim(), style = MaterialTheme.typography.titleMedium)
                        Text(app.preset.title, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(app.address(config.addressMode, active).ifBlank { "No address for this mode" })
                        if (guest != null) {
                            Text("VM ${guest.vmid} · ${guest.status}")
                            if (guest.status == "stopped") {
                                val target = PowerTarget(guest.node ?: config.nodeName, guest.type, guest.vmid)
                                GlassButton(enabled = power?.state !in setOf("Submitting", "Running"),
                                    onClick = { onPower(target, PowerAction.START) }) { Text("Start VM") }
                                if (power?.target == target) Text("${power.action.label} · ${power.state}${power.error?.let { " · $it" } ?: ""}")
                            }
                        }
                        Text(when {
                            statusError != null -> "Unavailable · $statusError"
                            status != null -> "${if (status!!.online == true) "Online" else "Not checked"} · ${status!!.summary}"
                            else -> "Checking…"
                        })
                        status?.metrics?.forEach { Text(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassButton(enabled = app.address(config.addressMode, active).isNotBlank(), onClick = { open = app to (resolvedAddress ?: address) }) { Text("Open") }
                            TextButton(onClick = { editingId = app.id }) { Text("Edit") }
                            TextButton(onClick = { refresh++ }) { Text("Refresh") }
                            TextButton(onClick = { remove = app }) { Text("Remove") }
                        }
                        if (actions.isNotEmpty()) Column {
                            actions.forEach { action ->
                                TextButton(onClick = { pendingAction = action }) { Text(action.label) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FavoriteApps(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val registry = remember(context) { AppRegistry(context) }
    val favorites = remember(registry) { registry.all().filter { it.favorite } }
    if (favorites.isEmpty()) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Favorite apps", style = MaterialTheme.typography.titleMedium)
            favorites.forEach { app ->
                TextButton(onClick = { onOpen(app.id) }) { Text("${app.icon.take(4)} ${app.name}".trim()) }
            }
        }
    }
}

@Composable
private fun AppEditor(
    initial: RegisteredApp, server: ServerConfig, connectionStore: ConnectionStore,
    providers: ServiceProviders,
    guests: List<GuestSnapshot>, onSave: (RegisteredApp) -> Unit, onCancel: () -> Unit,
) {
    var name by rememberSaveable(initial.id) { mutableStateOf(initial.name) }
    var local by rememberSaveable(initial.id) { mutableStateOf(initial.localAddress) }
    var remote by rememberSaveable(initial.id) { mutableStateOf(initial.remoteAddress) }
    var guest by rememberSaveable(initial.id) { mutableStateOf(initial.guestKey) }
    var favorite by rememberSaveable(initial.id) { mutableStateOf(initial.favorite) }
    var health by rememberSaveable(initial.id) { mutableStateOf(initial.healthCheck) }
    var username by rememberSaveable(initial.id) { mutableStateOf(initial.username) }
    var icon by rememberSaveable(initial.id) { mutableStateOf(initial.icon) }
    var localPin by rememberSaveable(initial.id) { mutableStateOf(initial.localFingerprint) }
    var remotePin by rememberSaveable(initial.id) { mutableStateOf(initial.remoteFingerprint) }
    var observedLocal by remember { mutableStateOf<String?>(null) }
    var observedRemote by remember { mutableStateOf<String?>(null) }
    val secretSaver = remember(connectionStore) {
        Saver<TextFieldState, String>(
            save = { connectionStore.sealDraftSecret(it.text.toString()) },
            restore = { TextFieldState(connectionStore.openDraftSecret(it)) },
        )
    }
    val secretState = rememberSaveable(initial.id, saver = secretSaver) { TextFieldState() }
    val secret = secretState.text.toString()
    var tested by remember(initial.id) { mutableStateOf(false) }
    LaunchedEffect(secret) { tested = false }
    var testing by remember(initial.id) { mutableStateOf(false) }
    var testMessage by remember(initial.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val localUrl = local.trim().toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
    val remoteUrl = remote.trim().takeIf { it.isNotEmpty() }?.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
    val valid = name.isNotBlank() && localUrl != null && (remote.isBlank() || remoteUrl != null)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(if (initial.localAddress.isBlank()) "Add ${initial.preset.title}" else "Edit ${initial.name}", style = MaterialTheme.typography.headlineSmall) }
        item { OutlinedTextField(name, { name = it; tested = false }, label = { Text("Display name") }, singleLine = true) }
        item { OutlinedTextField(local, { local = it; localPin = ""; observedLocal = null; tested = false }, label = { Text("Local web address") }, placeholder = { Text("https://host:port") }, singleLine = true) }
        item { OutlinedTextField(remote, { remote = it; remotePin = ""; observedRemote = null; tested = false }, label = { Text("Remote web address (optional)") }, singleLine = true) }
        if (localUrl?.scheme == "https") item {
            TextButton(onClick = { scope.launch {
                runCatching { TlsPolicy.inspect(localUrl) }.onSuccess { observedLocal = it }
                    .onFailure { testMessage = it.message ?: "Certificate inspection failed" }
            } }) { Text("Inspect local certificate") }
            if (observedLocal != null) {
                Text("SHA-256: $observedLocal")
                TextButton(onClick = { localPin = observedLocal!!; observedLocal = null; tested = false }) { Text("Trust this certificate") }
            }
            if (localPin.isNotBlank()) Text("Local certificate pinned: $localPin")
        }
        if (remoteUrl?.scheme == "https") item {
            TextButton(onClick = { scope.launch {
                runCatching { TlsPolicy.inspect(remoteUrl) }.onSuccess { observedRemote = it }
                    .onFailure { testMessage = it.message ?: "Certificate inspection failed" }
            } }) { Text("Inspect remote certificate") }
            if (observedRemote != null) {
                Text("SHA-256: $observedRemote")
                TextButton(onClick = { remotePin = observedRemote!!; observedRemote = null; tested = false }) { Text("Trust this certificate") }
            }
            if (remotePin.isNotBlank()) Text("Remote certificate pinned: $remotePin")
        }
        item {
            Text("Runs in")
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(guest.isBlank(), onClick = { guest = "" }, label = { Text("Standalone") })
                guests.forEach { item ->
                    FilterChip(guest == "${item.type}-${item.vmid}", onClick = { guest = "${item.type}-${item.vmid}" },
                        label = { Text("${item.name} (${item.vmid})") })
                }
            }
        }
        item { OutlinedTextField(icon, { icon = it }, label = { Text("Icon (optional emoji)") }, singleLine = true) }
        if (initial.preset != AppPreset.WEB) {
            if (initial.preset == AppPreset.NAVIDROME) item { OutlinedTextField(username, { username = it; tested = false }, label = { Text("Username") }) }
            item { OutlinedSecureTextField(secretState, label = { Text(if (initial.preset == AppPreset.NAVIDROME) "Password" else "API key / token") }) }
        }
        item { Row { Text("Show on Overview", Modifier.weight(1f)); Switch(favorite, onCheckedChange = { favorite = it }) } }
        if (initial.preset == AppPreset.WEB) item { Row { Text("HTTP health check", Modifier.weight(1f)); Switch(health, onCheckedChange = { health = it }) } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton(enabled = valid && !testing, onClick = {
                    testing = true; tested = false; testMessage = null
                    val draft = initial.copy(name = name.trim(), localAddress = localUrl.toString(),
                        remoteAddress = remoteUrl?.toString().orEmpty(), username = username.trim(),
                        localFingerprint = localPin, remoteFingerprint = remotePin,
                        healthCheck = if (initial.preset == AppPreset.WEB) true else health,
                        encryptedSecret = if (secret.isNotBlank()) connectionStore.sealDraftSecret(secret) else initial.encryptedSecret)
                    scope.launch {
                        runCatching {
                            providers.probe(draft, server.addressMode).first
                        }.onSuccess { tested = true; testMessage = it.summary }
                            .onFailure { testMessage = it.message ?: "Connection failed" }
                        testing = false
                    }
                }) { Text(if (testing) "Testing…" else "Test") }
                GlassButton(enabled = valid && tested, onClick = {
                    onSave(initial.copy(name = name.trim(), localAddress = localUrl.toString(), remoteAddress = remoteUrl?.toString().orEmpty(), icon = icon,
                        localFingerprint = localPin, remoteFingerprint = remotePin,
                        guestKey = guest, favorite = favorite, healthCheck = health, username = username.trim(),
                        encryptedSecret = if (secret.isNotBlank()) connectionStore.sealDraftSecret(secret) else initial.encryptedSecret))
                }) { Text("Save") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
        if (testMessage != null) item { Text(testMessage!!) }
    }
}
