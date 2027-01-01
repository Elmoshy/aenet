; Inno Setup script. Built by the GitHub Action. Output: installer\Output\AENET-Setup.exe
; Saved as UTF-8 with a BOM: Inno reads a file without one as ANSI, which is what turned the Æ
; in Add/Remove Programs into "Ã†NET". File names, the install folder and the exe stay ASCII.
#define AppName "ÆNET"
#ifndef AppVersion
  #define AppVersion "2.2.0"
#endif

[Setup]
AppId={{B7A1D1E2-4C7A-4F1B-9A55-3E0A6C1F8B21}
AppName={#AppName}
AppVersion={#AppVersion}
; the install folder stays AENET: changing it would install a second copy beside the old one
DefaultDirName={autopf}\AENET
DefaultGroupName=AENET
DisableProgramGroupPage=yes
UninstallDisplayIcon={app}\AENET.exe
UninstallDisplayName={#AppName}
SetupIconFile=..\icon.ico
OutputDir=Output
OutputBaseFilename=AENET-Setup
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern
ArchitecturesInstallIn64BitMode=x64compatible
; per-user install by default (no admin prompt). The wizard lets you pick all users
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
CloseApplications=yes
RestartApplications=no

[Tasks]
Name: "desktopicon"; Description: "Create a desktop shortcut"; GroupDescription: "Shortcuts:"

[InstallDelete]
Type: files; Name: "{app}\BatV2.exe"
Type: files; Name: "{autoprograms}\BatV2.lnk"
Type: files; Name: "{autodesktop}\BatV2.lnk"
; shortcuts from the builds that wrote the name in plain ASCII
Type: files; Name: "{autoprograms}\AENET.lnk"
Type: files; Name: "{autodesktop}\AENET.lnk"

[Files]
Source: "..\dist\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
; the shortcut is a file name, but Windows and NTFS handle the ligature, and the script is UTF-8
; with a BOM, so the Start menu entry reads ÆNET like the rest of the app
Name: "{autoprograms}\ÆNET"; Filename: "{app}\AENET.exe"
Name: "{autodesktop}\ÆNET"; Filename: "{app}\AENET.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\AENET.exe"; Description: "Launch {#AppName}"; Flags: nowait postinstall skipifsilent

[UninstallRun]
; stop the app and the proxy guard (both are AENET.exe, and Windows then kills xray with the app),
; and make sure the system proxy is not left on
Filename: "{sys}\taskkill.exe"; Parameters: "/F /IM AENET.exe"; Flags: runhidden; RunOnceId: "KillApp"
; and the proxy guard task goes with it
Filename: "{sys}\schtasks.exe"; Parameters: "/Delete /F /TN ""AENET Proxy Guard"""; Flags: runhidden; RunOnceId: "RemoveProxyGuard"

[Code]
function InitializeSetup(): Boolean;
var
  Release: Cardinal;
begin
  Result := True;
  if not RegQueryDWordValue(HKLM, 'SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full', 'Release', Release) or (Release < 528040) then
    Result := MsgBox('ÆNET needs .NET Framework 4.8. Windows 11 and recent Windows 10 already have it.' + #13#10 +
      'If the app does not start, update Windows or install it from Microsoft.' + #13#10#13#10 +
      'Continue anyway?', mbConfirmation, MB_YESNO) = IDYES;
end;

// the app is killed on uninstall, so it cannot restore the proxy itself: turn our own proxy off (and only ours)
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  Server: String;
begin
  if CurUninstallStep = usUninstall then
    if RegQueryStringValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Internet Settings', 'ProxyServer', Server) then
      if Pos('127.0.0.1:10809', Server) > 0 then
        RegWriteDWordValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Internet Settings', 'ProxyEnable', 0);
end;
