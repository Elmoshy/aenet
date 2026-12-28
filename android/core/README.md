# Android Go binding (`libv2ray`)

The Xray core behind ÆNET's Android engine, as a gomobile binding. The app talks to it through
`libv2ray.Libv2ray` (test a config, time a request through an outbound, run the core behind the
VPN service).

The binding comes from [dev7dev/AndroidLibXrayLite](https://github.com/dev7dev/AndroidLibXrayLite)
(LGPL-3.0), which is the fork the engine module [dev7dev/V2ray-Android](https://github.com/dev7dev/V2ray-Android)
is built against. It lives here so the Xray version is ours to pin: `go.mod` names it, and the
`Core` workflow builds `libv2ray.aar` from this directory on every run.

| | |
|---|---|
| Xray-core | pinned in `go.mod` (module version `v1.YYMMDD.0` = tag `vYY.M.D`) |
| Go | the `go` line in `go.mod`; Xray refuses to build on an older toolchain |
| Output | `libv2ray.aar` with `libgojni.so` for arm64-v8a, armeabi-v7a, x86 and x86_64 |

## What we changed from upstream

- `MeasureOutboundDelay` used to do `config.App = config.App[:5]`, which assumed the app list of the
  1.8 series. It now only trims when there is something to trim, so a config without a router section
  cannot panic. Nothing else in the binding is modified.

## Building it by hand

The CI job is the supported way (it has the NDK and the exact Go toolchain). Locally:

```sh
export ANDROID_NDK_HOME=/path/to/ndk
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20240506190922-a1a533f289d3
gomobile init
gomobile bind -target=android/arm64,android/arm,android/amd64,android/386 -androidapi 21 -o libv2ray.aar .
```

The `Core` workflow also adds `assets/geoip.dat` and `assets/geosite.dat` to the aar; the engine
module copies them out of the APK at start, so an aar without them breaks routing rules that use
`geoip:`/`geosite:`.
