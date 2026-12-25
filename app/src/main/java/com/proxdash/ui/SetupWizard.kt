package com.proxdash.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.proxdash.data.AddressMode
import com.proxdash.data.AppSettings
import com.proxdash.data.AuthMode
import com.proxdash.data.BackgroundBudget
import com.proxdash.data.ConnectionStore
import com.proxdash.data.EndpointKind
import com.proxdash.data.OrientationChoice
import com.proxdash.data.ServerConfig
import com.proxdash.data.ServerKind
import com.proxdash.data.LinuxSsh
import com.proxdash.data.SettingsRepository
import com.proxdash.data.ThemeChoice
import com.proxdash.data.TlsMode
import com.proxdash.network.ConnectionTestResult
import com.proxdash.network.ConnectionTester
import kotlinx.coroutines.launch

private val serverConfigSaver = listSaver<ServerConfig, String>(
    save = { c -> listOf(c.completed.toString(), c.displayName, c.localAddress, c.remoteAddress,
        c.addressMode.name, c.authMode.name, c.tokenId, c.username, c.realm, c.nodeName,
        c.tlsMode.name, c.localFingerprint, c.remoteFingerprint, c.lastActive?.name.orEmpty(),
        c.kind.name, c.sshFingerprint) },
    restore = { v -> ServerConfig(v[0].toBoolean(), v[1], v[2], v[3], AddressMode.valueOf(v[4]),
        AuthMode.valueOf(v[5]), v[6], v[7], v[8], v[9], TlsMode.valueOf(v[10]), v[11], v[12],
        v[13].takeIf { it.isNotBlank() }?.let(EndpointKind::valueOf),
        v.getOrNull(14)?.let(ServerKind::valueOf) ?: ServerKind.PROXMOX, v.getOrNull(15).orEmpty()) },
)

@Composable
fun SetupWizard(
    initial: ServerConfig,
    settingsRepository: SettingsRepository,
    connectionStore: ConnectionStore,
    tester: ConnectionTester,
    backgroundBudget: BackgroundBudget,
    visible: Boolean,
    editing: Boolean,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val settings by settingsRepository.settings.collectAsState(initial = AppSettings())
    val secretSaver = remember(connectionStore) {
        listSaver<MutableState<String>, String>(
            save = { listOf(connectionStore.sealDraftSecret(it.value)) },
            restore = { mutableStateOf(connectionStore.openDraftSecret(it[0])) },
        )
    }
    var step by rememberSaveable { mutableIntStateOf(if (editing) 1 else 0) }
    var draft by rememberSaveable(stateSaver = serverConfigSaver) { mutableStateOf(initial) }
    var secret by rememberSaveable(saver = secretSaver) { mutableStateOf("") }
    var tested by rememberSaveable { mutableStateOf(false) }
    var result by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<EndpointKind, String>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val linuxSsh = remember { LinuxSsh() }

    fun update(value: ServerConfig) {
        draft = value
        tested = false
        result = null
        preview = null
    }

    LaunchedEffect(step, tested) {
        if (step > 1 && !tested) step = 1
    }
    BackHandler(enabled = step > 0 || editing) {
        if (step > 1) step-- else if (editing) onCancel() else step = 0
    }

    ProxDashTheme(settings.theme, settings.palette) {
        Box(Modifier.fillMaxSize()) {
        LiveBackground(backgroundBudget, visible, settings.palette)
        Surface(Modifier.fillMaxSize(), color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.fillMaxSize().widthIn(max = 760.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        Text("ProxDash", style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.primary)
                        Text(listOf("Welcome", "Connection", "Preferences", "Finish")[step],
                            style = MaterialTheme.typography.headlineMedium)
                    }
                    if (step == 0) {
                        item {
                            WizardCard {
                                Text("Your homelab, at a glance", style = MaterialTheme.typography.headlineSmall)
                                Text("Connect a Proxmox server or a Linux computer for live monitoring.",
                                    style = MaterialTheme.typography.bodyLarge)
                                Text("Your server details stay on this device. You choose how its certificate is trusted.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                WizardChoices("Computer type", ServerKind.entries, draft.kind,
                                    { if (it == ServerKind.PROXMOX) "Proxmox VE" else "Ubuntu / Linux (SSH)" }) {
                                    update(draft.copy(kind = it, displayName = if (it == ServerKind.LINUX) "Linux" else "Proxmox"))
                                    secret = ""
                                }
                            }
                        }
                    }
                    if (step == 1) {
                        item {
                            WizardCard {
                                Text("Connect to", style = MaterialTheme.typography.titleLarge)
                                WizardChoices("System", ServerKind.entries, draft.kind,
                                    { if (it == ServerKind.PROXMOX) "Proxmox VE" else "Ubuntu / Linux" }) { kind ->
                                    if (kind != draft.kind) {
                                        update(draft.copy(kind = kind,
                                            displayName = if (kind == ServerKind.LINUX) "Linux" else "Proxmox",
                                            localAddress = "", remoteAddress = "", nodeName = "",
                                            tokenId = "", username = "", localFingerprint = "",
                                            remoteFingerprint = "", sshFingerprint = "", lastActive = null))
                                        secret = ""
                                    }
                                }
                            }
                        }
                        if (draft.kind == ServerKind.LINUX) {
                            item {
                                WizardCard {
                                    Text("Linux over SSH", style = MaterialTheme.typography.titleLarge)
                                    WizardField("Display name", draft.displayName) { update(draft.copy(displayName = it)) }
                                    WizardField("SSH host and port", draft.localAddress, "192.0.2.10:22") {
                                        update(draft.copy(localAddress = it, sshFingerprint = ""))
                                    }
                                    WizardField("Linux username", draft.username, "ubuntu") {
                                        update(draft.copy(username = it))
                                    }
                                    WizardSecretField("SSH password", secret) {
                                        secret = it; tested = false
                                    }
                                    if (editing) Text("Leave the password blank to reuse the saved credential.")
                                    Text("SSH must be enabled on the computer. The account needs read access to system metrics and Docker access to list containers.")
                                }
                            }
                            item {
                                WizardCard {
                                    Text("SSH host identity", style = MaterialTheme.typography.titleLarge)
                                    Text("Inspect the key, compare its SHA-256 fingerprint with a trusted view of your computer, then confirm it. The password is not sent during inspection.")
                                    OutlinedButton(onClick = {
                                        scope.launch {
                                            busy = true; message = null
                                            runCatching { linuxSsh.inspect(draft.localAddress) }
                                                .onSuccess { preview = EndpointKind.LOCAL to it }
                                                .onFailure { message = it.message }
                                            busy = false
                                        }
                                    }, enabled = draft.localAddress.isNotBlank() && !busy) { Text("Inspect SSH key") }
                                    preview?.second?.let { fingerprint ->
                                        Text(fingerprint)
                                        GlassButton(onClick = { update(draft.copy(sshFingerprint = fingerprint)); preview = null }) {
                                            Text("Confirm this fingerprint")
                                        }
                                    }
                                    if (draft.sshFingerprint.isNotBlank()) Text("Pinned: ${draft.sshFingerprint}")
                                    GlassButton(onClick = {
                                        scope.launch {
                                            busy = true; message = null
                                            try {
                                                val password = secret.ifBlank { connectionStore.secretFor(draft).orEmpty() }
                                                val sample = linuxSsh.sample(draft.localAddress, draft.username, password, draft.sshFingerprint)
                                                draft = draft.copy(nodeName = sample.hostname, lastActive = EndpointKind.LOCAL)
                                                tested = true
                                                message = "Connected to ${sample.hostname}."
                                            } catch (failure: Exception) {
                                                tested = false; message = failure.message ?: "SSH connection failed."
                                            } finally { busy = false }
                                        }
                                    }, enabled = !busy && draft.sshFingerprint.isNotBlank() && draft.username.isNotBlank()) {
                                        Text(if (busy) "Connecting…" else "Test connection")
                                    }
                                    if (busy) CircularProgressIndicator()
                                    message?.let { Text(it, color = if (tested) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
                                }
                            }
                        } else {
                        item {
                            WizardCard {
                                Text("Server", style = MaterialTheme.typography.titleLarge)
                                WizardField("Display name", draft.displayName) { update(draft.copy(displayName = it)) }
                                WizardField("Local address", draft.localAddress, "proxmox.example:8006") {
                                    update(draft.copy(localAddress = it, localFingerprint = ""))
                                }
                                WizardField("Remote address (optional)", draft.remoteAddress, "vpn.example.net:8006") {
                                    update(draft.copy(remoteAddress = it, remoteFingerprint = ""))
                                }
                                Text("HTTPS only. A bare host uses port 8006.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                WizardChoices("Address mode", AddressMode.entries, draft.addressMode,
                                    { when (it) { AddressMode.AUTOMATIC -> "Auto"; AddressMode.LOCAL -> "Local"; AddressMode.REMOTE -> "Remote" } }) {
                                    update(draft.copy(addressMode = it))
                                }
                                Text("Auto tries local first, then remote if the local network is unreachable.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        item {
                            WizardCard {
                                Text("Authentication", style = MaterialTheme.typography.titleLarge)
                                WizardChoices("Method", AuthMode.entries, draft.authMode,
                                    { if (it == AuthMode.TOKEN) "API token · recommended" else "Password" }) {
                                    update(draft.copy(authMode = it)); secret = ""
                                }
                                if (draft.authMode == AuthMode.TOKEN) {
                                    WizardField("Token ID", draft.tokenId, "user@realm!tokenid") {
                                        update(draft.copy(tokenId = it))
                                    }
                                    WizardSecretField("Token secret", secret) {
                                        if (secret != it) {
                                            secret = it; tested = false; result = null
                                        }
                                    }
                                } else {
                                    WizardField("Username", draft.username, "root") { update(draft.copy(username = it)) }
                                    WizardChoices("Realm", listOf("pam", "pve"), draft.realm, { it }) {
                                        update(draft.copy(realm = it))
                                    }
                                    WizardSecretField("Password", secret) {
                                        if (secret != it) {
                                            secret = it; tested = false; result = null
                                        }
                                    }
                                }
                                if (editing) Text("Leave the secret blank to reuse the saved credential for this server and account.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        item {
                            WizardCard {
                                Text("TLS certificate", style = MaterialTheme.typography.titleLarge)
                                WizardChoices("Trust", TlsMode.entries, draft.tlsMode,
                                    { when (it) { TlsMode.SYSTEM -> "System store"; TlsMode.PINNED -> "Pin fingerprint"; TlsMode.INSECURE -> "Allow insecure" } }) {
                                    update(draft.copy(tlsMode = it))
                                }
                                when (draft.tlsMode) {
                                    TlsMode.PINNED -> {
                                        Text("Inspect each address, compare its SHA-256 fingerprint with your server, then confirm it. No login is sent while inspecting.")
                                        FingerprintControl(EndpointKind.LOCAL, draft.localAddress, draft.localFingerprint,
                                            preview, busy, onInspect = { address, kind ->
                                                scope.launch {
                                                    busy = true; message = null
                                                    tester.inspect(address).fold(
                                                        onSuccess = { preview = kind to it },
                                                        onFailure = { message = ConnectionTester.mapFailure(it).message },
                                                    )
                                                    busy = false
                                                }
                                            }, onConfirm = { fingerprint ->
                                                update(draft.copy(localFingerprint = fingerprint)); preview = null
                                            })
                                        if (draft.remoteAddress.isNotBlank()) {
                                            FingerprintControl(EndpointKind.REMOTE, draft.remoteAddress, draft.remoteFingerprint,
                                                preview, busy, onInspect = { address, kind ->
                                                    scope.launch {
                                                        busy = true; message = null
                                                        tester.inspect(address).fold(
                                                            onSuccess = { preview = kind to it },
                                                            onFailure = { message = ConnectionTester.mapFailure(it).message },
                                                        )
                                                        busy = false
                                                    }
                                                }, onConfirm = { fingerprint ->
                                                    update(draft.copy(remoteFingerprint = fingerprint)); preview = null
                                                })
                                        }
                                    }
                                    TlsMode.INSECURE -> Text("Warning: certificate and hostname checks are disabled. Anyone on the network could impersonate this server.",
                                        color = MaterialTheme.colorScheme.error)
                                    TlsMode.SYSTEM -> Text("Use Android's trusted certificates and normal hostname checks.")
                                }
                                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                        item {
                            WizardCard {
                                WizardField("Node name (detected by Test connection)", draft.nodeName) {
                                    draft = draft.copy(nodeName = it)
                                }
                                GlassButton(onClick = {
                                    scope.launch {
                                        busy = true; message = null
                                        result = tester.test(draft, secret)
                                        val success = result as? ConnectionTestResult.Success
                                        tested = success != null
                                        if (success != null) {
                                            draft = draft.copy(nodeName = draft.nodeName.ifBlank { success.node },
                                                lastActive = success.endpoint)
                                        }
                                        busy = false
                                    }
                                }, enabled = !busy) { Text("Test connection") }
                                if (busy) CircularProgressIndicator()
                                when (val shown = result) {
                                    is ConnectionTestResult.Success -> Text("Connected to ${shown.node} via ${shown.endpoint.name.lowercase()} (${shown.address}).",
                                        color = MaterialTheme.colorScheme.primary)
                                    is ConnectionTestResult.Failure -> Text(shown.message, color = MaterialTheme.colorScheme.error)
                                    null -> if (tested) Text("Connection test passed for ${draft.nodeName} before this screen was restored.",
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        }
                    }
                    if (step == 2) {
                        item {
                            WizardCard {
                                Text("Display preferences", style = MaterialTheme.typography.titleLarge)
                                WizardChoices("Orientation", OrientationChoice.entries, settings.orientation,
                                    { it.name.lowercase().replace('_', ' ') }) {
                                    scope.launch { settingsRepository.setOrientation(it) }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Keep screen on", modifier = Modifier.weight(1f))
                                    Switch(checked = settings.keepScreenOn,
                                        onCheckedChange = { scope.launch { settingsRepository.setKeepScreenOn(it) } })
                                }
                                WizardChoices("Refresh interval", listOf(2, 5, 10, 30, 60), settings.refreshSeconds,
                                    { "$it s" }) { scope.launch { settingsRepository.setRefreshSeconds(it) } }
                                WizardChoices("Theme", ThemeChoice.entries, settings.theme,
                                    { it.name.lowercase() }) { scope.launch { settingsRepository.setTheme(it) } }
                            }
                        }
                    }
                    if (step == 3) {
                        item {
                            WizardCard {
                                Text("Ready for your dashboard", style = MaterialTheme.typography.headlineSmall)
                                Text("${draft.displayName} · ${draft.nodeName} · ${draft.lastActive?.name?.lowercase() ?: "not tested"}")
                                Text("Opening the dashboard saves your connection. Your credential is encrypted with Android Keystore.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (editing && step == 1) OutlinedButton(onClick = onCancel) { Text("Cancel") }
                            if (step > 0) OutlinedButton(onClick = { step-- }) { Text("Back") }
                            Spacer(Modifier.weight(1f))
                            when (step) {
                                0 -> GlassButton(onClick = { step = 1 }) { Text("Get started") }
                                1 -> GlassButton(onClick = { step = 2 }, enabled = tested && !busy) { Text("Next") }
                                2 -> GlassButton(onClick = { step = 3 }) { Text("Next") }
                                else -> GlassButton(onClick = {
                                    scope.launch {
                                        busy = true; message = null
                                        try {
                                            connectionStore.save(draft, secret)
                                            onDone()
                                        } catch (failure: Exception) {
                                            message = failure.message ?: "Could not save the connection."
                                        } finally { busy = false }
                                    }
                                }, enabled = !busy && tested) { Text("Open dashboard") }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun FingerprintControl(
    kind: EndpointKind, address: String, confirmed: String,
    preview: Pair<EndpointKind, String>?, busy: Boolean,
    onInspect: (String, EndpointKind) -> Unit, onConfirm: (String) -> Unit,
) {
    val shown = preview?.takeIf { it.first == kind }?.second
    Text("${kind.name.lowercase().replaceFirstChar { it.uppercase() }} certificate", fontWeight = FontWeight.SemiBold)
    if (confirmed.isNotBlank()) Text("Pinned: $confirmed", style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { onInspect(address, kind) }, enabled = address.isNotBlank() && !busy) {
        Text("Inspect ${kind.name.lowercase()} certificate")
    }
    if (shown != null) {
        Text("SHA-256: $shown", style = MaterialTheme.typography.bodySmall)
        Text("Compare this fingerprint with a trusted view of your Proxmox server before confirming.",
            color = MaterialTheme.colorScheme.error)
        GlassButton(onClick = { onConfirm(shown) }) { Text("I confirm this fingerprint") }
    }
}

@Composable
private fun WizardField(label: String, value: String, hint: String = "", onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        placeholder = if (hint.isNotBlank()) ({ Text(hint) }) else null,
        singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun WizardSecretField(label: String, value: String, onChange: (String) -> Unit) {
    val state = remember(label) { TextFieldState(value) }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { onChange(it) }
    }
    SecureTextField(state = state, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun <T> WizardChoices(label: String, choices: List<T>, selected: T, name: (T) -> String, onChoose: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { choice ->
            FilterChip(selected = choice == selected, onClick = { onChoose(choice) }, label = { Text(name(choice)) })
        }
    }
}

@Composable
private fun WizardCard(content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
