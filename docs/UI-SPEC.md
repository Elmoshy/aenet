# ÆNET UI spec (Android dp = Windows DIP)

One list of numbers both apps follow. Change it here first, then in both apps.
Native UI only: Android Kotlin + Views/XML, Windows C# + WPF/XAML. No WebView.

## Identity

| Item | Value |
|---|---|
| Background / panel / card / selected card | #000000 / #0B0B0B / #0B0B0B / #161616 |
| Stroke / selected stroke | #262626 / #FFFFFF, 1.5 |
| Grey / ok / warn / error | #8A8A8A / #2ECC71 / #FFB300 / #FF5252 |
| Screen padding | 16 |
| Add button | white pill, height 56, radius 28, padding 18/22 |

## Layout

| Item | Android | Windows |
|---|---|---|
| Navigation | Bottom bar: Servers / Subscriptions / Diagnose / Settings | Sidebar 216 wide at window ≥900; compact top navigation below that |
| Connection panel | Radius 26 panel, power 148 circle | Wide panel, power 104; compact panel, power 140 |
| Server list | Single column cards | Two-column card grid when wide, single column when compact |
| Default window | — | 1080×760 |

## Connection panel

- Power button, large status, selected server, error line.
- Certificate state badge. An unverified certificate is shown as allowed by
  the user's setting and never blocks connecting; this is intentional.
- Live metrics only from real engine data (ping, duration, and on Android
  download/upload from Guard). Never invent numbers.

## Server card

| Item | Value |
|---|---|
| Radius / padding / margin bottom | 16 / 14 / 10 |
| Row 1 | country badge (only when the name carries a flag or [CC]), name 16 bold white (ellipsis), favourite star, ping 14 bold |
| Row 2 | protocol · host:port · network, 12 grey |
| Row 3 | certificate badge; ping / share / edit / delete actions on the selected card only |
| Ping colours | green <80 ms, amber <130 ms, red otherwise or fail |
| Ping text | "- ms" idle, "..." testing, "123 ms" ok, "fail" error |
| Filter | All / Favorites, with server count and empty states |

## Sections

- Subscriptions: one card per real subscription (host and server count;
  Android also name and last update), update/delete per item, add, update all.
  Never display the secret subscription link.
- Diagnostics: DNS / TCP / TLS / tunnel steps run on demand only, with a
  verdict that states an unverified certificate passes and is not blocked.
- Settings: only real, working controls. "Allow unverified certificates —
  always on" is stated as a design fact, not a decorative switch.
- Every visible button must work or lead to an existing function.
