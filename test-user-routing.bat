@echo off
setlocal
cd /d "%~dp0"
if not exist out mkdir out
javac -encoding UTF-8 -sourcepath src -d out src\csen503\UserRoutingSelfTest.java
if errorlevel 1 exit /b 1
java -cp out csen503.UserRoutingSelfTest
exit /b %ERRORLEVEL%
