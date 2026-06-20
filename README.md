# ShadowSeed

An Android app that ships itself. One installed device serves its own APK to nearby phones,
either over the local network or, when there is no shared network, by handing off its address
over Bluetooth and Wi-Fi Direct. Every device that installs becomes another seed, so the app
spreads from device to device without an app store or the internet.

> Status: pre-alpha. The device-independent parts (the fragment protocol) are covered by unit
> tests. The radio paths (BLE and Wi-Fi Direct) build and are wired against the platform APIs
> but still need on-device testing. Treat it as a working prototype.

> Sideloading helper for offline and peer-to-peer distribution. Receivers always scan a QR or
> tap "install" themselves. Nothing installs silently.

<p align="center">
  <img src="docs/screenshots/01-seed-qr.png" width="240" alt="Seeder showing a scannable download QR" />
  <img src="docs/screenshots/02-receive-home.png" width="240" alt="Receiver home" />
  <img src="docs/screenshots/03-discovering.png" width="240" alt="Searching for nearby seed nodes" />
</p>

## Why

App stores and plain internet downloads are not always available: dead zones, locked-down
networks, events with no usable Wi-Fi, or regions where a store is blocked. ShadowSeed lets a
single phone that already has the app pass it to the phones around it. Each new install can
turn around and seed the next phone, so distribution fans out across a crowd over local radios
instead of a central server.

## How it works

A seeding device finds its own installed APK and its local IP, then runs a small embedded HTTP
server that streams the APK and integrity metadata. It shows a fullscreen QR of the download
URL. A receiving phone can:

- Scan the QR for a direct download and install, or
- Open the receive screen, discover seed nodes over mDNS and BLE, pull and verify file
  fragments in parallel from one or more nodes, assemble the APK, check the signing
  certificate, and install.

When there is no shared network, a seeder advertises its `IP:PORT` over a BLE characteristic.
The receiver scans for it, recovers the address, and switches to HTTP for the actual transfer
because BLE is too slow to move a whole APK.

## Build

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDebug          # produces app/build/outputs/apk/debug/app-debug.apk
.\gradlew.bat installDebug           # install on a connected device
.\gradlew.bat testDebugUnitTest      # fragment split and assemble round-trip tests
```

Toolchain: AGP 8.3.2, Kotlin 1.9.23, Gradle 8.7, JDK 17, compileSdk 34, minSdk 24.

## Capabilities by area

| Area | What it does | Key files |
|------|--------------|-----------|
| Seed and QR | Find own APK and LAN IP, serve over NanoHTTPD, show a fullscreen QR of the URL | `server/SelfLocator.kt`, `server/HttpSeedServer.kt`, `ui/QrDisplayActivity.kt`, `ui/QrEncoder.kt` |
| Receive and install | FileProvider install flow, integrity endpoints (`/hash`, `/manifest.json`) | `client/InstallTrigger.kt`, `res/xml/file_paths.xml` |
| Fragment protocol | Split APK into 256 KB chunks, parallel multi-node fetch, verify, assemble | `fragment/*`, `client/FragmentCollector.kt`, `client/Assembler.kt`, `discovery/MdnsDiscovery.kt`, `ui/ReceiverActivity.kt` |
| BLE fallback | Advertise `IP:PORT` over BLE, scanner recovers it, `seed.html` Web Bluetooth probe | `discovery/BleAdvertiser.kt`, `discovery/BleScanner.kt`, `discovery/SeedBeacon.kt`, `assets/seed.html` |
| Become a node | Foreground service runs server, mDNS, and BLE, and restarts after boot | `node/SeedService.kt`, `node/NodeLifecycle.kt`, `node/BootReceiver.kt` |
| Hardening | Signature verification before install, fragment dedup and resume, rate limit and allowlist, Wi-Fi Direct, ephemeral port | `client/ApkVerifier.kt`, `security/RateLimiter.kt`, `security/PeerAllowlist.kt`, `transport/WifiDirectTransport.kt` |

## HTTP endpoints (seed server)

| Route | Returns |
|-------|---------|
| `GET /ping` | `ok` |
| `GET /bootstrap.apk` | whole APK stream |
| `GET /hash` | hex SHA-256 of the APK |
| `GET /manifest.json` | `{ version, versionCode, size, sha256 }` |
| `GET /manifest` | fragment manifest (chunk sizes and per-chunk hashes) |
| `GET /fragment/{i}` | raw bytes of chunk `i` |
| `GET /seed.html` | BLE probe page |

## Flow

- Seeder: launch the app and the QR is shown with the server running. "Seed in the background"
  starts the foreground node, which survives reboot. "Receive instead" switches to download
  mode.
- Receiver: scan the QR for a direct download, or open the receive screen to discover nodes
  over mDNS and BLE, pull and verify fragments in parallel, assemble, check the signature, and
  install.

## Integrity model

Transfers run as plaintext HTTP over the local link (`usesCleartextTraffic`). Integrity is
covered by per-chunk and whole-APK SHA-256 plus a signing-certificate pin checked before
install, so a tampered or corrupt download is rejected. The link itself is not encrypted,
which is acceptable for distributing a public, signed artifact but is not a private channel.

## Notes and limitations

- A single non-split APK is assumed. Split APKs would need per-split manifests.
- The BLE and Wi-Fi Direct paths build and are wired against the platform APIs but need
  on-device testing. The unit tests cover the device-independent fragment protocol.
- Distributing an app this way requires the receiver to allow installs from this source.

## License

MIT. See [LICENSE](LICENSE).
