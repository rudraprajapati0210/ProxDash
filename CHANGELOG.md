# Changelog

## 0.2.0-beta.4

- Added Landscape, Reverse landscape, Portrait, and Auto-rotate choices to Linux Settings. They use the existing persistent app-wide orientation setting.

## 0.2.0-beta.3

- Condensed the Linux dock to four icon-only destinations: Overview, Storage, Processes, and Apps. Temperature history and network rates now sit in Overview; Docker and the diagnostic console are selected at the top of Processes.
- Moved Linux appearance controls into Settings and corrected Matrix text contrast on the Linux dashboard.
- Added a top-right Linux power control that opens a full-screen sliding confirmation. A continuous three-second hold sends a fixed sudo poweroff command over pinned SSH. This action has not been tested against a live Linux host.

## 0.2.0-beta.2

- Added a separate live Linux temperature graph and a fixed side dock with distinct monitoring and running-app sections.
- Docker permission errors now trigger a sudo retry over pinned SSH using the saved login password through standard input. Running containers appear automatically on the Linux Apps page; published web ports provide open links.
- Added an original Matrix-inspired green palette and animated ASCII background to Linux and Proxmox themes, plus Linux theme controls.
- Live sudo, Docker URLs, and thermals remain dependent on the connected host and have not been verified against a real Ubuntu server.

## 0.2.0-beta.1

- Added a Linux SSH option on the same connection page as Proxmox, with pinned host keys, read-only host and Docker metrics, searchable processes, drive details, and a diagnostic console view.
- Added a hold gesture for Proxmox host power confirmation and initial motion refinements. A real Linux host test and the remaining design pass are still pending.

## 0.1.0 — 2026-12-10

- Initial Android dashboard for one Proxmox VE server with live host/guest data, history, confirmed power actions, and an optional library of user-added service apps.
- Added connection wizard, token and ticket authentication, endpoint switching, TLS pinning, encrypted credential storage, and service WebView panels.
- Added light/dark/AMOLED palettes, native live mesh background, adaptive effects, translucent surfaces, portrait and landscape layouts, and supplied launcher artwork.
- Added API/provider unit tests and developer documentation. Real service deployments and 24-hour performance are not yet verified.
