; Inno Setup script for the Windows installer (compiled by windows/build.sh, Inno Setup under Wine on the hub).
; x64 build (also runs on Windows 11 on ARM, emulated). Per-user install (no administrator prompt) into
; %LOCALAPPDATA%\Programs\Parnevis. Up to 1.0.7 the app was "Persian Dictation" (same AppId, so this updates it):
; the old folder, shortcuts and startup value are removed, and the app moves its settings over on first start.
; Defines passed by build.sh: Version, Build, AppDir, IconFile, OutDir.

[Setup]
AppId={{8F2B6C3E-5A47-4E8B-9C1D-2E7A3B9F4D61}
AppName=Parnevis
AppVersion={#Version}
AppVerName=Parnevis {#Version} (build {#Build})
AppPublisher=Ahmad Boorghany
VersionInfoVersion={#Version}.{#Build}
DefaultDirName={localappdata}\Programs\Parnevis
; Not the old "Persian Dictation" folder an earlier version was installed in.
UsePreviousAppDir=no
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir={#OutDir}
OutputBaseFilename=Parnevis-{#Version}-build{#Build}-Setup
SetupIconFile={#IconFile}
UninstallDisplayIcon={app}\Parnevis.exe
UninstallDisplayName=Parnevis
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern
; We close the running app ourselves (PrepareToInstall), with --quit and then taskkill.
CloseApplications=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "startup"; Description: "Start Parnevis when Windows starts"
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
; overwritereadonly: builds up to 1.0.4 build 16 were packaged with read-only files (from the JDK unpacked off the
; Mac share), which made Setup fail to replace them.
Source: "{#AppDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs overwritereadonly uninsremovereadonly

[InstallDelete]
; A new version replaces the whole folder (the bundled runtime's files change between versions).
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
; Persian Dictation 1.0.x: its folder and shortcuts (the app itself is closed first, see PrepareToInstall).
Type: filesandordirs; Name: "{localappdata}\Programs\Persian Dictation"
Type: files; Name: "{autoprograms}\Persian Dictation.lnk"
Type: files; Name: "{autodesktop}\Persian Dictation.lnk"

[Icons]
Name: "{autoprograms}\Parnevis"; Filename: "{app}\Parnevis.exe"
Name: "{autodesktop}\Parnevis"; Filename: "{app}\Parnevis.exe"; Tasks: desktopicon

[Registry]
; Same value the app's "Start with Windows" menu item writes.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "Parnevis"; ValueData: """{app}\Parnevis.exe"""; Tasks: startup

[Run]
Filename: "{app}\Parnevis.exe"; Description: "{cm:LaunchProgram,Parnevis}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; Settings, logs and (development mode) recordings, which may contain dictated speech and text.
Type: filesandordirs; Name: "{localappdata}\Parnevis"
Type: filesandordirs; Name: "{userappdata}\Parnevis"
Type: filesandordirs; Name: "{localappdata}\Persian Dictation"
Type: filesandordirs; Name: "{userappdata}\Persian Dictation"
Type: dirifempty; Name: "{app}"

[Code]
procedure StopApp(Exe: String; ImageName: String; WaitForQuit: Boolean);
var
  Code: Integer;
begin
  { Ask a running copy to quit (removes its tray icon cleanly), then make sure it's gone. }
  if FileExists(Exe) then
  begin
    if WaitForQuit then
      { Uninstall: the exe is this same build, whose --quit returns at once. Waiting matters: while the
        --quit process still ran from the app folder, the folder couldn't be removed and stayed behind, empty. }
      Exec(Exe, '--quit', '', SW_HIDE, ewWaitUntilTerminated, Code)
    else
      { Update: the installed exe may be older (builds before 1.0.4 build 15 don't know --quit and
        would just start), so don't wait on it; taskkill below ends it. }
      Exec(Exe, '--quit', '', SW_HIDE, ewNoWait, Code);
    Sleep(2000);
  end;
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/F /IM "' + ImageName + '"', '', SW_HIDE, ewWaitUntilTerminated, Code);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  StopApp(AddBackslash(WizardDirValue) + 'Parnevis.exe', 'Parnevis.exe', False);
  { An installed Persian Dictation 1.0.x (its folder is removed by [InstallDelete]). }
  StopApp(ExpandConstant('{localappdata}\Programs\Persian Dictation\Persian Dictation.exe'), 'Persian Dictation.exe', False);
  Result := '';
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  RunKey: String;
begin
  { "Start with Windows" from Persian Dictation 1.0.x pointed at its removed folder: keep it on, for Parnevis. }
  RunKey := 'Software\Microsoft\Windows\CurrentVersion\Run';
  if (CurStep = ssPostInstall) and RegValueExists(HKCU, RunKey, 'Persian Dictation') then
  begin
    RegDeleteValue(HKCU, RunKey, 'Persian Dictation');
    RegWriteStringValue(HKCU, RunKey, 'Parnevis', '"' + ExpandConstant('{app}\Parnevis.exe') + '"');
  end;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usUninstall then
    StopApp(ExpandConstant('{app}\Parnevis.exe'), 'Parnevis.exe', True);
  if CurUninstallStep = usPostUninstall then
  begin
    { Also when "Start with Windows" was turned on from the app's menu rather than by Setup. }
    RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'Parnevis');
    RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'Persian Dictation');
  end;
end;
