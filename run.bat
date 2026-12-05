@echo off
cd /d "%~dp0"
where mvn >nul 2>nul
if errorlevel 1 (
  echo ERROR: Apache Maven is not installed or not on PATH.
  echo Install Maven and JDK 17+, then reopen the terminal.
  echo See README.md for setup instructions.
  exit /b 1
)
if "%~1"=="" (
  call mvn -q compile exec:java -Dexec.mainClass=csen503.Main
) else (
  call mvn -q compile exec:java -Dexec.mainClass=csen503.Main "-Dexec.args=%~1"
)
exit /b %ERRORLEVEL%
