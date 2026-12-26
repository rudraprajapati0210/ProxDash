# ProxDash

A native Android dashboard for a Proxmox VE server or a Linux computer, its resources, and the service apps you choose to add.

[![Android CI](https://github.com/rudraprajapati0210/ProxDash/actions/workflows/android.yml/badge.svg)](https://github.com/rudraprajapati0210/ProxDash/actions/workflows/android.yml) ![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84) ![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF) [![MIT](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

## Screenshots

| Portrait | Landscape |
| --- | --- |
| ![Light portrait dashboard](docs/screenshots/light-portrait.png) | ![Light landscape dashboard](docs/screenshots/light-landscape.png) |
| ![Dark portrait dashboard](docs/screenshots/dark-portrait.png) | ![Dark landscape dashboard](docs/screenshots/dark-landscape.png) |

These emulator captures show a deliberately unreachable **sample** node. Live values appear when your server is connected. The light and dark mesh backgrounds are native Compose animations; Auto effects may hold them still on a slow device.

## Features

- **Linux (beta):** choose Ubuntu / Linux during setup, connect over SSH with a password and a confirmed SHA-256 host-key fingerprint. The four-icon dock opens Overview (CPU, RAM, temperature graph, network), Storage, Processes (with Docker and diagnostic console selectors), and Apps. Docker permission errors trigger a sudo retry using the saved SSH password; a different sudo password is not yet supported. Running containers appear automatically in Apps, with open links when Docker publishes a web port. Linux Settings includes orientation and appearance choices. The top-right power control requires a continuous three-second hold before sending a sudo shutdown command. Linux SSH has parser tests and a successful Android build, but has not been exercised against a real Linux host yet. SSH key login and arbitrary terminal commands are not implemented.
- **Overview:** server and active local/remote address status, real CPU/RAM/root-storage gauges, uptime, guest counts, a live CPU trend and favorite service links.
- **Proxmox:** node version, kernel, CPU, load, memory and swap, storage, network and disk rates, cluster/disk health when available, recent tasks and task logs.
- **VMs and containers:** QEMU and LXC tiles with observed CPU, memory, disk and network usage; detail charts, configuration, snapshots, guest tasks and optional QEMU guest-agent data. Start, Shutdown, Reboot, Stop and Reset require confirmation and show task progress.
- **Host power:** Shutdown and Reboot use deliberate confirmation with the node name. Power on is a disabled **Coming soon** control; Wake-on-LAN is not implemented.
- **Statistics:** Host, Per VM, Storage and Network views with live samples, Proxmox RRD history, time ranges and top consumers. Counter-derived rates use actual elapsed time; resets and missing data remain gaps.
- **Apps:** an initially empty library. Add Crafty Controller, Jellyfin, Immich, Navidrome or a custom web link; associate a guest or keep it standalone; test an address, view supported API status/actions, and open an in-app WebView panel. Apps are never pre-added.
- **Connection and display:** first-run wizard, API-token or username/password ticket login, ticket renewal, automatic/local/remote address selection, system TLS trust or per-address certificate fingerprint pinning; landscape default with portrait option, keep-screen-on and idle dimming.
- **Appearance and performance:** Light, Dark, AMOLED and System themes; five Pantone-inspired palettes plus Material You on Android 12+; translucent panels and navigation; Off/Static/Subtle/Full live background; adaptive Full/Reduced/Minimal effects and animation controls.
- **Local security:** credentials are encrypted with Android Keystore before storage; Android backup is disabled. Power actions always ask for confirmation.

**Planned:** optional biometric/PIN app lock and Wake-on-LAN. External service integrations passed mock-server tests but were not exercised against every real service installation. Long-run battery and thermal behavior has not been measured.

## Requirements and installation

- Android 7.0 (API 24) or newer.
- A reachable Proxmox VE HTTPS endpoint, usually port 8006, or a Linux computer with SSH enabled. The Linux account needs permission to read system metrics and access Docker to list containers.
- To build: Android SDK platform **37.1**, JDK 17 or newer and the included Gradle wrapper.

Download the updated debug APK from the [v0.2.0-beta.4 release](https://github.com/rudraprajapati0210/ProxDash/releases/tag/v0.2.0-beta.4), or build and install the current source locally. The older v0.1.0 APK does not include Linux setup.

```powershell
./gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-universal-debug.apk
```

On macOS/Linux, use `./gradlew` and your SDK's `adb`. The debug APK is signed with the standard local debug key; production signing material is not in this repository.

On first launch, choose Proxmox VE or Ubuntu / Linux. For Proxmox, enter a display name and local HTTPS address, optionally add a remote address, choose token or username/password authentication, and press **Test connection**. For a self-signed certificate, inspect and confirm the fingerprint separately for each address. For Linux, enter the SSH host, username and password; inspect its SSH host key and compare the fingerprint with a trusted view of that computer before confirming it. Choose display preferences, then open the dashboard.

## Proxmox API token and permissions

1. In Proxmox, create a dedicated user under **Datacenter → Permissions → Users**. Avoid using the root account for the dashboard.
2. Under **API Tokens**, create a token for that user. Use a token name that starts with a letter and has no spaces. The full ID entered in ProxDash looks like `YOUR_USER@pve!YOUR_TOKEN_NAME`. Copy the secret when Proxmox shows it.
3. For the simplest inherited ACL setup, leave **Privilege Separation** unticked. If enabled, grant the needed ACLs to the token as well as its user under **Datacenter → Permissions**; token privileges cannot exceed its backing user's permissions.
4. Grant only the paths and roles you need. Test the connection in ProxDash and add write privileges only if you intend to use power controls.

| Purpose | Suggested role/privilege | Path |
| --- | --- | --- |
| Host, task and basic monitoring | `PVEAuditor` or a custom role with `Sys.Audit` | `/` with propagation or selected `/nodes/<node>` |
| VM/container monitoring | `VM.Audit` | `/vms` with propagation or individual `/vms/<id>` |
| Storage monitoring | `Datastore.Audit` | `/storage` with propagation or individual stores |
| Guest power actions | `PVEVMAdmin` where appropriate, or a custom `VM.PowerMgmt` role | Only selected `/vms/<id>` |
| Host Shutdown/Reboot | Custom role containing `Sys.PowerMgmt` | Only selected `/nodes/<node>` |

A **403 Permission denied** means authentication worked but an ACL is missing on the requested path. Read ProxDash's path/privilege hint, verify the token's Privilege Separation setting, and grant the smallest missing privilege. See [the setup guide](docs/proxmox-setup.md) and the [Proxmox administration guide](https://pve.proxmox.com/pve-docs/pve-admin-guide.pdf).

## Supported service apps

| Service | API status and actions implemented | Authentication | Verification |
| --- | --- | --- | --- |
| Crafty Controller | Server list, running/players; start, stop, restart, kill | Bearer token | Mock server; live instance unverified |
| Jellyfin | Server name, sessions, now playing and item counts | Jellyfin API token header | Mock server; live instance unverified |
| Immich | Version, photos/videos and usage when returned | `x-api-key` header | Mock server; live instance unverified |
| Navidrome | Server/scan status; start library scan | Subsonic salted-token auth | Mock server; live instance unverified |
| Custom web link | Optional reachability check, embedded web panel | None for health check | Emulator WebView and mock tests |

Only Crafty and Navidrome expose API actions in the current build. The web panel belongs to the service site and may offer its own controls. Add another integration using [the provider guide](docs/adding-a-service-provider.md).

## Architecture

```mermaid
flowchart LR
    UI[Compose pages] --> Dashboard[One foreground poller]
    Dashboard --> API[OkHttp and Proxmox API]
    UI --> Providers[ServiceProvider registry]
    Providers --> Services[User-added services]
    UI --> Settings[DataStore settings]
    API --> Vault[Android Keystore credential vault]
    Providers --> Vault
```

The shared poller pauses with the Activity, backs off after errors and keeps a bounded sample history. The stack is Kotlin, Jetpack Compose/Material 3, Coroutines, DataStore, Retrofit/OkHttp and Android Keystore. `app/` holds source and tests, `gradle/` the wrapper/catalog, `docs/` setup and architecture, and `.github/` CI and contribution templates. See [architecture](docs/architecture.md).

## Security and verification

Secrets are entered in the app and stored encrypted on the device, never in this repository. Proxmox token auth uses the Authorization header, not URL parameters; service credentials also avoid URLs. An insecure TLS option exists for controlled local use, but system trust or a verified fingerprint is preferable. Embedded service pages may run JavaScript; use only services you trust.

Run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` before contributing. The current test suite covers API/auth, TLS pinning, rate/reset/gap calculations, polling, provider requests and power task handling. See [CONTRIBUTING.md](CONTRIBUTING.md) and [CHANGELOG.md](CHANGELOG.md). The app has been captured on an API 37 emulator in both orientations and themes; a real Proxmox server and every real service installation were not available for this release check.
