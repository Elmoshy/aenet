<div align="center">

<img src="docs/assets/banner.svg" alt="ÆNET, an Xray client for Android and Windows" />

[![Android](https://github.com/Elmoshy/aenet/actions/workflows/android.yml/badge.svg)](https://github.com/Elmoshy/aenet/actions/workflows/android.yml)
[![Windows](https://github.com/Elmoshy/aenet/actions/workflows/windows.yml/badge.svg)](https://github.com/Elmoshy/aenet/actions/workflows/windows.yml)
[![Latest release](https://img.shields.io/github/v/release/Elmoshy/aenet)](https://github.com/Elmoshy/aenet/releases)
[![License](https://img.shields.io/github/license/Elmoshy/aenet)](LICENSE)

[Download](https://github.com/Elmoshy/aenet/releases) · [Changelog](CHANGELOG.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md)

</div>

ÆNET connects to your own Xray servers. It does not provide servers or accounts.

## Features

| | Android | Windows |
|---|:---:|:---:|
| VLESS, VMess, Trojan, Shadowsocks | ✅ | ✅ |
| Subscriptions, favorites, ping, QR sharing | ✅ | ✅ |
| Reconnects to the selected server | ✅ | ✅ |
| Tunnel mode | VPN | System proxy |
| Per-app bypass | ✅ | |
| System tray | | ✅ |

## Install

| Device | File |
|---|---|
| Android, any | `AENET-Android-universal-<tag>.apk` |
| Android 64-bit | `AENET-Android-universal-64-<tag>.apk` |
| Android 32-bit | `AENET-Android-universal-32-<tag>.apk` |
| Windows 10 / 11 | `AENET-Windows-<tag>-Setup.exe` or `-Portable.zip` |

Verify a download with `Get-FileHash <file> -Algorithm SHA256` and compare it with `SHA256SUMS.txt`.

## Quick start

1. Add a server from a link, QR code or subscription.
2. Tap ping to compare servers.
3. Select one and connect.

## How it works

```mermaid
flowchart LR
  subgraph Android
    A[Apps] --> V[VpnService] --> T[tun2socks] --> X1[Xray-core]
  end
  subgraph Windows
    B[Proxy-aware apps] --> P[System proxy] --> X2[Xray-core]
  end
  X1 --> S[Your server]
  X2 --> S
  S --> I[Internet]
```

```mermaid
stateDiagram-v2
  [*] --> Disconnected
  Disconnected --> Connected: connect
  Connected --> Checking: network change or health check
  Checking --> Connected: responds
  Checking --> Reconnecting: two failures
  Reconnecting --> Connected: same server
  Connected --> Disconnected: user stops
```

## Builds and automation

GitHub Actions is the official build environment for this repository.

### Android workflow

The Android workflow:

- Runs on Ubuntu
- Uses Eclipse Temurin JDK 17
- Fetches the pinned Android engine module using `android/scripts/fetch_v2ray.sh`
- Uses Gradle 8.7
- Builds the release APK
- Uploads the APK as a workflow artifact

The engine revision is pinned in `android/engine.ref`. The workflow records the fetched engine version in its build summary.

### Windows workflow

The Windows workflow:

- Runs on a Windows GitHub-hosted runner
- Uses the .NET 8 SDK to publish the .NET Framework 4.8 WPF application
- Downloads the Xray Windows x64 engine used by the build
- Packages the application and engine for portable use
- Builds the Inno Setup installer
- Uploads the installer and portable package as separate workflow artifacts

Windows code signing is optional and requires a signing certificate configured in the repository secrets. Without a configured certificate, Windows may display a SmartScreen or unknown-publisher warning.

### Run a build

1. Open the repository's **Actions** tab.
2. Select the **Android** or **Windows** workflow.
3. Choose **Run workflow** when manual execution is available, or push a change affecting that platform's files.
4. Open the completed workflow run and download its artifacts.

Pushes to `main` trigger the platform workflow when files covered by that workflow's path filters change. Pull requests affecting those paths also run the corresponding workflow.

### Release workflow

A version tag matching `v*` triggers the release workflow. The release workflow builds Android and Windows, waits for both builds, collects the three APKs, the Windows installer and the portable zip, generates `SHA256SUMS.txt`, takes the notes from `docs/releases/<tag>.md`, and publishes the files to GitHub Releases.

Android release builds require the repository's Android signing configuration. The Android workflow uses the `KEYSTORE_B64` and `KEYSTORE_PASSWORD` secrets and reads the key alias from the keystore. For a keystore that requires a separate key password, configure `KEY_PASSWORD` as well.

Development workflow builds may use a temporary Android signing key when release signing is not required. APKs signed with a temporary key cannot update an installation signed with a different key; uninstalling the old app may be necessary before installing such a development build.

Android version codes are generated from single-digit semantic version components using:

`versionCode = MAJOR × 100 + MINOR × 10 + PATCH`

For example, `1.1.2` produces version code `112`. Keep each version component to a single digit while using this scheme.

## Privacy and local data

ÆNET is designed as a client for user-supplied servers.

- The application does not include advertisements, analytics, or an account system.
- Server configurations are stored locally on the device.
- Windows stores its server list under `%APPDATA%\AENET\servers.json`.
- Android stores application data in its private app storage.
- Subscription URLs and server credentials should be treated as sensitive information.
- The app communicates with the configured proxy servers, subscription URLs, and GitHub endpoints used for update checks and downloads.

ÆNET does not provide an independent guarantee of anonymity or privacy. Your proxy provider, destination websites, operating system, network operator, and any software configured to bypass the proxy may still observe information according to their own behavior and policies.

## Security considerations

### Certificate validation and pinning

TLS certificate validation protects the connection from certain interception attacks. ÆNET provides certificate pinning tools for servers that need a specific certificate to be trusted.

- **Pin certificate** stores trust in the certificate presented by the server at the time of pinning. Only pin a certificate when you trust the network and the server identity.
- **Automatic pinning / trust options** can relax normal certificate validation when a server presents a certificate that does not pass the normal checks. This can make interception easier.

Prefer normal certificate validation or a carefully verified certificate pin. Do not enable relaxed certificate behavior simply to make an unknown server connect.

See [SECURITY.md](SECURITY.md) for the security policy and vulnerability-reporting instructions.

### Protect your server links and local files

Share links, QR codes, subscription URLs, UUIDs, and passwords may grant access to your proxy server. Do not publish them in screenshots, logs, issue reports, or support requests.

The Windows server file is stored in the current user's application-data directory. Do not upload it when reporting a problem.

### Report a vulnerability

Do not report security vulnerabilities in public issues. Use the private vulnerability-reporting option under **Security** in this GitHub repository. Include the affected version, reproduction steps, and impact.

## Troubleshooting

| Symptom | What to check |
|---|---|
| No server appears | Confirm that the link uses a supported scheme and that it was copied completely |
| Import fails | Check the link format, subscription URL, internet access, and subscription response |
| Connection fails immediately | Verify the address, port, credentials, protocol, transport, SNI, and security settings with your provider |
| TLS or certificate error | Check the server certificate and SNI; only use certificate pinning after verifying the server |
| Reality connection fails | Confirm the server name, public key, short ID, fingerprint, and other Reality values |
| Connected but no traffic works | Check tunnel health, DNS, the selected server, and whether the destination application respects the platform's proxy/VPN routing |
| Some Windows applications bypass ÆNET | Windows uses the system proxy, not a full-device TUN interface; an application that ignores system proxy settings may bypass it |
| Android stops reconnecting in the background | Review battery optimization, background restrictions, VPN permission, and the Android keep-alive settings |
| Update installation is rejected | Confirm that the APK came from the official release and that its SHA-256 matches the published checksum |
| Windows displays an unknown-publisher warning | The installer may not be code-signed; verify the download checksum and source before running it |

When opening an issue, include the platform, OS version, ÆNET version, a description of the problem, and relevant sanitized error text. Remove server addresses, credentials, UUIDs, subscription URLs, and other private details first.

## Project structure

```text
aenet/
├── android/
│   ├── app/                 # Android application source and resources
│   ├── scripts/             # Engine fetch/build helper scripts
│   ├── engine.ref           # Pinned Android engine revision
│   └── README.md            # Android-specific build notes
├── windows/
│   ├── Core/                # Server model, parsing, engine and connection logic
│   ├── installer/           # Inno Setup installer definition
│   ├── BatV2.csproj         # Windows WPF project
│   └── README.md            # Windows-specific build notes
├── .github/
│   └── workflows/           # Android, Windows and release automation
├── docs/
│   └── assets/              # Project artwork
├── LICENSE
├── NOTICE.md
├── SECURITY.md
└── README.md
```

## Technology and acknowledgements

ÆNET is built with:

| Component | Platform / purpose |
|---|---|
| Kotlin and Android SDK | Android application |
| Android `VpnService` | Android VPN routing |
| AndroidLibXrayLite and V2ray-Android engine module | Android Xray integration |
| C# and WPF | Windows desktop application |
| .NET Framework 4.8 | Windows application runtime |
| Xray-core | Proxy engine |
| Inno Setup | Windows installer creation |
| GitHub Actions | Automated builds and release publishing |

ÆNET's own source code is licensed under MIT. Third-party components retain their own licenses and notices. See [NOTICE.md](NOTICE.md) for component attribution, source links, and license details.

## License

ÆNET's original source code is released under the [MIT License](LICENSE).

The Xray engine and other bundled or build-time dependencies are distributed under their respective licenses. See [NOTICE.md](NOTICE.md) for details.
