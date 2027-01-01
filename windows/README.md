# ÆNET for Windows

Native WPF app on .NET Framework 4.8 (included in Windows 10 1903+ and Windows 11). It writes an Xray config, runs
`xray.exe` hidden, and switches the Windows system proxy (127.0.0.1:10809 http, 10808 socks). A Windows Job Object makes
sure xray dies with the app.

The system proxy is only switched on once the engine really answers on 10809, and it is switched off the moment the
engine dies, so Windows never keeps pointing at a closed port. A hard kill (End task, a power cut) is covered by a
per-user scheduled task the app installs for itself on first run (`AENET.exe --proxy-guard`, once a minute); it only
ever restores the settings saved before ÆNET switched the proxy on. The build runs `AENET.exe --proxy-guard-self-test`
to walk that whole promise on a real Windows machine.

    dotnet publish BatV2.csproj -c Release -o out
    # put xray.exe in dist\xray\ next to BatV2.exe, then:
    ISCC.exe installer\BatV2.iss

Not yet: TUN (system wide) mode, tray icon, true delay test.
