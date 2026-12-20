; QLogg setup for one Windows target. dist.xml runs makensis with:
;   VERSION     the version text (0.2.0-rc1)
;   VI_VERSION  four numbers for the file properties (0.2.0.0)
;   FILES       the include NsisFiles.java writes for the bundle tree
;   ART         the folder InstallerArt.java writes the bitmaps and art.nsh to
;   ICON, LICENSE, OUTFILE
;   PORTABLE    the portable.txt marker the portable choice writes
; Optional SIGN_INSTALLER and SIGN_UNINSTALLER name a command makensis runs
; on the build host with the file as its argument.
;
; Silent use: /S plus /MACHINE, /USER or /PORTABLE, optionally /DESKTOP and
; /NOEXPLORERMENU, and optionally /D=<folder> as the last argument. /S alone
; installs for the current user, or upgrades the all-users install when the
; caller is elevated and one exists. /DESKTOP adds the desktop shortcut to a
; regular install; /NOEXPLORERMENU clears the Explorer menu component. A
; silent install never starts QLogg; /MACHINE needs an elevated caller and
; otherwise exits 5 with a message on standard error. A per-user install exits
; 3 with a message when Windows gives no $LOCALAPPDATA. A folder whose path the
; system ANSI code page cannot represent exits 6 with a message; a folder
; CheckDir refuses for another reason exits 2, with the reason on standard error.
; /MACHINE outside $PROGRAMFILES64, or over an all-users install outside it,
; exits ${OUTSIDE_PROGRAM_FILES_EXIT} the same way. Setup and the uninstaller exit 7
; with a message, changing nothing, while QLogg runs from a folder they would
; change, and exit 8 the same way while another program holds a file there
; open.
;
; Setup runs unelevated. Choosing all users on the type page starts setup
; again through ShellExecute's runas verb with /MACHINE /ELEVATED and the
; switches given, and this instance exits; /ELEVATED starts the elevated one
; at the components page. portable.txt or qlogg.conf in the folder
; selects portable mode, so a per-machine or per-user install refuses a folder
; holding either; only /PORTABLE writes portable.txt, and keeps an existing one.

Unicode true
Target amd64-unicode
ManifestDPIAware true
RequestExecutionLevel user
SetCompressor /SOLID lzma

!ifdef SIGN_UNINSTALLER
  !uninstfinalize '${SIGN_UNINSTALLER} "%1"' = 0
!endif
!ifdef SIGN_INSTALLER
  !finalize '${SIGN_INSTALLER} "%1"' = 0
!endif

!include MUI2.nsh
!include LogicLib.nsh
!include FileFunc.nsh
!include nsDialogs.nsh
!include Sections.nsh
!include "${FILES}"
!include "${ART}/art.nsh"

; The Installed apps keys: HKLM QLogg for all users, HKCU QLogg.User for the
; current user. Windows merges two entries with the same key name, DisplayName
; and version into one.
!define UNINSTKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\QLogg"
!define USER_UNINSTKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\QLogg.User"
!define PROGID "QLogg.File"
!define APPKEY "Software\Classes\Applications\qlogg.exe"
!define VERBKEY "Software\Classes\*\shell\QLogg.Open"
; The exit code of a silent all-users install refused outside $PROGRAMFILES64.
!define OUTSIDE_PROGRAM_FILES_EXIT 2

Name "QLogg"
OutFile "${OUTFILE}"
BrandingText "QLogg ${VERSION}"
InstallDir ""
ShowInstDetails show
ShowUninstDetails show

VIProductVersion "${VI_VERSION}"
VIFileVersion "${VI_VERSION}"
VIAddVersionKey "ProductName" "QLogg"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "FileDescription" "QLogg ${VERSION} Setup"
VIAddVersionKey "CompanyName" "QLogg"
VIAddVersionKey "LegalCopyright" "Copyright 2026 Adam Dailey"
VIAddVersionKey "OriginalFilename" "qlogg-setup.exe"

!define MUI_ICON "${ICON}"
!define MUI_UNICON "${ICON}"
; MUI loads the 100% bitmaps; HeaderArtGuiInit and the welcome and finish show
; functions replace them with the display scale's.
!define MUI_WELCOMEFINISHPAGE_BITMAP "${ART}/welcome-100.bmp"
!define MUI_UNWELCOMEFINISHPAGE_BITMAP "${ART}/welcome-100.bmp"
!define MUI_HEADERIMAGE
!define MUI_HEADERIMAGE_RIGHT
!define MUI_HEADERIMAGE_BITMAP "${ART}/header-100.bmp"
!define MUI_HEADERIMAGE_UNBITMAP "${ART}/header-100.bmp"
!define MUI_CUSTOMFUNCTION_GUIINIT HeaderArtGuiInit
!define MUI_CUSTOMFUNCTION_UNGUIINIT un.HeaderArtGuiInit
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_NOAUTOCLOSE
!define MUI_UNFINISHPAGE_NOAUTOCLOSE
; Apache-2.0 asks nothing of the user, so the license page asks for no
; acceptance.
!define MUI_LICENSEPAGE_BUTTON "$(^NextBtn)"
!define MUI_LICENSEPAGE_TEXT_TOP "Press Page Down to see the rest of the license."
!define MUI_LICENSEPAGE_TEXT_BOTTOM "QLogg is distributed under the Apache License 2.0. Click Next to continue."
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_TEXT "&Run QLogg"
!define MUI_FINISHPAGE_RUN_FUNCTION RunQLogg
!define MUI_FINISHPAGE_SHOWREADME ""
!define MUI_FINISHPAGE_SHOWREADME_TEXT "Create a &desktop shortcut"
!define MUI_FINISHPAGE_SHOWREADME_NOTCHECKED
!define MUI_FINISHPAGE_SHOWREADME_FUNCTION CreateDesktopShortcut

Var Mode ; machine, user or portable
Var DirGiven
Var IsAdmin
Var ScopeMachine
Var ScopeUser
Var ScopePortable
Var DesktopSwitch ; 1 when /DESKTOP was given
Var NoMenuSwitch ; 1 when /NOEXPLORERMENU was given
Var Elevated ; 1 in the elevated instance the type page started
Var UninstKey ; UNINSTKEY or USER_UNINSTKEY, for $Mode or the uninstaller's scope
Var OutsidePF ; 1 when CheckDir refused an all-users folder outside $PROGRAMFILES64

!define MUI_PAGE_CUSTOMFUNCTION_PRE SkipWhenElevated
!define MUI_PAGE_CUSTOMFUNCTION_SHOW WelcomeShow
!insertmacro MUI_PAGE_WELCOME
!define MUI_PAGE_CUSTOMFUNCTION_PRE SkipWhenElevated
!define MUI_PAGE_HEADER_TEXT "License"
!define MUI_PAGE_HEADER_SUBTEXT "The terms under which QLogg is distributed."
!insertmacro MUI_PAGE_LICENSE "${LICENSE}"
Page custom ScopePage ScopePageLeave
!define MUI_PAGE_CUSTOMFUNCTION_PRE ComponentsPre
!define MUI_PAGE_CUSTOMFUNCTION_SHOW ComponentsShow
!define MUI_COMPONENTSPAGE_NODESC
!insertmacro MUI_PAGE_COMPONENTS
!define MUI_PAGE_CUSTOMFUNCTION_LEAVE DirectoryLeave
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!define MUI_PAGE_CUSTOMFUNCTION_SHOW FinishShow
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!define MUI_PAGE_CUSTOMFUNCTION_SHOW un.FinishShow
; NSIS's English default ends with "Click Finish to close Setup."
!define MUI_FINISHPAGE_TEXT "QLogg has been uninstalled from your computer.$\r$\n$\r$\nClick Finish to close the uninstaller."
!insertmacro MUI_UNPAGE_FINISH

!insertmacro MUI_LANGUAGE "English"

LangString ExplorerMenu ${LANG_ENGLISH} "Add to Explorer right-click menu"
LangString UserEntryName ${LANG_ENGLISH} "QLogg (current user)"

; Writes the message on the stack and a line break to standard error: the
; inherited handle, else the calling console. Writes nothing without either.
!macro WRITE_STDERR UN
Function ${UN}WriteStderr
  Exch $0
  Push $1
  Push $2
  StrCpy $0 "$0$\r$\n"
  System::Call 'kernel32::GetStdHandle(i -12) p .r1'
  ${If} $1 == 0
  ${OrIf} $1 == -1
    System::Call 'kernel32::AttachConsole(i -1)'
    System::Call 'kernel32::GetStdHandle(i -12) p .r1'
  ${EndIf}
  ${If} $1 != 0
  ${AndIf} $1 != -1
    StrLen $2 $0
    System::Call 'kernel32::WriteFile(p r1, m r0, i r2, *i .r2, p 0)'
  ${EndIf}
  Pop $2
  Pop $1
  Pop $0
FunctionEnd
!macroend
!insertmacro WRITE_STDERR ""
!insertmacro WRITE_STDERR "un."

; Pushes 1 when a process has loaded qlogg.exe or the runtime's jvm.dll from
; the folder on the stack, else 0. Windows refuses write access to a loaded
; image with ERROR_SHARING_VIOLATION whatever the sharing mode, so the check
; finds QLogg started by either launcher, and a scanner's open handle does not
; count.
!macro IS_RUNNING UN
Function ${UN}IsRunning
  Exch $0
  Push $1
  Push $2
  Push $3
  Push $4
  StrCpy $3 0
  ${ForEach} $2 0 1 + 1
    ${If} $2 == 0
      StrCpy $1 "$0\qlogg.exe"
    ${Else}
      StrCpy $1 "$0\runtime\bin\server\jvm.dll"
    ${EndIf}
    ; GENERIC_WRITE, FILE_SHARE_READ|WRITE|DELETE, OPEN_EXISTING
    System::Call 'kernel32::CreateFileW(w r1, i 0x40000000, i 7, p 0, i 3, i 0, p 0) p .r1 ?e'
    Pop $4
    ${If} $1 == -1
      ${If} $4 == 32
        StrCpy $3 1
      ${EndIf}
    ${Else}
      System::Call 'kernel32::CloseHandle(p r1)'
    ${EndIf}
  ${Next}
  StrCpy $0 $3
  Pop $4
  Pop $3
  Pop $2
  Pop $1
  Exch $0
FunctionEnd
!macroend
!insertmacro IS_RUNNING ""
!insertmacro IS_RUNNING "un."

; Returns once no QLogg runs from the folder on the stack. Until then a silent
; run writes the reason to standard error and exits 7, and an interactive one
; asks the user to close QLogg: Retry checks again, Cancel exits 1.
!macro CLOSE_RUNNING UN WHO AGAIN
Function ${UN}CloseRunning
  Exch $0
  Push $1
  ${Do}
    Push $0
    Call ${UN}IsRunning
    Pop $1
    ${If} $1 == 0
      ${Break}
    ${EndIf}
    ${If} ${Silent}
      Push "${WHO}: QLogg is running from $0. Close QLogg and run ${AGAIN} again."
      Call ${UN}WriteStderr
      SetErrorLevel 7
      Quit
    ${EndIf}
    MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "QLogg is running from $0. Close every QLogg window and click Retry, or click Cancel to leave QLogg as it is." IDRETRY retry
    SetErrorLevel 1
    Quit
    retry:
  ${Loop}
  Pop $1
  Pop $0
FunctionEnd
!macroend
!insertmacro CLOSE_RUNNING "" "QLogg setup" "setup"
!insertmacro CLOSE_RUNNING "un." "QLogg uninstall" "the uninstaller"

; Sets $R1 to the file on the stack, a path relative to the folder in $R0, when
; opening it for ACCESS fails with ERROR_SHARING_VIOLATION: another process
; holds it open without the sharing that access needs. Does nothing while $R1
; names a file.
!macro HELD_FILE UN ACCESS
Function ${UN}HeldFile
  Exch $0
  Push $1
  Push $2
  ${If} $R1 == ""
    StrCpy $1 "$R0\$0"
    ; FILE_SHARE_READ|WRITE|DELETE, OPEN_EXISTING
    System::Call 'kernel32::CreateFileW(w r1, i ${ACCESS}, i 7, p 0, i 3, i 0, p 0) p .r1 ?e'
    Pop $2
    ${If} $1 == -1
      ${If} $2 == 32
        StrCpy $R1 $0
      ${EndIf}
    ${Else}
      System::Call 'kernel32::CloseHandle(p r1)'
    ${EndIf}
  ${EndIf}
  Pop $2
  Pop $1
  Pop $0
FunctionEnd
!macroend
; Setup overwrites a file (GENERIC_WRITE) or deletes it with lib and runtime
; (DELETE); the uninstaller deletes it.
!insertmacro HELD_FILE "" 0x40010000
!insertmacro HELD_FILE "un." 0x00010000

; Locate callback: checks the file in $R9.
Function HeldLocated
  StrLen $R2 $R0
  IntOp $R2 $R2 + 1
  StrCpy $R2 $R9 "" $R2
  Push $R2
  Call HeldFile
  ${If} $R1 == ""
    Push ""
  ${Else}
    Push StopLocate
  ${EndIf}
FunctionEnd

; Sets $R1 to the first file in the folder in $R0 that setup would change and
; another program holds open, else "": each file the install writes, and every
; file under lib and runtime, which an upgrade deletes whatever version wrote
; them.
Function FindHeld
  Push $R2
  StrCpy $R1 ""
  !insertmacro QLOGG_FIND_HELD HeldFile
  ${If} $R1 == ""
  ${AndIf} ${FileExists} "$R0\lib\qlogg.jar"
    ${Locate} "$R0\lib" "/L=F" HeldLocated
    ${If} $R1 == ""
    ${AndIf} ${FileExists} "$R0\runtime\*.*"
      ${Locate} "$R0\runtime" "/L=F" HeldLocated
    ${EndIf}
  ${EndIf}
  Pop $R2
FunctionEnd

; Sets $R1 to the first file the uninstaller deletes from the folder in $R0
; that another program holds open, else "".
Function un.FindHeld
  StrCpy $R1 ""
  !insertmacro QLOGG_FIND_HELD un.HeldFile
FunctionEnd

; Returns once no other program holds open a file in the folder on the stack
; that the run would change. Until then a silent run writes the reason to
; standard error and exits 8, and an interactive one asks the user to close
; that program: Retry checks again, Cancel exits 1.
!macro CLOSE_HELD UN WHO AGAIN
Function ${UN}CloseHeld
  Exch $R0
  Push $R1
  ${Do}
    Call ${UN}FindHeld
    ${If} $R1 == ""
      ${Break}
    ${EndIf}
    ${If} ${Silent}
      Push "${WHO}: another program has $R1 open in $R0. Close that program and run ${AGAIN} again."
      Call ${UN}WriteStderr
      SetErrorLevel 8
      Quit
    ${EndIf}
    MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "Another program has $R1 open in $R0. Close that program and click Retry, or click Cancel to leave QLogg as it is." IDRETRY retry
    SetErrorLevel 1
    Quit
    retry:
  ${Loop}
  Pop $R1
  Pop $R0
FunctionEnd
!macroend
!insertmacro CLOSE_HELD "" "QLogg setup" "setup"
!insertmacro CLOSE_HELD "un." "QLogg uninstall" "the uninstaller"

; SCALED_ART defines ${UN}${FUNC}: sets the static control on the stack to
; FILE-<scale>.bmp unstretched, for the scale whose width (WIDTH at 100%) is
; nearest the control's client width, deletes the control's previous bitmap
; and pushes the new one. SS_CENTERIMAGE keeps the control's size and centers
; the bitmap; BACKGROUND, the bitmap's own, fills any margin.
!macro ART_NEAREST width scale
  IntOp $4 ${width} * ${scale}
  IntOp $4 $4 + 50
  IntOp $4 $4 / 100
  IntOp $4 $4 - $2
  ${If} $4 < 0
    IntOp $4 0 - $4
  ${EndIf}
  ; Ascending scales: a tie takes the larger bitmap.
  ${If} $4 <= $5
    StrCpy $5 $4
    StrCpy $3 ${scale}
  ${EndIf}
!macroend

!macro ART_EXTRACT file scale
  ${If} $3 == ${scale}
    File "/oname=$PLUGINSDIR\${file}-${scale}.bmp" "${ART}/${file}-${scale}.bmp"
  ${EndIf}
!macroend

!macro SCALED_ART UN FUNC FILE WIDTH BACKGROUND
Function ${UN}${FUNC}
  System::Store "S"
  Pop $0
  System::Call 'user32::GetClientRect(pr0,@r1)'
  System::Call '*$1(i,i,i.r2,i)'
  StrCpy $3 100
  StrCpy $5 999999
  !insertmacro ART_FOR_EACH_SCALE ART_NEAREST ${WIDTH}
  InitPluginsDir
  !insertmacro ART_FOR_EACH_SCALE ART_EXTRACT ${FILE}
  ${NSD_AddStyle} $0 ${SS_CENTERIMAGE}
  SetCtlColors $0 "" ${BACKGROUND}
  System::Call 'user32::LoadImageW(p 0, w "$PLUGINSDIR\${FILE}-$3.bmp", i ${IMAGE_BITMAP}, i 0, i 0, i ${LR_LOADFROMFILE}) p .r1'
  SendMessage $0 ${STM_SETIMAGE} ${IMAGE_BITMAP} $1 $2
  ${If} $2 P<> 0
    System::Call 'gdi32::DeleteObject(p r2)'
  ${EndIf}
  Push $1
  System::Store "L"
FunctionEnd
!macroend
!insertmacro SCALED_ART "" SetWelcomeArt welcome ${ART_WELCOME_WIDTH} ${ART_WELCOME_BACKGROUND}
!insertmacro SCALED_ART "un." SetWelcomeArt welcome ${ART_WELCOME_WIDTH} ${ART_WELCOME_BACKGROUND}
!insertmacro SCALED_ART "" SetHeaderArt header ${ART_HEADER_WIDTH} ${ART_HEADER_BACKGROUND}
!insertmacro SCALED_ART "un." SetHeaderArt header ${ART_HEADER_WIDTH} ${ART_HEADER_BACKGROUND}

; The header bitmap (control 1046) lasts as long as the window, as MUI's does.
!macro HEADER_ART_GUIINIT UN
Function ${UN}HeaderArtGuiInit
  Push $0
  GetDlgItem $0 $HWNDPARENT 1046
  Push $0
  Call ${UN}SetHeaderArt
  Pop $0
  Pop $0
FunctionEnd
!macroend
!insertmacro HEADER_ART_GUIINIT ""
!insertmacro HEADER_ART_GUIINIT "un."

; MUI deletes the page's bitmap variable when the page closes.
Function WelcomeShow
  Push $mui.WelcomePage.Image
  Call SetWelcomeArt
  Pop $mui.WelcomePage.Image.Bitmap
FunctionEnd

Function un.FinishShow
  Push $mui.FinishPage.Image
  Call un.SetWelcomeArt
  Pop $mui.FinishPage.Image.Bitmap
FunctionEnd

; The Explorer menu verb, then its parents when nothing else is under them.
!macro DELETE_VERB
  DeleteRegKey SHCTX "${VERBKEY}"
  DeleteRegKey /ifempty SHCTX "Software\Classes\*\shell"
  DeleteRegKey /ifempty SHCTX "Software\Classes\*"
!macroend

; Pushes 1 when $INSTDIR is $0 or under it, else 0.
Function IsUnder
  StrLen $1 $0
  StrCpy $2 $INSTDIR $1
  ${If} $2 != $0
    Push 0
    Return
  ${EndIf}
  StrCpy $2 $INSTDIR 1 $1
  ${If} $2 == ""
  ${OrIf} $2 == "\"
    Push 1
  ${Else}
    Push 0
  ${EndIf}
FunctionEnd

; Sets $R9 to a message when $INSTDIR does not convert to the system ANSI code
; page without a default or best-fit character, else to "". Java 21 and SWT
; convert their paths to that code page, so QLogg cannot start from such a
; folder. Under ANSI code page 65001 every path converts.
Function CheckCodePage
  Push $0
  Push $1
  Push $2
  StrCpy $R9 ""
  System::Call 'kernel32::GetACP() i .r0'
  ${If} $0 != 65001
    ; WC_NO_BEST_FIT_CHARS 0x400; $2 receives the used-default flag.
    System::Call 'kernel32::WideCharToMultiByte(i 0, i 0x400, w "$INSTDIR", i -1, m .r1, i ${NSIS_MAX_STRLEN}, p 0, *i .r2) i .r0'
    ${If} $0 == 0
    ${OrIf} $2 != 0
      StrCpy $R9 "$INSTDIR holds characters that Windows cannot represent in the system code page, and QLogg cannot start from such a folder. Install for all users (Program Files), or choose a folder without those characters."
    ${EndIf}
  ${EndIf}
  Pop $2
  Pop $1
  Pop $0
FunctionEnd

; Sets $R7 to its full long path: GetFullPathName resolves . and .., then
; GetLongPathName expands 8.3 names. A folder that does not exist yet keeps
; the GetFullPathName result, so a short name in it stays. Sets $R7 to ""
; when GetFullPathName fails. Junctions and links stay unresolved.
Function NormalizePath
  Push $0
  Push $1
  System::Call 'kernel32::GetFullPathNameW(w R7, i ${NSIS_MAX_STRLEN}, w .r0, p 0) i .r1'
  ${If} $1 > 0
  ${AndIf} $1 < ${NSIS_MAX_STRLEN}
    StrCpy $R7 $0
    System::Call 'kernel32::GetLongPathNameW(w R7, w .r0, i ${NSIS_MAX_STRLEN}) i .r1'
    ${If} $1 > 0
    ${AndIf} $1 < ${NSIS_MAX_STRLEN}
      StrCpy $R7 $0
    ${EndIf}
  ${Else}
    StrCpy $R7 ""
  ${EndIf}
  Pop $1
  Pop $0
FunctionEnd

; Pushes 1 when $R7 is a folder under "$PROGRAMFILES64\", else 0: the root
; itself and a sibling such as "Program Files2" are not. == compares without
; case.
Function UnderProgramFiles
  Push $0
  Push $1
  Push $2
  StrCpy $0 "$PROGRAMFILES64\"
  StrLen $1 $0
  StrCpy $2 $R7 $1
  StrLen $R6 $R7
  ${If} $2 == $0
  ${AndIf} $R6 > $1
    StrCpy $R6 1
  ${Else}
    StrCpy $R6 0
  ${EndIf}
  Pop $2
  Pop $1
  Pop $0
  Push $R6
FunctionEnd

; For an all-users install: normalizes $INSTDIR, then sets $R9 to the refusal
; when $INSTDIR or the existing all-users install is outside $PROGRAMFILES64,
; and $R8 to the standard error line; else $R9 to "". Standard users can write
; outside Program Files, and could replace qlogg.exe or uninstall.exe that an
; administrator runs next.
Function CheckProgramFiles
  StrCpy $R9 ""
  StrCpy $R8 ""
  StrCpy $R7 $INSTDIR
  Call NormalizePath
  ${If} $R7 != ""
    StrCpy $INSTDIR $R7
  ${EndIf}
  Call UnderProgramFiles
  Pop $0
  ${If} $0 != 1
    StrCpy $R9 "An installation for all users must be in a folder under $PROGRAMFILES64.$\r$\n$\r$\nChoose a folder there, or go back and install for the current user only."
    StrCpy $R8 "QLogg setup: $INSTDIR is not under $PROGRAMFILES64. An installation for all users must be in a folder under $PROGRAMFILES64; use /D= a folder there, or /USER."
  ${EndIf}
  ReadRegStr $R7 HKLM "${UNINSTKEY}" "InstallLocation"
  ${If} $R7 != ""
    StrCpy $1 $R7
    Call NormalizePath
    Call UnderProgramFiles
    Pop $0
    ${If} $0 != 1
      StrCpy $R9 "QLogg is installed for all users in $1, which is not under $PROGRAMFILES64.$\r$\n$\r$\nUninstall it, then run setup again."
      StrCpy $R8 "QLogg setup: QLogg is installed for all users in $1, which is not under $PROGRAMFILES64. Uninstall it, then run setup again."
    ${EndIf}
  ${EndIf}
FunctionEnd

; Sets $R9 to why $INSTDIR cannot take the $Mode install, or to "", and
; $OutsidePF to 1 for a CheckProgramFiles refusal, whose standard error line
; is then in $R8.
Function CheckDir
  StrCpy $OutsidePF 0
  StrCpy $R8 ""
  Call CheckCodePage
  ${If} $R9 != ""
    Return
  ${EndIf}
  ${If} $Mode == machine
    Call CheckProgramFiles
    ${If} $R9 != ""
      StrCpy $OutsidePF 1
      Return
    ${EndIf}
  ${EndIf}
  ${If} $Mode != portable
    ${If} ${FileExists} "$INSTDIR\portable.txt"
      StrCpy $R9 "$INSTDIR holds a portable QLogg (portable.txt). Choose another folder, or install as portable."
    ${ElseIf} ${FileExists} "$INSTDIR\qlogg.conf"
      StrCpy $R9 "$INSTDIR holds a portable QLogg (qlogg.conf). Choose another folder, or install as portable."
    ${EndIf}
    Return
  ${EndIf}
  ${If} ${FileExists} "$INSTDIR\uninstall.exe"
    StrCpy $R9 "$INSTDIR holds an installed QLogg. Choose another folder for the portable copy."
    Return
  ${EndIf}
  ${ForEach} $3 0 2 + 1
    ${If} $3 == 0
      StrCpy $0 $PROGRAMFILES64
    ${ElseIf} $3 == 1
      StrCpy $0 $PROGRAMFILES32
    ${Else}
      StrCpy $0 $WINDIR
    ${EndIf}
    Call IsUnder
    Pop $1
    ${If} $1 == 1
      StrCpy $R9 "A portable copy cannot go under $0: QLogg could not save its settings there."
      Return
    ${EndIf}
  ${Next}
  StrCpy $4 0
  ${IfNot} ${FileExists} "$INSTDIR\*.*"
    StrCpy $4 1
  ${EndIf}
  ClearErrors
  CreateDirectory "$INSTDIR"
  FileOpen $5 "$INSTDIR\qlogg-setup.tmp" w
  ${If} ${Errors}
    StrCpy $R9 "You cannot write to $INSTDIR. Choose a folder you can write to."
    ${If} $4 == 1
      RMDir "$INSTDIR"
    ${EndIf}
    Return
  ${EndIf}
  FileClose $5
  Delete "$INSTDIR\qlogg-setup.tmp"
FunctionEnd

; Pushes the per-user install's folder from its key, else from the HKCU QLogg
; key an earlier version wrote; "" when neither names one.
Function UserInstallLocation
  Push $0
  ReadRegStr $0 HKCU "${USER_UNINSTKEY}" "InstallLocation"
  ${If} $0 == ""
    ReadRegStr $0 HKCU "${UNINSTKEY}" "InstallLocation"
  ${EndIf}
  Exch $0
FunctionEnd

; Sets $INSTDIR to the folder for $Mode unless /D gave one: the existing
; install's folder, else the default.
Function ApplyModeDir
  ${If} $DirGiven == 1
    Return
  ${EndIf}
  ${If} $Mode == machine
    ReadRegStr $0 HKLM "${UNINSTKEY}" "InstallLocation"
    ${If} $0 == ""
      StrCpy $0 "$PROGRAMFILES64\QLogg"
    ${EndIf}
  ${ElseIf} $Mode == user
    Call UserInstallLocation
    Pop $0
    ${If} $0 == ""
      StrCpy $0 "$LOCALAPPDATA\Programs\QLogg"
    ${EndIf}
  ${Else}
    StrCpy $0 "$DOCUMENTS\QLogg"
  ${EndIf}
  StrCpy $INSTDIR $0
FunctionEnd

Function .onInit
  StrCpy $IsAdmin 0
  UserInfo::GetAccountType
  Pop $0
  ${If} $0 == "Admin"
    StrCpy $IsAdmin 1
  ${EndIf}
  StrCpy $DirGiven 0
  ${If} $INSTDIR != ""
    StrCpy $DirGiven 1
  ${EndIf}

  StrCpy $Mode ""
  ${GetParameters} $R0
  ClearErrors
  ${GetOptions} $R0 "/MACHINE" $R1
  ${IfNot} ${Errors}
    StrCpy $Mode machine
  ${EndIf}
  ClearErrors
  ${GetOptions} $R0 "/USER" $R1
  ${IfNot} ${Errors}
    StrCpy $Mode user
  ${EndIf}
  ClearErrors
  ${GetOptions} $R0 "/PORTABLE" $R1
  ${IfNot} ${Errors}
    StrCpy $Mode portable
  ${EndIf}
  StrCpy $DesktopSwitch 0
  ClearErrors
  ${GetOptions} $R0 "/DESKTOP" $R1
  ${IfNot} ${Errors}
    StrCpy $DesktopSwitch 1
  ${EndIf}
  StrCpy $NoMenuSwitch 0
  ClearErrors
  ${GetOptions} $R0 "/NOEXPLORERMENU" $R1
  ${IfNot} ${Errors}
    StrCpy $NoMenuSwitch 1
  ${EndIf}
  Call ApplyMenuSwitch
  StrCpy $Elevated 0
  ClearErrors
  ${GetOptions} $R0 "/ELEVATED" $R1
  ${IfNot} ${Errors}
  ${AndIf} $Mode == machine
  ${AndIf} $IsAdmin == 1
  ${AndIfNot} ${Silent}
    StrCpy $Elevated 1
  ${EndIf}

  ; The default choice: an existing install, the all-users one first when
  ; elevated and the per-user one first otherwise; with neither, all users
  ; when elevated, else the current user. Silent and unelevated, always the
  ; current user.
  ${If} $Mode == ""
    ReadRegStr $0 HKLM "${UNINSTKEY}" "InstallLocation"
    Call UserInstallLocation
    Pop $1
    ${If} $0 != ""
    ${AndIf} $IsAdmin == 1
      StrCpy $Mode machine
    ${ElseIf} $1 != ""
      StrCpy $Mode user
    ${ElseIf} ${Silent}
      StrCpy $Mode user
    ${ElseIf} $0 != ""
    ${OrIf} $IsAdmin == 1
      StrCpy $Mode machine
    ${Else}
      StrCpy $Mode user
    ${EndIf}
  ${EndIf}

  ${If} $Mode == machine
  ${AndIf} $IsAdmin != 1
  ${AndIf} ${Silent}
    Push "QLogg setup: /MACHINE needs administrator rights. Run setup from an administrator command prompt, or use /USER."
    Call WriteStderr
    SetErrorLevel 5
    Quit
  ${EndIf}
  ${If} $Mode == user
  ${AndIf} $LOCALAPPDATA == ""
  ${AndIf} ${Silent}
    Push "QLogg setup: Windows gives this account no local application data folder (LOCALAPPDATA), so QLogg cannot be installed for the current user. Run setup from the account's own sign-in, or use /MACHINE or /PORTABLE."
    Call WriteStderr
    SetErrorLevel 3
    Quit
  ${EndIf}

  Call ApplyModeDir
  ${If} ${Silent}
    Call CheckCodePage
    ${If} $R9 != ""
      Push "QLogg setup: the install folder holds characters that Windows cannot represent in the system code page, and QLogg cannot start from such a folder. Use /MACHINE to install into Program Files, or /D= a folder without those characters."
      Call WriteStderr
      SetErrorLevel 6
      Quit
    ${EndIf}
    Call CheckDir
    Call QuitWhenRefused
  ${EndIf}
FunctionEnd

; After CheckDir in silent setup: when $R9 holds a refusal, writes it to
; standard error and exits 2, or ${OUTSIDE_PROGRAM_FILES_EXIT} for a
; CheckProgramFiles refusal.
Function QuitWhenRefused
  ${If} $R9 == ""
    Return
  ${EndIf}
  ${If} $OutsidePF == 1
    Push $R8
    Call WriteStderr
    SetErrorLevel ${OUTSIDE_PROGRAM_FILES_EXIT}
  ${Else}
    Push "QLogg setup: $R9"
    Call WriteStderr
    SetErrorLevel 2
  ${EndIf}
  Quit
FunctionEnd

Function SkipWhenElevated
  ${If} $Elevated == 1
    Abort
  ${EndIf}
FunctionEnd

Function ScopePage
  ${If} $Elevated == 1
    Abort
  ${EndIf}
  !insertmacro MUI_HEADER_TEXT "Installation Type" "Choose who uses QLogg on this computer, or make a portable copy."
  nsDialogs::Create 1018
  Pop $0
  ${If} $0 == error
    Abort
  ${EndIf}
  ${NSD_CreateRadioButton} 0 0 100% 12u "For &all users (administrator rights required)"
  Pop $ScopeMachine
  ${NSD_CreateLabel} 12u 13u -12u 18u "Installs into Program Files with a Start menu shortcut, Open With for .log and .txt files, and an entry in Installed apps."
  Pop $0
  ${NSD_CreateRadioButton} 0 38u 100% 12u "For &me only"
  Pop $ScopeUser
  ${NSD_CreateLabel} 12u 51u -12u 18u "Installs into your user profile with the same shortcut, Open With and Installed apps entries. No administrator rights needed."
  Pop $0
  ${NSD_CreateRadioButton} 0 76u 100% 12u "&Portable"
  Pop $ScopePortable
  ${NSD_CreateLabel} 12u 89u -12u 26u "Copies QLogg into a folder you choose and keeps its settings there. Nothing is registered with Windows: delete the folder to remove it."
  Pop $0
  ${If} $Mode == machine
    ${NSD_Check} $ScopeMachine
  ${ElseIf} $Mode == user
    ${NSD_Check} $ScopeUser
  ${Else}
    ${NSD_Check} $ScopePortable
  ${EndIf}
  nsDialogs::Show
FunctionEnd

Function ScopePageLeave
  ${NSD_GetState} $ScopeMachine $0
  ${NSD_GetState} $ScopePortable $1
  ${If} $0 == ${BST_CHECKED}
    StrCpy $Mode machine
  ${ElseIf} $1 == ${BST_CHECKED}
    StrCpy $Mode portable
  ${Else}
    StrCpy $Mode user
  ${EndIf}
  ${If} $Mode == user
  ${AndIf} $LOCALAPPDATA == ""
    MessageBox MB_OK|MB_ICONEXCLAMATION "Windows gives this account no local application data folder, so QLogg cannot be installed for you only. Choose For all users or Portable, or run setup from the account's own sign-in."
    Abort
  ${EndIf}
  Call ApplyModeDir
  ${If} $Mode == machine
  ${AndIf} $IsAdmin != 1
    Call Elevate
    ${If} $0 == 1
      SetErrorLevel 0
      Quit
    ${EndIf}
    MessageBox MB_OK|MB_ICONEXCLAMATION "Installing for all users needs administrator rights, and Windows did not grant them. Choose For me only or Portable, or choose For all users again."
    Abort
  ${EndIf}
FunctionEnd

; A portable copy registers nothing, so it skips the components page.
Function ComponentsPre
  ${If} $Mode == portable
    Abort
  ${EndIf}
FunctionEnd

; The elevated instance skips the pages before this one, so Back would leave
; setup.
Function ComponentsShow
  ${If} $Elevated == 1
    GetDlgItem $0 $HWNDPARENT 3
    EnableWindow $0 0
  ${EndIf}
FunctionEnd

; A portable copy gets no desktop shortcut.
Function FinishShow
  Push $mui.FinishPage.Image
  Call SetWelcomeArt
  Pop $mui.FinishPage.Image.Bitmap
  ${If} $Mode == portable
    ShowWindow $mui.FinishPage.ShowReadme ${SW_HIDE}
  ${EndIf}
FunctionEnd

; Explorer starts the file through the running shell, so QLogg runs as the
; signed-in user without elevation even when setup is elevated.
Function RunQLogg
  Exec '"$WINDIR\explorer.exe" "$INSTDIR\qlogg.exe"'
FunctionEnd

; $DESKTOP is the common desktop for an all-users install (SetShellVarContext
; all) and the user's desktop otherwise.
Function CreateDesktopShortcut
  CreateShortcut "$DESKTOP\QLogg.lnk" "$INSTDIR\qlogg.exe" "" "$INSTDIR\qlogg.exe" 0
FunctionEnd

Function DirectoryLeave
  Call CheckDir
  ${If} $OutsidePF == 1
    MessageBox MB_OK|MB_ICONSTOP "$R9"
    Abort
  ${ElseIf} $R9 != ""
    MessageBox MB_OK|MB_ICONEXCLAMATION "$R9"
    Abort
  ${EndIf}
FunctionEnd

Section "-QLogg"
  ; Again before anything is written, whichever way the folder was chosen.
  ${If} $Mode == machine
    Call CheckProgramFiles
    ${If} $R9 != ""
      StrCpy $OutsidePF 1
      ${If} ${Silent}
        Call QuitWhenRefused
      ${EndIf}
      MessageBox MB_OK|MB_ICONSTOP "$R9"
      SetErrorLevel ${OUTSIDE_PROGRAM_FILES_EXIT}
      Quit
    ${EndIf}
  ${EndIf}
  ${If} $Mode == machine
    SetShellVarContext all
    StrCpy $UninstKey "${UNINSTKEY}"
  ${Else}
    SetShellVarContext current
    StrCpy $UninstKey "${USER_UNINSTKEY}"
  ${EndIf}

  ; A regular install elsewhere in the same scope is removed first, so the
  ; registry names one folder. Neither folder changes while QLogg runs from it
  ; or another program holds a file in it open.
  StrCpy $0 ""
  ${If} $Mode == machine
    ReadRegStr $0 HKLM "${UNINSTKEY}" "InstallLocation"
  ${ElseIf} $Mode == user
    Call UserInstallLocation
    Pop $0
  ${EndIf}
  ${If} $0 == $INSTDIR
  ${OrIfNot} ${FileExists} "$0\uninstall.exe"
    StrCpy $0 ""
  ${EndIf}
  Push $INSTDIR
  Call CloseRunning
  ${If} $0 != ""
    Push $0
    Call CloseRunning
  ${EndIf}
  Push $INSTDIR
  Call CloseHeld
  ${If} $0 != ""
    Push $0
    Call CloseHeld
    DetailPrint "Removing QLogg from $0"
    ExecWait '"$0\uninstall.exe" /S _?=$0'
    Delete "$0\uninstall.exe"
    RMDir "$0"
  ${EndIf}

  ; An upgrade replaces the runtime and jars whole, so no file of the older
  ; version stays behind. qlogg.jar marks the folders as QLogg's.
  ${If} ${FileExists} "$INSTDIR\lib\qlogg.jar"
    RMDir /r "$INSTDIR\lib"
    RMDir /r "$INSTDIR\runtime"
  ${EndIf}
  !insertmacro QLOGG_INSTALL_FILES

  ${If} $Mode == portable
    ${IfNot} ${FileExists} "$INSTDIR\portable.txt"
      File "/oname=$INSTDIR\portable.txt" "${PORTABLE}"
    ${EndIf}
    Return
  ${EndIf}

  WriteUninstaller "$INSTDIR\uninstall.exe"
  CreateShortcut "$SMPROGRAMS\QLogg.lnk" "$INSTDIR\qlogg.exe" "" "$INSTDIR\qlogg.exe" 0
  ${If} $DesktopSwitch == 1
    Call CreateDesktopShortcut
  ${EndIf}

  ; Open With for .log and .txt; the extensions' default handler is untouched.
  ; Never a script type: a ProgID in .cmd or .bat OpenWithProgids stops
  ; ShellExecute running batch files.
  WriteRegStr SHCTX "Software\Classes\${PROGID}" "" "Log file"
  WriteRegStr SHCTX "Software\Classes\${PROGID}\DefaultIcon" "" "$INSTDIR\qlogg.exe,0"
  WriteRegStr SHCTX "Software\Classes\${PROGID}\shell\open\command" "" '"$INSTDIR\qlogg.exe" "%1"'
  WriteRegStr SHCTX "Software\Classes\.log\OpenWithProgids" "${PROGID}" ""
  WriteRegStr SHCTX "Software\Classes\.txt\OpenWithProgids" "${PROGID}" ""
  WriteRegStr SHCTX "${APPKEY}" "FriendlyAppName" "QLogg"
  WriteRegStr SHCTX "${APPKEY}\DefaultIcon" "" "$INSTDIR\qlogg.exe,0"
  WriteRegStr SHCTX "${APPKEY}\shell\open\command" "" '"$INSTDIR\qlogg.exe" "%1"'
  WriteRegStr SHCTX "${APPKEY}\SupportedTypes" ".log" ""
  WriteRegStr SHCTX "${APPKEY}\SupportedTypes" ".txt" ""
  ; The Explorer menu section writes the verb again when it is selected.
  !insertmacro DELETE_VERB

  ${If} $Mode == machine
    WriteRegStr SHCTX $UninstKey "DisplayName" "QLogg"
  ${Else}
    WriteRegStr SHCTX $UninstKey "DisplayName" "$(UserEntryName)"
    ; The per-user key of an earlier version, which Installed apps would merge
    ; with the all-users entry.
    DeleteRegKey HKCU "${UNINSTKEY}"
  ${EndIf}
  WriteRegStr SHCTX $UninstKey "DisplayVersion" "${VERSION}"
  WriteRegStr SHCTX $UninstKey "Publisher" "QLogg"
  WriteRegStr SHCTX $UninstKey "DisplayIcon" "$INSTDIR\qlogg.exe,0"
  WriteRegStr SHCTX $UninstKey "InstallLocation" "$INSTDIR"
  WriteRegStr SHCTX $UninstKey "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegStr SHCTX $UninstKey "QuietUninstallString" '"$INSTDIR\uninstall.exe" /S'
  WriteRegStr SHCTX $UninstKey "URLInfoAbout" "https://github.com/ajdailey/qlogg"
  WriteRegDWORD SHCTX $UninstKey "NoModify" 1
  WriteRegDWORD SHCTX $UninstKey "NoRepair" 1
  SetDetailsPrint none
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  SetDetailsPrint lastused
  WriteRegDWORD SHCTX $UninstKey "EstimatedSize" $0
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, p 0, p 0)'
SectionEnd

; A static verb under * on every file. It is not the default verb of any type,
; so double-click and ShellExecute's open stay with each type's own handler.
Section "$(ExplorerMenu)" SecExplorerMenu
  ${If} $Mode == portable
    Return
  ${EndIf}
  WriteRegStr SHCTX "${VERBKEY}" "MUIVerb" "Open in QLogg"
  WriteRegStr SHCTX "${VERBKEY}" "Icon" '"$INSTDIR\qlogg.exe",0'
  WriteRegStr SHCTX "${VERBKEY}\command" "" '"$INSTDIR\qlogg.exe" "%1"'
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, p 0, p 0)'
SectionEnd

Function ApplyMenuSwitch
  ${If} $NoMenuSwitch == 1
    !insertmacro UnselectSection ${SecExplorerMenu}
  ${EndIf}
FunctionEnd

; Starts this setup elevated for all users with the choices made so far as
; switches. Sets $0 to 1 when it started, 0 when Windows refused or the user
; declined the UAC prompt.
Function Elevate
  StrCpy $0 "/MACHINE /ELEVATED"
  ${If} $DesktopSwitch == 1
    StrCpy $0 "$0 /DESKTOP"
  ${EndIf}
  ${IfNot} ${SectionIsSelected} ${SecExplorerMenu}
    StrCpy $0 "$0 /NOEXPLORERMENU"
  ${EndIf}
  ${If} $DirGiven == 1
    StrCpy $0 "$0 /D=$INSTDIR"
  ${EndIf}
  StrCpy $OUTDIR $EXEDIR
  ClearErrors
  ExecShell "runas" "$EXEPATH" "$0"
  ${If} ${Errors}
    StrCpy $0 0
  ${Else}
    StrCpy $0 1
  ${EndIf}
FunctionEnd

; An all-users install's uninstaller starts itself elevated from the folder
; when it runs unelevated; a silent one exits 5 instead.
Function un.onInit
  ReadRegStr $0 HKLM "${UNINSTKEY}" "InstallLocation"
  ${If} $0 == $INSTDIR
    StrCpy $UninstKey "${UNINSTKEY}"
    UserInfo::GetAccountType
    Pop $1
    ${If} $1 != "Admin"
      ${If} ${Silent}
        Push "QLogg uninstall: removing QLogg for all users needs administrator rights."
        Call un.WriteStderr
        SetErrorLevel 5
        Quit
      ${EndIf}
      StrCpy $OUTDIR $INSTDIR
      ClearErrors
      ExecShell "runas" "$INSTDIR\uninstall.exe"
      ${If} ${Errors}
        MessageBox MB_OK|MB_ICONSTOP "Removing QLogg for all users needs administrator rights, and Windows did not grant them."
        SetErrorLevel 5
      ${Else}
        SetErrorLevel 0
      ${EndIf}
      Quit
    ${EndIf}
    SetShellVarContext all
  ${Else}
    SetShellVarContext current
    StrCpy $UninstKey "${USER_UNINSTKEY}"
  ${EndIf}
FunctionEnd

; Deletes the file named on the stack, retrying for up to 10 s: a desktop
; link can be open for a moment without delete sharing, and uninstall.exe stays
; mapped until the process that started this temporary copy exits. A file
; still held after that is deleted at the next restart.
Function un.DeleteWithRetry
  Exch $0
  Push $1
  StrCpy $1 0
  ${Do}
    Delete "$0"
    ${IfNot} ${FileExists} "$0"
    ${OrIf} $1 >= 50
      ${Break}
    ${EndIf}
    IntOp $1 $1 + 1
    Sleep 200
  ${Loop}
  Delete /REBOOTOK "$0"
  Pop $1
  Pop $0
FunctionEnd

; Removes the folder named on the stack, retrying for up to 10 s while a
; deleted file in it is still held open, then leaves it to the next restart.
; It stops at once when the folder holds an entry the install did not write
; (portable.txt, qlogg.conf, qlogg.vmoptions, the user's files), which the
; uninstall keeps.
Function un.RMDirWithRetry
  Exch $0
  Push $1
  Push $2
  Push $3
  Push $R0
  Push $R1
  StrCpy $1 0
  ${Do}
    RMDir "$0"
    ${IfNot} ${FileExists} "$0\*.*"
      ${Break}
    ${EndIf}
    StrCpy $3 0
    FindFirst $2 $R0 "$0\*.*"
    ${DoWhile} $R0 != ""
      ${If} $R0 != "."
      ${AndIf} $R0 != ".."
      ${AndIf} $R0 != "uninstall.exe"
        !insertmacro QLOGG_OWNED_NAME
        ${If} $R1 == 0
          StrCpy $3 1
        ${EndIf}
      ${EndIf}
      FindNext $2 $R0
    ${Loop}
    FindClose $2
    ${If} $3 == 1
      ${Break}
    ${EndIf}
    ${If} $1 >= 50
      RMDir /REBOOTOK "$0"
      ${Break}
    ${EndIf}
    IntOp $1 $1 + 1
    Sleep 200
  ${Loop}
  Pop $R1
  Pop $R0
  Pop $3
  Pop $2
  Pop $1
  Pop $0
FunctionEnd

; Removes what the install wrote, then the shortcuts and registry keys. A file
; held after the checks is left to the next restart. Settings live outside
; $INSTDIR and stay. Run in place (_?=), the uninstaller leaves uninstall.exe
; and the folder to its caller.
Section "Uninstall"
  Push $INSTDIR
  Call un.CloseRunning
  Push $INSTDIR
  Call un.CloseHeld
  !insertmacro QLOGG_UNINSTALL_FILES
  ${If} $EXEPATH != "$INSTDIR\uninstall.exe"
    Push "$INSTDIR\uninstall.exe"
    Call un.DeleteWithRetry
    Push "$INSTDIR"
    Call un.RMDirWithRetry
  ${EndIf}
  Push "$SMPROGRAMS\QLogg.lnk"
  Call un.DeleteWithRetry
  Push "$DESKTOP\QLogg.lnk"
  Call un.DeleteWithRetry

  DeleteRegKey SHCTX "Software\Classes\${PROGID}"
  DeleteRegKey SHCTX "${APPKEY}"
  !insertmacro DELETE_VERB
  DeleteRegValue SHCTX "Software\Classes\.log\OpenWithProgids" "${PROGID}"
  DeleteRegKey /ifempty SHCTX "Software\Classes\.log\OpenWithProgids"
  DeleteRegKey /ifempty SHCTX "Software\Classes\.log"
  DeleteRegValue SHCTX "Software\Classes\.txt\OpenWithProgids" "${PROGID}"
  DeleteRegKey /ifempty SHCTX "Software\Classes\.txt\OpenWithProgids"
  DeleteRegKey /ifempty SHCTX "Software\Classes\.txt"
  DeleteRegKey SHCTX $UninstKey
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, p 0, p 0)'
SectionEnd
