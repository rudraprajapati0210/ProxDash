# Architecture

ProxDash is a single-activity Android app. `ProxDashApp` owns the navigation shell and composes Overview, Proxmox, VMs, Statistics, Apps and Settings; Settings opens from a floating top-right control.

```mermaid
flowchart TD
    Activity[MainActivity lifecycle] --> Poller[LiveDashboard / LivePoller]
    Poller --> Session[ProxmoxSession]
    Session --> PVE[Proxmox VE API]
    Poller --> State[LiveSnapshot and bounded history]
    State --> Pages[Compose screens and charts]
    Pages --> Actions[PowerProvider]
    Actions --> Session
    Pages --> Apps[ServiceProviders and AppWebPanel]
    Apps --> Services[User-added service endpoints]
    Settings[DataStore] --> Pages
    Vault[Android Keystore] --> Session
    Vault --> Apps
```

## Main components

| Area | Source | Responsibility |
| --- | --- | --- |
| Shell and pages | `app/src/main/java/com/proxdash/ui/` | Compose navigation, setup, graphs, controls, themes, background and WebView |
| Live data | `data/LiveDashboard.kt`, `LivePoller.kt`, `LiveSnapshot.kt` | One foreground poller, backoff, 120-sample buffer and parsed node/guest state |
| API and TLS | `network/` | Proxmox token/ticket requests, endpoint selection, CSRF, certificate pinning and readable failures |
| Power | `data/PowerProvider.kt` | Confirmed host/guest actions and task UPID progress |
| Historical statistics | `data/RrdHistory.kt`, `ChartSampling.kt` | RRD fetch/stitch, counter deltas and bounded chart points with null gaps |
| Service apps | `data/ServiceProvider.kt`, `RegisteredApp.kt`, `ui/AppsPage.kt` | Presets, address tests, supported status/actions, saved library and web panel |
| Settings and secrets | `data/SettingsRepository.kt`, `ConnectionStore.kt` | DataStore preferences and Android Keystore AES-GCM credential encryption |

The poller starts with the Activity, pauses in the background, backs off on errors and feeds all sections from the same snapshot. Historical RRD is loaded on demand. Missing or reset counters are shown as unavailable rather than invented zero rates. The background is one Compose Canvas with capped update rate and automatic quality reduction; the screens keep text opaque over translucent surfaces.

The only supported scope today is **one Proxmox server per installation**. An app library entry may associate with a QEMU VM, an LXC container, or no guest. `ServiceProvider` reports only API fields and actions supported by that preset. The embedded WebView is separate from provider API calls.
