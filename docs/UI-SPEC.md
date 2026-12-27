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
| Navigation | Bottom bar: Servers / Subscriptions / Diagnose / Settings | Bottom bar, same four items, full labels |
| Connection panel | No box around it, power 128 disc | No box around it, power 116-144 disc by width |
| Server list | Single column cards | Single column cards, content column capped at 560 and centred |
| Default window | — | 520×860 |

One column on both apps at every window size: there is no sidebar or rail, and
no layout switches at 900 any more.

## Materials (3D)

The raised look of the mock's phone column, on both apps:

| Item | Value |
|---|---|
| Card face | vertical gradient #131416 → #0B0B0D, 1 stroke #24262B, radius 16 |
| Selected card face | vertical gradient #1E2024 → #17181B, 1.5 stroke #FFFFFF |
| Ledge | dark #050506 sitting 3 below the face; light #8D9098 under white buttons |
| White button face | vertical gradient #FFFFFF → #E2E4E8, light ledge, soft shadow |
| Dark button face | vertical gradient #1F2024 → #161719, dark ledge |
| Power disc | gradient #33353A → #0C0C0D, green #3DDC84 → #23A862 when connected, amber face while connecting |
| Active navigation item | raised white pill, dark icon and label |
| Press | the face sinks 2-3 and springs back (Windows: 80 ms down, 180 ms back with ease-out; Android: 90/190 ms) |
| Hover | a 4-10% veil fades in over 140-200 ms, nothing snaps |
| Page change | fade in over 170 ms with a 6 rise, no bounce |

No scrollbar is ever drawn on either app: the wheel, keys and touch still
scroll, and the fade at the bottom edge is the only sign that there is more.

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
