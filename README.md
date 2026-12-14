# wasmdroid for Android (APK)

Native Kotlin + Jetpack Compose Android host, Wisp v1 TCP/UDP private relay, release asset manager, and hardware optimizer for **wasmdroid**, tuned specifically for **ARM64 4 GB RAM devices** including **TECNO KL5 (MediaTek Helio G81 MT6769S · 2× Cortex-A75 + 6× Cortex-A55 · ARM Mali-G52 MC2 · 720×1600 @ 263 dpi · Android 14 API 34)**.

## Ported Capabilities

- **Stage (Virtual Phone Runner)**: Hardware-accelerated WebView (`WebGL2` / OpenGL ES 3.2) supporting both live `https://wasmdroid.dev` and offline `http://127.0.0.1:8497`, Storage Access Framework file picking for `Install APK` / `Add files`, fullscreen mode, and one-tap **Chrome Eco Mode** handoff so 4 GB RAM devices can isolate renderer memory.
- **Native Private Wisp v1 Relay (`ws://127.0.0.1:6001/`)**: Full RFC 6455 WebSocket + Wisp v1 multiplexed TCP & UDP relay written in Kotlin, running inside an Android 14 `dataSync` Foreground Service with strict origin locking and public-address firewall enforcement (blocking loopback, RFC1918 private LANs, CGNAT, link-local, NAT64, multicast, and device interface subnets after DNS resolution).
- **Embedded Local HTTP/1.1 Server (`http://127.0.0.1:8497`)**: Serves unpacked `wasmdroid` site assets with `COOP`/`COEP`/`CORP` Cross-Origin Isolation headers, signed HMAC-SHA256 `/session` cookies, 64 KB chunked HTTP `206 Partial Content` streaming over the `android.erofs` image and `lineage/v6` snapshots, and an integrated `/wisp/` endpoint.
- **Release v0.0.1 Manager**: Resumable HTTP Range downloads (`.part` resume), 64 KB streaming SHA-256 verification, zip-slip-safe site unpacking, storage monitoring, and hardware suitability labels for `1080p · 4 CPUs` (optimal for Helio G81 / Mali-G52 MC2) through `1440p · 8 CPUs`.
- **Device Tuning & Live Telemetry**: Real-time RAM, storage, SoC, ABI, display, and OpenGL ES profiling with a one-tap **TECNO KL5 / Helio G81 Preset** (4 vCPUs, 1080p, 4 GB RAM Eco Guard, 64-packet Wisp credit window, 32 KB buffers).

## Build

```bash
./gradlew assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`
