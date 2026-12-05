@echo off
setlocal
cd /d "%~dp0"
call mvn -q -DskipTests compile
if errorlevel 1 exit /b 1
call mvn -q exec:java -Dexec.mainClass=csen503.ConnectionManagerSelfTest
exit /b %ERRORLEVEL%
