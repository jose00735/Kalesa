; Instalador de Kalesa IA · Estación
Unicode true
!include "MUI2.nsh"
!define APP "Kalesa IA Estacion"
!define VERSION "1.3.0"
Name "Kalesa IA · Estación"
OutFile "KalesaIA-Estacion-Instalador-${VERSION}.exe"
InstallDir "$PROGRAMFILES64\Kalesa IA"
RequestExecutionLevel admin
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "Kalesa IA Estacion"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "CompanyName" "Kalesa Belleza Integral"
VIAddVersionKey "FileDescription" "Instalador de Kalesa IA Estacion"
VIAddVersionKey "LegalCopyright" "Kalesa Belleza Integral"
SetCompressor /SOLID lzma

!define MUI_ICON "..\recursos\icono.ico"
!define MUI_UNICON "..\recursos\icono.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\kalesa-estacion.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Abrir la estación ahora"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Spanish"

Section "Instalar"
  nsExec::Exec 'taskkill /F /IM kalesa-estacion.exe'
  nsExec::Exec 'taskkill /F /IM llama-server.exe'
  SetOutPath "$INSTDIR"
  File "..\target\release\kalesa-estacion.exe"
  File "LEEME.txt"
  WriteUninstaller "$INSTDIR\Desinstalar.exe"
  CreateDirectory "$SMPROGRAMS\Kalesa IA"
  CreateShortcut "$SMPROGRAMS\Kalesa IA\Kalesa IA Estacion.lnk" "$INSTDIR\kalesa-estacion.exe"
  CreateShortcut "$SMPROGRAMS\Kalesa IA\Desinstalar.lnk" "$INSTDIR\Desinstalar.exe"
  CreateShortcut "$DESKTOP\Kalesa IA Estacion.lnk" "$INSTDIR\kalesa-estacion.exe"
  ; Permite que el teléfono llegue a la estación, solo desde la red local
  nsExec::Exec 'netsh advfirewall firewall delete rule name="Kalesa IA Estacion"'
  nsExec::Exec 'netsh advfirewall firewall add rule name="Kalesa IA Estacion" dir=in action=allow protocol=TCP localport=8765 remoteip=localsubnet profile=any'
  nsExec::Exec 'netsh advfirewall firewall add rule name="Kalesa IA Estacion" dir=in action=allow protocol=UDP localport=5353 remoteip=localsubnet profile=any'
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "DisplayName" "Kalesa IA · Estación"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "DisplayVersion" "${VERSION}"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "Publisher" "Kalesa Belleza Integral"
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "UninstallString" '"$INSTDIR\Desinstalar.exe"'
  WriteRegStr HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "DisplayIcon" "$INSTDIR\kalesa-estacion.exe"
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "NoModify" 1
  WriteRegDWORD HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA" "NoRepair" 1
SectionEnd

Section "Uninstall"
  nsExec::Exec 'taskkill /F /IM kalesa-estacion.exe'
  nsExec::Exec 'taskkill /F /IM llama-server.exe'
  nsExec::Exec 'netsh advfirewall firewall delete rule name="Kalesa IA Estacion"'
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "KalesaIA"
  DeleteRegKey HKLM "Software\Microsoft\Windows\CurrentVersion\Uninstall\KalesaIA"
  Delete "$INSTDIR\kalesa-estacion.exe"
  Delete "$INSTDIR\LEEME.txt"
  Delete "$INSTDIR\Desinstalar.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\Kalesa IA\*.lnk"
  RMDir "$SMPROGRAMS\Kalesa IA"
  Delete "$DESKTOP\Kalesa IA Estacion.lnk"
  MessageBox MB_YESNO "¿Borrar también los modelos descargados y la configuración? (pueden ocupar más de 20 GB)" IDNO fin
    RMDir /r "$LOCALAPPDATA\KalesaIA"
  fin:
SectionEnd
