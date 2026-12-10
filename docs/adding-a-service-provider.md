# Add a service provider

The service library is empty until someone adds an app. Current presets live in `AppPreset` in `app/src/main/java/com/proxdash/data/RegisteredApp.kt`; provider implementations and dispatch live in `ServiceProvider.kt`.

1. Add an `AppPreset` entry and implement `ServiceProvider.status`, `actions` and `perform`. Return only real API fields. Use a clear unsupported result for actions the service lacks.
2. Register the implementation in `ServiceProviders.forPreset`. Reuse the validated address and TLS policy; keep credentials in request headers or a request body, never a URL or log.
3. Let the existing Apps editor collect only fields your provider needs. It already supports local/remote addresses, a guest or Standalone association, favorite status, encrypted credentials and independent certificate pins.
4. Add MockWebServer tests in `app/src/test/java/com/proxdash/data/ServiceProviderTest.kt` for authentication, status parsing, supported actions, errors and local/remote fallback. Test a real service instance when available and document any API-version limits.

The in-app `AppWebPanel` is a separate browser view. A service's webpage is not evidence that its API provider works. Avoid invented metrics, broad power actions and third-party credentials in source control.
