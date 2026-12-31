@echo off
rem Runs the containerized build from cmd, PowerShell or a double-click.
rem compose.yaml holds the configuration; WSL uses scripts/container.sh.
rem
rem   container.bat                 archives, installers, packages, SBOM into dist\
rem   container.bat --out D:\rel    write the archives to D:\rel
rem   container.bat check           every test, SWT included, under Xvfb; stops after 90 minutes with exit status 124
rem   container.bat check -Pcoverage  the same, plus the coverage report
rem   container.bat clean           mvnw clean, and empty dist\
rem   container.bat shell           a shell in the build image
rem   container.bat --rebuild       rebuild the build image first
rem   container.bat ./mvnw -B ...   any other command, verbatim in the image
rem
rem QLOGG_IMAGE names the build image (default qlogg-build:local).
rem QLOGG_CONTAINER_DRYRUN=1 prints the output directory and the docker compose
rem run line, and runs nothing.

setlocal DisableDelayedExpansion
set "STATUS="
cd /d "%~dp0.."

set "IMAGE=qlogg-build:local"
if defined QLOGG_IMAGE set "IMAGE=%QLOGG_IMAGE%"
set "REBUILD="
set "OUT="

rem Numbered arguments split at commas, semicolons and =, so the script reads
rem the argument line whole: echo shows a REM line without acting on & | < > ^,
rem and the line is read back from the echo. The FOR replaces a percent sign
rem followed by Q in an argument.
set "argsfile=%TEMP%\qlogg-container-%RANDOM%%RANDOM%.args"
set "prompt=#"
(
  @echo on
  @for %%Q in (1) do rem #%*#
  @echo off
) > "%argsfile%"
set "argline="
for /f "usebackq delims=" %%l in ("%argsfile%") do set "argline=%%l"
del "%argsfile%" 2>nul
if not defined argline (
  echo container.bat could not read its arguments through "%argsfile%".
  exit /b 1
)

setlocal EnableDelayedExpansion
set "REST=!argline:*rem #=!"
set "REST=!REST:~0,-2!"
set "QT=""

rem A double-clicked window closes on exit and takes the output with it, so it
rem pauses. Explorer runs cmd /c ""<script>" ", with no arguments and a final
rem quote-space-quote; PowerShell and cmd /c also name the script, without it.
set "PAUSE_ON_EXIT="
set "LINE=!cmdcmdline!"
set "END=!LINE:~-3!"
set "END=!END:"=Q!"
if not defined REST if "!END!"=="Q Q" if /i not "!LINE:%~nx0=!"=="!LINE!" set "PAUSE_ON_EXIT=1"

:parse
call :split
if not defined TOK goto ready
if /i "!TOK!"=="--rebuild" (set "REBUILD=1" & goto parse)
if /i "!TOK!"=="-h" goto usage
if /i "!TOK!"=="--help" goto usage
if /i "!TOK!"=="--out" (
  call :split
  set "OUT=!TOK!"
  goto out
)
if /i "!TOK:~0,6!"=="--out=" (
  set "OUT=!TOK:~6!"
  goto out
)

rem The first other token names the command, and the line passes on from there
rem as typed. check passes its arguments to mvnw; the other named commands take
rem none, and an empty one runs compose.yaml's own.
set "CMD=!TOK!!REST!"
if /i "!TOK!"=="build" set "CMD="
if /i "!TOK!"=="check" set "CMD=timeout 90m xvfb-run -a -s "-screen 0 1280x1024x24" ./mvnw -B clean verify!REST!"
rem dist is a mount source: empty it, never remove it.
if /i "!TOK!"=="clean" set CMD=sh -c "./mvnw -B clean && find dist -mindepth 1 -delete"
if /i "!TOK!"=="shell" set "CMD=bash"
goto ready

:out
if defined OUT set "OUT=!OUT:"=!"
if not defined OUT (
  echo --out needs a directory
  goto fail
)
for %%P in ("!OUT!") do set "QLOGG_OUT=%%~fP"
goto parse

:ready
if "!QLOGG_CONTAINER_DRYRUN!"=="1" goto dryrun

where docker >nul 2>&1
if errorlevel 1 (
  echo Docker is required. Install Docker Desktop, or use scripts/container.sh in WSL.
  goto fail
)

rem A mount source must exist before the engine mounts it.
if not exist "dist" md "dist"
if defined QLOGG_OUT if not exist "!QLOGG_OUT!" md "!QLOGG_OUT!"

rem compose.yaml stamps the image with this hash of docker\Dockerfile; a
rem different or missing label means the image predates the Dockerfile.
rem certutil prints a heading line, the hash (spaced on older Windows), and a
rem status line.
set "QLOGG_DOCKERFILE_SHA256="
for /f "skip=1 delims=" %%h in ('certutil -hashfile "docker\Dockerfile" SHA256') do (
  if not defined QLOGG_DOCKERFILE_SHA256 set "QLOGG_DOCKERFILE_SHA256=%%h"
)
if defined QLOGG_DOCKERFILE_SHA256 set "QLOGG_DOCKERFILE_SHA256=!QLOGG_DOCKERFILE_SHA256: =!"
if defined QLOGG_DOCKERFILE_SHA256 if not "!QLOGG_DOCKERFILE_SHA256:~64!"=="" set "QLOGG_DOCKERFILE_SHA256="
if defined QLOGG_DOCKERFILE_SHA256 if "!QLOGG_DOCKERFILE_SHA256:~63!"=="" set "QLOGG_DOCKERFILE_SHA256="

if defined REBUILD goto build
docker image inspect %IMAGE% >nul 2>&1
if errorlevel 1 goto build
if not defined QLOGG_DOCKERFILE_SHA256 goto run
rem A pipe runs each side without delayed expansion: the hash is expanded early.
docker image inspect -f "{{range $k, $v := .Config.Labels}}{{println $k $v}}{{end}}" %IMAGE% | findstr /i /b /c:"io.github.ajdailey.qlogg.dockerfile-sha256 %QLOGG_DOCKERFILE_SHA256%" >nul
if errorlevel 1 echo ==^> Note: %IMAGE% was not built from this docker\Dockerfile; --rebuild refreshes it
goto run

:build
echo ==^> Building %IMAGE%
docker compose build build
if errorlevel 1 goto fail

:run
if defined QLOGG_OUT (echo ==^> Archives: !QLOGG_OUT!) else (echo ==^> Archives: !CD!\dist)
docker compose run --rm build !CMD!
set "STATUS=!errorlevel!"
if not "!STATUS!"=="0" goto fail
if defined PAUSE_ON_EXIT pause
endlocal
exit /b 0

:dryrun
if not defined QLOGG_OUT set "QLOGG_OUT=!CD!\dist"
echo(QLOGG_OUT=!QLOGG_OUT!
echo(docker compose run --rm build !CMD!
endlocal
exit /b 0

:split
rem Moves the first space-delimited token of REST, quotes kept, into TOK.
set "TOK="
set "INQ="
:split_blank
if not defined REST exit /b 0
if "!REST:~0,1!"==" " (
  set "REST=!REST:~1!"
  goto split_blank
)
:split_char
if not defined REST exit /b 0
set "C=!REST:~0,1!"
if not defined INQ if "!C!"==" " exit /b 0
if "!C!"=="!QT!" (if defined INQ (set "INQ=") else set "INQ=1")
set "TOK=!TOK!!C!"
set "REST=!REST:~1!"
goto split_char

:usage
echo usage: container.bat [--rebuild] [--out DIR] [build^|check^|clean^|shell^|command]
echo QLOGG_CONTAINER_DRYRUN=1 prints the docker compose run line and runs nothing.
endlocal
exit /b 0

:fail
if defined PAUSE_ON_EXIT pause
if not defined STATUS set "STATUS=1"
rem The run's own status, such as 124 at the time limit, outlives endlocal.
for %%s in (!STATUS!) do endlocal & exit /b %%s
