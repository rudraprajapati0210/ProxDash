# Contributing

Thanks for helping improve ProxDash. Please open an issue before a large feature or architecture change.

## Local checks

Install JDK 17+ and Android SDK platform 37.1. Then run:

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

On Windows, run `gradlew.bat` instead. CI runs the same checks. Keep the API and provider tests backed by MockWebServer, and use real elapsed time and null gaps for rate/chart changes. Do not add fake dashboard values.

## Pull requests

Describe the behavior, verification, and any API/privilege implications. Attach screenshots for visual changes in portrait and landscape, light and dark. Keep credentials, local addresses, logs, APKs and signing keys out of commits. See [Proxmox setup](docs/proxmox-setup.md) and [provider development](docs/adding-a-service-provider.md).

Power actions must retain confirmation and progress/error reporting. Wake-on-LAN and app lock are not implemented; discuss them before adding new dependencies or permissions.
