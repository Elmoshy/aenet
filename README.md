<div align="center">

<img src="docs/assets/icon.png" width="112" alt="ÆNET app icon" />

# ÆNET

### A focused Xray client for Android and Windows

**Your servers. Your connection. Your control.**

[![Latest release](https://img.shields.io/github/v/release/Elmoshy/aenet?style=flat-square&color=2ECC71)](https://github.com/Elmoshy/aenet/releases/latest)
[![Android workflow](https://img.shields.io/github/actions/workflow/status/Elmoshy/aenet/android.yml?style=flat-square&label=Android)](https://github.com/Elmoshy/aenet/actions/workflows/android.yml)
[![Windows workflow](https://img.shields.io/github/actions/workflow/status/Elmoshy/aenet/windows.yml?style=flat-square&label=Windows)](https://github.com/Elmoshy/aenet/actions/workflows/windows.yml)
[![License](https://img.shields.io/github/license/Elmoshy/aenet?style=flat-square)](LICENSE)

[Download the latest release](https://github.com/Elmoshy/aenet/releases/latest) · [Report a bug](https://github.com/Elmoshy/aenet/issues) · [Security policy](SECURITY.md)

</div>

ÆNET is a lightweight proxy client for connecting to **your own proxy servers** through the Xray ecosystem. Version 2.0.0 provides a unified server-management experience across Android and Windows, with a minimal dark interface, detailed connection status, diagnostics, and tools for managing individual servers and subscriptions. A narrow Windows window uses the same phone-like layout as Android.

ÆNET is a client application — **it does not sell, provide, or operate proxy servers**. You must supply server links or subscription URLs from a provider you trust.

> Use ÆNET only with servers and networks you are authorized to access, and comply with the laws and rules that apply where you live.

---

## Contents

- [Highlights](#highlights)
- [Supported protocols and transports](#supported-protocols-and-transports)
- [Platform comparison](#platform-comparison)
- [Getting started](#getting-started)
- [Managing servers](#managing-servers)
- [Subscriptions](#subscriptions)
- [Connection monitoring and recovery](#connection-monitoring-and-recovery)
- [Android features](#android-features)
- [Windows features](#windows-features)
- [How ÆNET works](#how-ænet-works)
- [Downloads and verification](#downloads-and-verification)
- [Builds and automation](#builds-and-automation)
- [Privacy and local data](#privacy-and-local-data)
- [Security considerations](#security-considerations)
- [Troubleshooting](#troubleshooting)
- [Project structure](#project-structure)
- [Technology and acknowledgements](#technology-and-acknowledgements)
- [Contributing](#contributing)
- [License](#license)

## Highlights

- **Four proxy protocols:** VLESS, VMess, Trojan, and Shadowsocks
- **Modern connection options:** TLS, Reality, Vision flow, and multiple Xray transports
- **Fast server import:** paste share links, scan QR codes on Android, and import supported text files on Windows
- **Subscription management:** add subscription URLs, refresh them manually or automatically on a configurable schedule, and retain local server preferences when entries are refreshed
- **Favorites and filters:** mark important servers and use the All/Favorites filters on both platforms
- **Ping sorting:** successful ping values are shown in green, and measured servers are sorted automatically from lowest to highest ping
- **Country flags:** Android draws country flags inside the app instead of relying on the device emoji font
- **Server editor:** create a server manually or edit its connection parameters
- **Connection diagnostics:** inspect server reachability and connection errors instead of relying on a generic failure message
- **Connection recovery:** monitor the active tunnel, retry when it stops responding, and optionally fail over to the lowest-ping server whose name advertises a speed greater than 30 Mbps
- **Certificate tools:** pin a server certificate and configure certificate-related options per server
- **TLS fragmentation:** split the TLS ClientHello into smaller pieces using Xray fragmentation support
- **Unified minimal interface:** dark, AMOLED-oriented presentation with a compact **+** add button, a green connected state, and no advertisements, analytics, or user accounts
- **Certificate status at a glance:** the compact **U·A** badge means an unverified certificate is allowed by the app's connection behavior

## Supported protocols and transports

ÆNET supports these server protocols:

| Protocol | Common link scheme | Notes |
|---|---|---|
| VLESS | `vless://` | Supports Reality and TLS configurations, including Vision flow when supplied by the server |
| VMess | `vmess://` | Supports VMess share links and their transport/security parameters |
| Trojan | `trojan://` | Supports password-based server configurations, commonly used with TLS |
| Shadowsocks | `ss://` | Supports Shadowsocks method and password credentials |

Supported Xray transport and security settings include:

| Type | Supported values |
|---|---|
| Network transports | TCP, WebSocket (WS), gRPC, HTTPUpgrade, XHTTP |
| Security | None, TLS, Reality |
| TLS options | SNI/server name, fingerprint, ALPN, certificate pinning, peer certificate name verification |
| Reality options | Server name, fingerprint, public key, short ID, SpiderX |
| Additional options | VLESS flow, VMess alterId and method, WebSocket/gRPC/HTTPUpgrade/XHTTP path and host settings, TLS fragmentation |

The exact options available for a server depend on its protocol, the configuration supplied by its provider, and the Xray engine version bundled with the platform. A field being available in the editor does not mean every protocol or server supports it.

## Platform comparison

| Capability | Android | Windows |
|---|:---:|:---:|
| VLESS, VMess, Trojan, Shadowsocks | Yes | Yes |
| TLS and Reality configuration | Yes | Yes |
| TCP, WS, gRPC, HTTPUpgrade, XHTTP | Yes | Yes |
| Add, edit, delete, and share servers | Yes | Yes |
| Import share links | Yes | Yes |
| QR code scanning | Yes | — |
| QR code generation for sharing | Yes | Through share tools |
| Subscription add and refresh | Yes | Yes |
| Automatic subscription updates | Yes, while the app process is alive | Yes, including while hidden in the tray |
| Favorite servers and All/Favorites filter | Yes | Yes |
| Server ping / delay test and automatic ping sorting | Yes | Yes |
| Country flags drawn in-app | Yes | Yes |
| Connection health monitoring and recovery | Yes | Yes |
| Per-app VPN bypass | Yes | — |
| Android VPN mode | Yes | — |
| Windows system proxy | — | Yes |
| System tray | — | Yes |
| DNS configuration | Yes | Uses system/network configuration |
| In-app update check | Yes | Releases are downloaded from GitHub |

**Important platform distinction:** Android creates a VPN connection using Android's `VpnService`. Windows currently operates through the Windows system proxy using the local Xray HTTP and SOCKS inbounds. Windows system-proxy mode is not a full-device TUN VPN.

## Getting started

### 1. Install ÆNET

Download the build for your platform from the [latest GitHub Release](https://github.com/Elmoshy/aenet/releases/latest).

- **Android:** install the standalone APK. The current Android package targets arm64 devices and requires Android 7.0 (API 24) or later.
- **Windows:** run the standalone setup executable on Windows 10 or Windows 11. The application targets .NET Framework 4.8, which is included with supported Windows versions.

Only download releases from this repository or another source you have independently verified.

### 2. Add a server

Open ÆNET and use the compact **+** button beside the All/Favorites filter to import a server. You can:

- Paste a server link from the clipboard
- Enter a share link manually
- Scan a server QR code on Android
- Import a supported text file on Windows
- Add a subscription URL

Supported share-link schemes are `vless://`, `vmess://`, `trojan://`, and `ss://`.

### 3. Select and connect

Select the server you want to use, then press the main power control.

- On Android, approve the system VPN permission when Android asks for it.
- On Windows, ÆNET starts its local Xray engine and configures the Windows system proxy.

The main screen shows the connection state and relevant status information; the power/connect control turns green while connected. If a connection fails, read the displayed error and use the diagnostic or core-log tools to investigate.

### 4. Disconnect

Press the main power control again to stop the connection. On Windows, closing ÆNET also stops the managed Xray process and restores the system proxy state managed by the application.

## Managing servers

### Add and edit

ÆNET keeps each server's connection parameters in an editable server record. You can add a server manually or edit an imported server when you need to correct its name, address, port, credentials, transport, or security settings.

Only change advanced fields when you know the values required by your server provider. Incorrect transport, SNI, Reality, or credential values will prevent a connection.

### Favorites

Use the star beside a server to mark or unmark it as a favorite, and use the All/Favorites filter to narrow the list.

- Favorites are not pinned above every other server. After ping measurement, servers are sorted by ping; favorite status is only a tie-breaker.
- Favorite status is saved locally and remains associated with a matching server when its subscription is refreshed.
- Marking a server as a favorite does not select it or change the server currently in use.

Older saved server records that do not contain a favorite value are loaded as non-favorites.

### Ping and delay

A delay test helps compare server responsiveness, but it is not a guarantee of real-world throughput. A server can have a low delay and still perform poorly under load, or have a higher delay while providing a stable connection.

Every successful ping value is shown in green. After a ping-all run finishes, and after an individual ping result, measured servers are sorted automatically from lowest to highest ping. Failed and unmeasured servers go last, and favorite status is only a tie-breaker. Sorting does not change the selected or connected server.

On Windows, the application attempts a real Xray-based delay test and can use a TCP reachability test when the Xray executable is unavailable. Android prepares and tests the selected server through its engine integration.

### Share a server

Use the share action to create a share link or QR representation where supported. Treat generated links and QR codes as credentials: anyone who obtains one may be able to use that server.

## Subscriptions

A subscription is an HTTP or HTTPS URL that returns a list of supported server links, either as plain text or as Base64-encoded content.

### Add a subscription

Use the subscription action and provide the URL. ÆNET downloads the subscription content, parses supported links, and adds the resulting servers to the list.

### Refresh subscriptions

Refresh subscriptions manually from the subscription controls, or choose an automatic update interval in Settings or on the Subscriptions screen: **Off, 1, 3, 4, 5, 6, 12, or 24 hours**. The default is **6 hours** on both platforms. Each subscription becomes due independently based on its last successful update; a failed automatic refresh keeps the existing servers and is retried later.

- **Android:** automatic updates run while the app process is alive, including checks when the app starts or returns to the foreground. If Android kills the app, no update runs in the background; a due subscription is refreshed the next time the app opens.
- **Windows:** automatic updates also run while the app is hidden in the system tray.

### Preserved server preferences

When a refreshed subscription contains a server that matches an existing entry, ÆNET retains relevant local settings, including the server identity and certificate pin/fragment preferences. Favorite status is also preserved. This prevents a routine subscription refresh from needlessly erasing those local choices.

A server removed by the subscription provider may disappear from the refreshed subscription list. Keep a separate copy of any configuration you cannot recover from its provider.

Subscription URLs can contain access tokens. Treat them as private credentials and do not post them in screenshots, logs, or public issue reports.

## Connection monitoring and recovery

ÆNET does more than start the Xray process. Its connection guard monitors the state of the active connection and checks whether traffic is actually flowing through the tunnel.

Depending on the platform and enabled settings, the guard can:

1. Observe connection state changes
2. Check tunnel health and traffic response
3. Attempt to restart a connection that has stopped responding
4. When automatic failover is enabled and the connected server fails, switch to the lowest-ping measured server whose name advertises a speed greater than 30 Mbps (for example, `41Mbps`)
5. Keep retrying according to the Android keep-alive setting

A displayed **Connected** state means the engine reports an active connection. If the health monitor reports no response, the interface can distinguish that condition from a healthy tunnel.

Recovery behavior is configurable. Automatic reconnect, automatic server switching, and persistent keep-alive behavior can be enabled or disabled in Android settings. Recovery depends on Android background execution rules, network availability, server availability, and the permissions already granted to the app. The **U·A** badge shown in the interface means **Unverified Allowed**: the certificate is unverified, but the connection is still allowed.

## Android features

### VPN connection

ÆNET uses Android's `VpnService` to route device traffic through the Xray engine. Android displays its VPN indicator while the VPN is active.

### Per-app bypass

Choose applications that should bypass the ÆNET VPN. Android's installed-app visibility and VPN rules determine which applications can be selected and how their traffic is routed.

### Connection settings

The Android settings screen includes:

- **Restart automatically:** retry the tunnel when it stops working
- **Switch server automatically:** try another server when recovery by restarting is unsuccessful
- **Pin certificates automatically:** allow the app to pin the certificate presented by a server when the normal certificate check fails
- **Detailed core log:** enable more verbose engine logging; this can use additional battery
- **Never give up:** keep retrying and switching servers instead of stopping after a limited number of failures
- **Start after reboot:** attempt to reconnect to the last server after the device restarts; an initial connection and VPN permission grant are required
- **Battery optimization:** open Android's battery-optimization settings
- **Block connections without VPN:** open Android VPN settings, where Always-on VPN and the system-level block-without-VPN option can be configured
- **DNS:** configure primary and secondary IPv4 DNS addresses; the default primary DNS is `1.1.1.1`

Some Android settings open system screens and must be confirmed by the user. Device manufacturers may apply additional background-process restrictions.

### Diagnostics and logs

Use **Diagnose selected server** to run connection checks and help identify where a connection is failing. The core log provides additional engine details for troubleshooting.

### In-app updates

Android checks the latest stable GitHub Release and can notify you when a newer version is available. You can also check manually.

When ÆNET is connected, updater requests use the local Xray SOCKS inbound so update traffic can travel through the active tunnel. Before installing a downloaded update, ÆNET verifies the APK against the release's `SHA256SUMS.txt` file using SHA-256. A checksum mismatch causes the download to be rejected.

Android may require permission to install applications from the source used to open the downloaded APK.

## Windows features

### System proxy

Windows uses the local Xray inbounds:

| Proxy | Local address |
|---|---|
| HTTP | `127.0.0.1:10809` |
| SOCKS | `127.0.0.1:10808` |

ÆNET configures the Windows system proxy while connected. This is a system-proxy configuration, not a TUN interface: applications that ignore the Windows system proxy may not send their traffic through ÆNET.

### System tray

Minimizing the main window sends ÆNET to the notification area near the Windows clock. Use the tray icon to restore the window or access its exit action. The application keeps its connection active while minimized.

### Server and connection tools

The Windows interface includes server import and editing, subscription management, favorite servers, delay testing, connection status, and access to the Xray core log. At narrow widths it switches to the same phone-like layout as Android: a large centered connection card and power control, server filters with the compact **+** button, server cards, and bottom navigation.

The application manages the Xray process it starts. A Windows Job Object is used so the engine process does not remain running after the application exits.

### Windows requirements

- Windows 10 or Windows 11
- .NET Framework 4.8
- The release installer includes the application and its Xray engine dependency

## How ÆNET works

ÆNET uses a platform-specific interface and service layer around the Xray proxy engine.

```mermaid
flowchart TD
    A[Server link or subscription] --> B[Link parser]
    B --> C[Editable server record]
    C --> D[Xray configuration builder]
    D --> E[Xray engine]
    E --> F[Remote proxy server]
    G[Connection guard] --> E
    G --> H[Health checks and recovery]
    subgraph Android
      I[Android VpnService] --> E
      J[Per-app bypass and DNS settings] --> I
    end
    subgraph Windows
      K[Windows system proxy] --> L[127.0.0.1:10809 HTTP / 10808 SOCKS]
      L --> E
      M[Notification area] --> N[Windows app lifecycle]
      N --> E
    end
```

The general connection flow is:

1. A share link or subscription is parsed into a structured server record.
2. The configuration builder converts that record into an Xray outbound configuration.
3. The platform starts and controls its Xray engine integration.
4. The platform routes traffic through the engine using Android VPN mode or the Windows system proxy.
5. The connection guard monitors health and performs configured recovery actions.

The Android and Windows applications implement their platform integration separately. They share the same product purpose and supported server concepts, while operating within the networking and lifecycle rules of their respective operating systems.

## Downloads and verification

All official release downloads are published on the [GitHub Releases page](https://github.com/Elmoshy/aenet/releases).

A stable release includes standalone files:

| File | Description |
|---|---|
| `AENET-Android-<version>.apk` | Android installer |
| `AENET-Windows-<version>-Setup.exe` | Windows installer |
| `SHA256SUMS.txt` | SHA-256 checksums for the release installers |

The Windows portable build is also published as a GitHub Actions artifact for the corresponding build workflow. It is not the standalone Windows installer attached to a stable release.

### Verify a download on Windows

Open PowerShell in the folder containing the downloaded file and run:

```powershell
Get-FileHash .\AENET-Android-vX.Y.Z.apk -Algorithm SHA256
Get-FileHash .\AENET-Windows-vX.Y.Z-Setup.exe -Algorithm SHA256
```

Compare each hash with the matching filename in `SHA256SUMS.txt`. Replace the example version with the version you downloaded. Do not install a file if its checksum does not match.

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

A version tag matching `v*` triggers the release workflow. The release workflow builds Android and Windows, waits for both builds, collects the standalone APK and Windows setup executable, generates `SHA256SUMS.txt`, and publishes the files to GitHub Releases.

Android release builds require the repository's Android signing configuration. The Android workflow uses the `KEYSTORE_B64` and `KEYSTORE_PASSWORD` secrets and reads the key alias from the keystore. For a keystore that requires a separate key password, configure `KEY_PASSWORD` as well.

Development workflow builds may use a temporary Android signing key when release signing is not required. APKs signed with a temporary key cannot update an installation signed with a different key; uninstalling the old app may be necessary before installing such a development build.

Android version codes are generated from single-digit semantic version components using:

`versionCode = MAJOR × 100 + MINOR × 10 + PATCH`

For example, `1.1.2` produces version code `112`. Keep each version component to a single digit while using this scheme.

## Privacy and local data

ÆNET is designed as a client for user-supplied servers.

- The application does not include advertisements, analytics, or an account system.
- Server configurations are stored locally on the device.
- Windows stores its server list under `%APPDATA%\BatV2\servers.json`.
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

## Contributing

Bug reports, reproducible issues, and code contributions are welcome.

Before opening an issue:

1. Search existing issues for the same problem.
2. Use the latest official release when possible.
3. Include the platform and version, steps to reproduce, and sanitized logs.
4. Never include private server links, passwords, UUIDs, subscription URLs, or local server-list files.

For security vulnerabilities, follow [SECURITY.md](SECURITY.md) instead of opening a public issue.

## License

ÆNET's original source code is released under the [MIT License](LICENSE).

The Xray engine and other bundled or build-time dependencies are distributed under their respective licenses. See [NOTICE.md](NOTICE.md) for details.
