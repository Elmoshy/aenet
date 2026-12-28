# Changelog
All notable changes are listed here. Format based on Keep a Changelog.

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
