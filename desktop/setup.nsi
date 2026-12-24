Unicode true
RequestExecutionLevel user
SetCompressor /FINAL zlib
CRCCheck force
ManifestDPIAware true
!include "MUI2.nsh"
!include "FileFunc.nsh"
!include "LogicLib.nsh"
!include "x64.nsh"
!include "nsDialogs.nsh"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\LifeLens"
!define WV "Software\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"
!define MUI_ICON "..\tmp\desktop\LifeLens.ico"
!define MUI_UNICON "..\tmp\desktop\LifeLens.ico"
Name "LifeLens AI"
OutFile "..\release\windows\LifeLens-Setup.exe"
InstallDir "$LOCALAPPDATA\Programs\LifeLens"
VIProductVersion "0.1.1.0"
VIAddVersionKey "ProductName" "LifeLens AI"
VIAddVersionKey "FileDescription" "LifeLens AI Setup"
VIAddVersionKey "FileVersion" "0.1.1"
VIAddVersionKey "LegalCopyright" "Copyright 2026 Vaasu Dhawale"
ShowInstDetails nevershow
Var Isolated
Var RemoveData
Var DataRoot
Var RadioKeep
Var RadioRemove
!define MUI_WELCOMEPAGE_TITLE "Set up LifeLens AI"
!define MUI_WELCOMEPAGE_TEXT "Install LifeLens for this Windows account. Allow 1.3 GB for the app. Setup can install Microsoft Edge WebView2 if missing. Optional AI downloads are available inside LifeLens."
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\app\LifeLens.exe"
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
UninstPage custom un.DataPage un.DataPageLeave
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_OK "LifeLens requires x64 Windows."
    Abort
  ${EndIf}
  SetShellVarContext current
  StrCpy $INSTDIR "$LOCALAPPDATA\Programs\LifeLens"
  StrCpy $Isolated 0
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/ISOLATED" $1
  ${IfNot} ${Errors}
    StrCpy $INSTDIR "$LOCALAPPDATA\LifeLens-Build\install-test"
    StrCpy $Isolated 1
  ${EndIf}
  ${GetRoot} "$LOCALAPPDATA" $0
  ${DriveSpace} "$0" "/D=F /S=M" $1
  ${If} $1 < 1300
    MessageBox MB_OK "Free at least 1.3 GB on the profile drive and try again." /SD IDOK
    Abort
  ${EndIf}
FunctionEnd

Section "LifeLens AI (required)" Main
  SectionIn RO
  SetRegView 32
  ReadRegStr $0 HKLM "${WV}" "pv"
  ${If} $0 == ""
    ReadRegStr $0 HKCU "${WV}" "pv"
  ${EndIf}
  ${If} $0 == ""
  ${OrIf} $0 == "0.0.0.0"
    ${If} $Isolated == 1
      Abort
    ${EndIf}
    InitPluginsDir
    SetOutPath "$PLUGINSDIR"
    File "..\tmp\desktop\MicrosoftEdgeWebview2Setup.exe"
    DetailPrint "Installing Microsoft Edge WebView2…"
    ExecWait '"$PLUGINSDIR\MicrosoftEdgeWebview2Setup.exe" /silent /install' $1
    ${If} $1 != 0
      MessageBox MB_OK "WebView2 setup failed. Connect to the internet and retry." /SD IDOK
      Abort
    ${EndIf}
  ${EndIf}
  SetRegView 64
  IfFileExists "$INSTDIR\app\LifeLens.exe" 0 ready
    ClearErrors
    Rename "$INSTDIR\app\LifeLens.exe" "$INSTDIR\app\LifeLens.check"
    IfErrors locked
    Rename "$INSTDIR\app\LifeLens.check" "$INSTDIR\app\LifeLens.exe"
    IfErrors locked
  ready:
  DetailPrint "Installing your private search workspace…"
  SetOutPath "$INSTDIR\pending"
  ClearErrors
  !include "..\tmp\desktop\install.nsh"
  IfErrors failed
  SetOutPath "$INSTDIR"
  IfFileExists "$INSTDIR\app\LifeLens.exe" 0 activate
    ClearErrors
    Rename "$INSTDIR\app" "$INSTDIR\previous"
    IfErrors locked
  activate:
    ClearErrors
    Rename "$INSTDIR\pending" "$INSTDIR\app"
    IfErrors rollback
    WriteUninstaller "$INSTDIR\Uninstall.exe"
    ${If} $Isolated == 0
      CreateShortcut "$SMPROGRAMS\LifeLens AI.lnk" "$INSTDIR\app\LifeLens.exe"
      CreateShortcut "$SMPROGRAMS\Uninstall LifeLens.lnk" "$INSTDIR\Uninstall.exe"
      WriteRegStr HKCU "${KEY}" "DisplayName" "LifeLens AI"
      WriteRegStr HKCU "${KEY}" "DisplayVersion" "0.1.1"
      WriteRegStr HKCU "${KEY}" "Publisher" "LifeLens AI"
      WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\app\LifeLens.exe"
      WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
      WriteRegDWORD HKCU "${KEY}" "NoModify" 1
      WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
    ${EndIf}
    IfFileExists "$INSTDIR\previous\LifeLens.exe" 0 done
      StrCpy $R8 "$INSTDIR\previous"
      Call RemovePayload
    Goto done
  rollback:
    Rename "$INSTDIR\previous" "$INSTDIR\app"
  failed:
    MessageBox MB_OK "LifeLens could not finish installation. Check disk space and retry." /SD IDOK
    Abort
  locked:
    MessageBox MB_OK "Close LifeLens, including the tray icon, and retry setup." /SD IDOK
    Abort
  done:
SectionEnd

Section /o "Desktop shortcut"
  ${If} $Isolated == 0
    CreateShortcut "$DESKTOP\LifeLens AI.lnk" "$INSTDIR\app\LifeLens.exe"
  ${EndIf}
SectionEnd

Function RemovePayload
  !include "..\tmp\desktop\remove.nsh"
FunctionEnd

Function un.onInit
  SetShellVarContext current
  StrCpy $RemoveData 0
  StrCpy $DataRoot ""
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/REMOVEALL" $1
  ${IfNot} ${Errors}
    StrCpy $RemoveData 1
  ${EndIf}
  ClearErrors
  ${GetOptions} $0 "/DATAROOT=" $1
  ${IfNot} ${Errors}
    StrCpy $DataRoot $1
  ${EndIf}
FunctionEnd

Function un.DataPage
  !insertmacro MUI_HEADER_TEXT "LifeLens data options" "Choose whether to keep your LifeLens index, models, and settings."
  nsDialogs::Create 1018
  Pop $0
  ${If} $0 == error
    Abort
  ${EndIf}
  ${NSD_CreateLabel} 0 0 100% 24u "Your original files, photos and documents are NEVER deleted or modified."
  Pop $0
  ${NSD_CreateRadioButton} 0 32u 100% 18u "Keep my LifeLens data (index, models, and settings) — recommended"
  Pop $RadioKeep
  ${NSD_CreateRadioButton} 0 54u 100% 24u "Remove everything (app, index, models, cache, logs, settings, shortcuts, startup entry)"
  Pop $RadioRemove
  ${If} $RemoveData == 1
    ${NSD_Check} $RadioRemove
  ${Else}
    ${NSD_Check} $RadioKeep
  ${EndIf}
  nsDialogs::Show
FunctionEnd

Function un.DataPageLeave
  ${NSD_GetState} $RadioRemove $0
  ${If} $0 == ${BST_CHECKED}
    StrCpy $RemoveData 1
  ${Else}
    StrCpy $RemoveData 0
  ${EndIf}
FunctionEnd

Section "Uninstall"
  SetShellVarContext current
  SetRegView 64
  ${If} $INSTDIR != "$LOCALAPPDATA\Programs\LifeLens"
  ${AndIf} $INSTDIR != "$LOCALAPPDATA\LifeLens-Build\install-test"
    Abort
  ${EndIf}
  ClearErrors
  Delete "$INSTDIR\app\LifeLens.exe"
  IfErrors busy
  StrCpy $R8 "$INSTDIR\app"
  !include "..\tmp\desktop\remove.nsh"
  ${If} $INSTDIR == "$LOCALAPPDATA\Programs\LifeLens"
    Delete "$SMPROGRAMS\LifeLens AI.lnk"
    Delete "$SMPROGRAMS\Uninstall LifeLens.lnk"
    Delete "$DESKTOP\LifeLens AI.lnk"
    DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "LifeLens"
    DeleteRegKey HKCU "${KEY}"
    ${If} $RemoveData == 1
      StrCpy $DataRoot "$LOCALAPPDATA\LifeLens"
    ${EndIf}
  ${EndIf}
  ${If} $RemoveData == 1
  ${AndIf} $DataRoot != ""
    System::Call 'kernel32::SetEnvironmentVariable(t "LIFELENS_CLEANUP_TARGET", t "$DataRoot")'
    nsExec::ExecToStack `"$SYSDIR\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -Command "$$ErrorActionPreference='Stop'; $$t=[IO.Path]::GetFullPath($$env:LIFELENS_CLEANUP_TARGET); $$l=[IO.Path]::GetFullPath($$env:LOCALAPPDATA); $$ok=($$t -ieq (Join-Path $$l 'LifeLens')) -or ($$t.StartsWith((Join-Path $$l 'LifeLens-Build\'), [StringComparison]::OrdinalIgnoreCase) -and (Split-Path $$t -Leaf) -match '^(shell-test-|data-test-)'); if(-not $$ok){exit 0}; if(-not (Test-Path -LiteralPath $$t)){exit 0}; function Remove-NoFollow([string]$$p){ if(-not (Test-Path -LiteralPath $$p)){return}; $$i=Get-Item -LiteralPath $$p -Force; if($$i.Attributes -band [IO.FileAttributes]::ReparsePoint){ if($$i.PSIsContainer){[IO.Directory]::Delete($$p,$$false)}else{[IO.File]::Delete($$p)}; return }; if($$i.PSIsContainer){ foreach($$c in (Get-ChildItem -LiteralPath $$p -Force)){ Remove-NoFollow $$c.FullName }; [IO.Directory]::Delete($$p,$$false) } else { [IO.File]::Delete($$p) } }; $$root=Get-Item -LiteralPath $$t -Force; if($$root.Attributes -band [IO.FileAttributes]::ReparsePoint){exit 0}; foreach($$n in @('Database','VectorIndexes','Models','Thumbnails','Cache','Logs','Configuration','Temporary','Backups','session.lock')){ Remove-NoFollow (Join-Path $$t $$n) }; if(-not (Get-ChildItem -LiteralPath $$t -Force)){ [IO.Directory]::Delete($$t,$$false) }"`
    Pop $0
    Pop $1
    System::Call 'kernel32::SetEnvironmentVariable(t "LIFELENS_CLEANUP_TARGET", i 0)'
  ${EndIf}
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  Goto end
  busy:
    MessageBox MB_OK "Exit LifeLens before uninstalling." /SD IDOK
    Abort
  end:
SectionEnd
