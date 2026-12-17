# NetConsole AI

Android Bluetooth serial console for network engineers: connect to switches/routers over Bluetooth SPP or BLE UART, run vendor commands, and diagnose console output on-site — no laptop needed.

> **Status: early development (v0.1.0). Not yet verified on physical hardware.**
> The APK builds and the UI runs, but SPP/BLE connections have not been tested against real network devices yet. Issues and test reports are welcome.

## Features

- **Bluetooth SPP console** — RFCOMM serial connection to paired Bluetooth serial adapters.
- **BLE UART console** — GATT UART service with notification support.
- **Vendor command catalog** — one-tap common commands for Cisco IOS/IOS-XE, Huawei VRP, H3C Comware, and Ruijie RGOS.
- **CIDR calculator** — network/broadcast/host range from IP + prefix.
- **TCP port test** — quick reachability check.
- **Offline diagnostics** — rule-based analysis of console logs for common fault patterns, fully on-device.
- **Optional online AI diagnostics** — send console logs to an OpenAI-compatible endpoint you configure (see Privacy).
- Dark terminal-style UI, ANSI escape sanitization, capped output buffer.

## Permissions

| Permission | Why |
|---|---|
| `BLUETOOTH` / `BLUETOOTH_ADMIN` (≤ Android 11) | Legacy Bluetooth access |
| `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` | Connect to / discover SPP & BLE devices (scan declared `neverForLocation`) |
| `ACCESS_FINE_LOCATION` (≤ Android 11) | Required by older Android for BLE scanning |
| `INTERNET` | Only for the optional online AI diagnostics and TCP port test |

## Privacy / AI diagnostics data flow

- Offline diagnostics never leave the device.
- Online diagnostics are **off unless you configure them**: you supply the endpoint URL and your own API key at runtime. Console log text is then sent to that endpoint. No endpoint or key is bundled with the app, and nothing is sent anywhere by default.
- Do not paste production secrets into console sessions you plan to send to a third-party AI endpoint.

## Build

Requirements: JDK 17, Android SDK 34.

With a local Gradle 8.7+: gradle :app:assembleDebug. Or open the project in Android Studio and Run.

CI (.github/workflows/android.yml) builds the debug APK on every push/PR.

Tech: Kotlin, Android Gradle Plugin 8.5.2, Kotlin 1.9.24, minSdk 26, targetSdk 34, OkHttp, kotlinx-coroutines.

## Roadmap

- [ ] Physical-device test matrix (SPP adapters, BLE UART modules, major vendors)
- [ ] Gradle wrapper checked in
- [ ] Encrypted storage for the optional AI API key
- [ ] More vendor command groups; session log export
- [ ] v0.1.0 release APK

## License

MIT — see [LICENSE](LICENSE).
