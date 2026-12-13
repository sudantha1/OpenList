# OpenList Android companion

This is a native Android shell for a self-hosted OpenList instance. It keeps the existing OpenList web client as the source of truth for file browsing, sharing, account and admin functions, so it does not duplicate or fall behind the server's web feature set. The first launch asks for the server URL; sign in on the server's own page.

## Native media

Media URLs opened from the web client are routed to a native photo screen or a Media3-based player. The player forwards the WebView cookie and user-agent, supports seeking and playback speed, and uses a 192 MiB least-recently-used cache. WebView cache is pruned after 14 days; playback cache is bounded and expired after 14 days. Device storage is not used for persistent downloads.

The requested `sudantha1/nextplayer` project is a standalone application. Its `feature:player` module is not published as a reusable engine artifact. The app therefore provides in-process Media3 playback and, as an optional setting, can hand video URLs and the authenticated request headers to the separately installed Next Player app through its documented `ACTION_VIEW` API. It falls back to the built-in player if Next Player is not installed. This is not source-level embedding of Next Player's engine; genuine in-process reuse needs a supported library/API boundary from that project or a coordinated upstream module conversion.

## Build

```sh
cd android
./gradlew assembleDebug
```

The APK is produced at `android/app/build/outputs/apk/debug/app-debug.apk`. The `Android app` GitHub Actions workflow builds that APK on pushes affecting `android/**`, or by `workflow_dispatch`, and uploads it as a 14-day artifact. Release signing is intentionally not configured; debug APKs are installable for testing but are not a signed production release.
