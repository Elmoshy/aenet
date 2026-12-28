# Changelog
All notable changes are listed here. Format based on Keep a Changelog.

## [2.3.0]
### Added
- Android: a one-tap button in the header (a line-art devil). It disconnects what is running, measures every server, and connects the fastest one; the button stays still while the three steps run (no animation), each step is named in a short message, a dead end says which one it hit (nothing to measure, a tunnel that would not stop, or no server that answered), and the button is ready again the moment the run ends. The plain ping button next to it is unchanged.

### Changed
- Android: the list number is a real delay again, measured the way v2rayNG does it. Each server is timed by bringing up a temporary core with that server's own outbound, sending one HTTP request through it and closing it: the inbounds move to free ports first, so a test never fights the live tunnel. Three run at a time, each with a nine second ceiling, and every result is logged ("real delay <name>: 210 ms (HTTP 204)" or the reason it failed). A load of the list starts the first six and leaves the rest to the ping button, because each test brings up its own core. The connect card now carries the honest number: ten HTTP requests through the core's own SOCKS port, median, measured after a connect and once a minute while connected, and again on a tap. Every attempt is logged with its own time, the host and the HTTP status ("tunnel ping 3/10: 78 ms, www.gstatic.com, HTTP 204"), the diagnostics tab shows the median, how many of the ten answered and the samples themselves, so the number can be checked instead of trusted.
- Android: the list measures its servers when it loads instead of waiting for the ping button, so no row sits on "- ms" after the list appears; a row that fails says why (timeout, refused) rather than a dash.
- Android: the connect card reports the speed the tunnel actually moves. The core in this build (Xray 1.8.23) answers its own stats query with 0, so the card read 0.0 B/s for a whole session; the number now comes from the bytes this app's own socket moves each second, and the engine's number is used whenever it is real.
- Android: the floating card is a narrower grey panel, lifted clear of the tabs. It was full width and dark enough to read as one more action button next to the green ones, so it is narrower, sits higher and carries a grey fill; it stays opaque, so nothing behind it shows through.
- Android: the floating card is opaque (#0B0B0B). At 90% plus a blur the server names scrolling underneath still read through, so the backdrop copy and its blur are gone: nothing behind the card can read through, and nothing is composited on every scroll frame.

### Fixed
- Android: one place decides the SNI, and it only ever reads the server it is building. `OutboundBuilder.effectiveSni` takes the link's `sni`, else the ws/host the link carries, else the server's own hostname when the core dials its IP; the TLS `serverName` and the REALITY `serverName` both come from it. Nothing falls back to another server or to a shared value, which is what a rejected certificate usually turns out to be.

### Added
- Android: the log names the SNI of every config the app builds, one line per server (`name: sni … | protocol/network/security | core`), so a wrong name is visible before the core is asked. The proxy speed test logs the server it goes through; it uses the running core's own outbound, so it presents the same SNI as the tunnel.

## [2.2.9]
### Changed
- Android: the ping in the list is a plain TCP connect to the server's own port, not a request through the tunnel. Through the tunnel the number carried the proxy, multiplexing and the core's queue, so a healthy server could read five seconds. A connect answers in milliseconds and does not enter the tunnel at all.
- Android: a failed server says why. The row shows timeout, refused, cert or reset instead of a bare "fail", and the log keeps the longer sentence. A port that never answers, a refused connection and a rejected certificate are now three different things on screen.
- Android: the connect card is lighter glass: the blur alone, no stroke layer and no shadow, with a slightly lighter fill.

## [2.2.8]
### Changed
- Android: multiplexing is on by default again, in the shape the core in this build reads. Xray 1.x keeps mux on the outbound (`mux.enabled`, concurrency 8, `xudpConcurrency` 8), so requests and the tunnel's DNS share a connection instead of each paying a handshake; 26.x keeps `settings.multiplex`. One connection per server instead of one per request is what the ping and the first seconds of a download feel.
- Android: a server this core cannot carry says so. `CoreCompat.unsupported` reports xhttp on the 1.x core before the core is asked, so the connect card and the log show the reason instead of a bare failure.

## [2.2.7]
### Added
- Android: "Block UDP except DNS" on the Settings tab, on in this build. The relay carries the tunnel's own DNS and nothing else: a rule sends UDP port 53 to the proxy and every other UDP flow to the block outbound, so QUIC and whatever else an app opens over UDP cannot starve the relay while TCP carries the real traffic.
- Android: a UDP relay switch, on by default. Off starts tun2socks without `--enable-udprelay`; note that this also cuts the tunnel's DNS, which only reaches its server through that relay.

## [2.2.5]
### Changed
- Android: this build carries the Xray core the engine module ships, 1.8.23, the one the app ran before the upgrade, with everything else in 2.2.4 (IPv6 through the tunnel, the MTU setting, the Mux and QUIC switches, the proxy speed test). `android/xray.version` says `bundled`.
- Android: the config follows the core. `CoreCompat` reads the core's own version at start; 1.x gets the nested outbound settings (`settings.vnext`, `settings.servers`) and `allowInsecure` for a server whose certificate needs it, 26.x keeps the flat settings and the certificate pin. 26.x rejects the nested form and 1.x rejects the flat one, so the shape cannot be guessed: it is read from the core.

## [2.2.4]
### Changed
- Android: the APK carries Xray 26.1.23, the core the app that works on the same server runs. `android/xray.version` names the core; `bundled` keeps the engine module's own libv2ray.aar (Xray 1.8.23). Every downloaded core is checksum pinned, so a changed asset fails the build instead of shipping a different core.

### Fixed
- Android: the tunnel carried IPv4 only. The tun got an IPv4 address and a default IPv4 route and nothing else, and tun2socks was started without an IPv6 address, so every IPv6 attempt left the phone outside the tunnel: a page loaded over IPv4 while a download or a speed test, which the CDNs serve over IPv6 first, stalled with no error. The tun now also takes `fdfe:dcba:9876::1/126` and a default IPv6 route, and tun2socks is given `--netif-ip6addr fdfe:dcba:9876::2`; the BadVPN build behind it has a full IPv6 path once that address is set.

### Added
- Android: an IPv6 switch on the Settings tab, on by default, so the next test can put IPv6 back outside the tunnel and compare.

## [2.2.3]
### Changed
- Android: the defaults now follow the app that works on the same server (NetMod), so the two paths differ only where we know why. Mux is off, the QUIC block is off, the DNS pair is 1.1.1.1 + 1.0.0.1, and the server's own address is still resolved on the local network before the tunnel is entered, the way NetMod does it.
- Android: the tunnel MTU is 1280 by default on both the tun interface and tun2socks, down from 1400 and from the Ethernet 1500 before that. A mobile path carries 1280 without splitting or dropping a packet, and the userspace TCP stack behind tun2socks is far more sensitive to a dropped packet than the kernel is.
- Android: the MTU is a setting now: a slider and a number field, 1200 to 1500, clamped where it is read. Reconnect to apply.

### Added
- Android: Speed test (proxy path) in Settings. It downloads 10 MB through the running tunnel's SOCKS port with tun2socks out of the way, so a fast number here next to a slow browser puts the limit in the tun2socks layer rather than in the server or the network.
- Android: Mux and Block QUIC sit on the Settings tab as switches, both off by default, so the next test can turn one on at a time.

## [2.2.2]
### Fixed
- Android: throughput. The tun interface and tun2socks were both set to an MTU of 1500, the Ethernet default; both are 1400 now, which is what a mobile path carries without splitting or dropping packets. The UDP relay's flow limit went from badvpn's 255 to 512, and QUIC (UDP 443) is sent to the block outbound so browsers and video apps fall back to TCP instead of going through the relay, which is the slowest part of the path. The switch is on the Settings tab and can be turned off.
- Android: multiplexing is on by default, and written where the current core actually reads it (`settings.multiplex`, `maxInnerConns` 8, `xudpMaxInnerConns` 8). The old outbound-level `mux` object is ignored by this core. Without multiplexing every request and every DNS question was its own TCP + TLS + WebSocket connection to the server, so a page that opens thirty connections paid thirty handshakes.
- Android: a failed probe no longer restarts a tunnel that is still carrying traffic. A speed test or a large download starves the small probe for as long as it runs, and three starved probes in a row used to tear the tunnel down mid-transfer, which is the "it passes some speed and then cuts" case. Traffic seen in the last 20 seconds now wins over a failed probe.
- Android: a live tunnel is probed every 45 s instead of 25 s. The probe is one request through the tunnel, so the old beat was 144 requests an hour sharing the path with the user's traffic.

### Added
- Android: after a subscription update the certificates of the new servers are read in the background, three at a time, and saved as pins. A refreshed list is ready and green without opening each server, and a server whose certificate cannot be read is left exactly as it was.

### Changed
- Android: the connect card is glass now: rounder corners, smaller, and on API 31+ it sits on a blurred copy of the list behind it; below API 31 it falls back to a solid fill.
- Android: one home per command. The menu keeps the list actions (ping all, best connection, recent connections, delete all servers); the drawer keeps the network tools (my IP, host to IP, host checker, share app) and no longer repeats the log, About or the DNS changer; the Settings tab keeps every switch, including Fragment and Mux, which used to exist only on the other screen; the DNS/battery/VPN screen keeps only what a switch cannot do.

## [2.2.1]
### Fixed
- Android: pressing Connect could do nothing at all and leave the screen on "Connecting..." for ever. Xray 26 removed the nested outbound settings (`settings.vnext`, `settings.servers`): the address and the port sit flat inside `settings` now. The engine module still looked for the nested form, could not read the address, refused the whole config, and `V2rayController.startV2ray` returned without starting a service. `android/scripts/patch_core.py` now patches `Utilities.refillV2rayConfig` to read the flat settings (keeping the old shapes as a fallback) and to leave the config usable when no address can be read.
- Android: a start that never reports CONNECTED is no longer waited on for ever. After 25 seconds the card goes back to Disconnected and shows the tail of the core log, so the next tap is a fresh attempt instead of a stuck Cancel.

### Changed
- Android: the connection area is a floating card over the server list instead of a fixed panel above it. It shows the state (Disconnected / Connecting... / Connected), the selected server and the connect button on one line, with download, upload, duration and ping under it while connected, and the list scrolls under the card.
- Android: Settings lives only in the bottom bar; the drawer no longer repeats it.

## [2.1.3]
### Fixed
- Android: the app could reconnect over and over and cut the connection each time. One drop could queue two recoveries and every recovery restarts the tunnel, and a start that took longer than 12 seconds was started a second time while the first one was still connecting. The guard now runs one recovery at a time, keeps at least 20 seconds between them, backs off exponentially after a failed attempt (15s doubling to 5 minutes), ignores probes during the first 20 seconds after a connect, and never stops a tunnel that is still starting. A user stop cancels any queued recovery.

## [2.1.2]
### Changed
- Version-only release: same code as 2.1.1, with Android `versionName` 2.1.2 / `versionCode` 212 and Windows assembly and file version 2.1.2, so an installed 2.1.1 is offered the update.

## [2.1.1]
### Changed
- Reverted the 3D interface pass that shipped in 2.1.0. Android and Windows are back to the 2.0.2 look and behaviour: the Windows sidebar and wide layout are back, and the Android cards, buttons, navigation, scrollbars and animations are as they were.

## [2.1.0]
### Changed
- 3D interface pass from a design mock: raised cards, buttons and power disc, one column at every window size, a white navigation pill and no visible scrollbars. Reverted in 2.1.1.

## [2.0.2]
### Changed
- Ping checks the port first (1.5 s limit), then sends one request (3 s limit).
- Android tests four servers at a time.

### Fixed
- New servers with an untrusted or mismatched certificate could fail to ping.
- A stuck delay test could let native work pile up.
- Windows no longer rejects UDP transports in the TCP pre-check.

## [2.0.1]
### Added
- Universal, arm64-v8a and armeabi-v7a APKs. The in-app updater picks the matching one.

### Changed
- Servers stay on the one you select. Automatic switching was removed.
- Start after reboot waits for a validated network.

### Fixed
- Garbled app name in Windows Add/Remove Programs.
- Ping button could stay busy after rotating the screen.
- Connecting on Windows no longer stops running pings.

## [2.0.0] - 2026-12-21
### Changed
- Android and Windows: redesigned interface with a central connection panel, visible Servers / Subscriptions / Diagnose / Settings navigation, clearer server cards, and a compact Add button beside the filters.
- Windows: narrow windows now match the Android layout; wide windows keep the sidebar layout.
- Ping results are green and servers auto-sort by lowest ping.
- Subscription auto-update interval is configurable (Off, 1, 3, 4, 5, 6, 12 or 24 hours).
- Android draws country flags in-app instead of relying on flag emoji support.

## [1.1.4] - 2026-12-20
### Fixed
- Windows: the New server / Edit server dialog, the Core log and the Share link box scroll without a scrollbar, the same as the server list, with the same fade at the bottom edge to show there is more below.

## [Earlier]
### Changed
- User-visible text uses the ÆNET spelling everywhere, the installer included, while file names, paths, registry keys and the exe stay ASCII. The installer is saved as UTF-8 with a BOM, which is what fixes the "Ã†NET" that appeared in Add/Remove Programs.
- Windows sorts the server list the same way Android does: measured pings ascending, a favorite only breaking ties.
### Removed
- Automatic server switching (failover). The guard retries and keeps the connection alive on the selected server only, on both platforms; the README and the 2.0.0 notes no longer describe a feature the app does not have.
### Added
- Windows: wide windows (1000 px and up) switch to a two column layout with a connection strip across the top. Below that the window looks as it did.
- Windows: the server list has no scrollbar any more. A fade at the bottom edge shows when there is more below.
- Windows: country chips replace the flag emoji, which Windows paints as two letters.
### Fixed
- Windows: the tray balloon, the exit dialog and the About box showed "AENET" with garbled characters.
- Windows: minimize goes to the tray (notification area). Left click opens, right click has Open and Exit. Starting the app again brings the hidden window forward.
- Windows: closing with the X asks Yes or No first.
- Windows: new dark dialogs (confirm, message, text input, share, log) and dark menus without the white boxes.
- Android: the app steps aside when another VPN app (NetMod and others) takes the VPN slot instead of taking it back.
- Android: the QR scanner follows the phone orientation.
- Ping and Share buttons on every server row in both apps. Share shows a QR code and the link with a copy button (Android also has Send).
- Share links (LinkBuilder) import back into the same server on Android and Windows. Pin and fragment travel as pcs and fragment.
- Windows: certificate auto pin is the default for every TLS server (same logic as Android). The insecure option is gone.
- Windows: real delay test through a private Xray (falls back to a TCP test when xray.exe is missing).
- Windows: layout now matches Android (header, Add button, More menu, server cards). See docs/UI-SPEC.md.
- Windows 10/11 app (.NET Framework 4.8, WPF) with the same AMOLED look as the Android app.
- Windows installer (Inno Setup) and portable build.
- Server editor with every field, add by hand, paste, subscriptions, ping.
- Android app: Trojan, VLESS, VMess, Shadowsocks, QR, subscriptions, diagnose screen.
