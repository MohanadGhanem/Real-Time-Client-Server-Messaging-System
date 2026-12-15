@echo off
setlocal
cd /d "%~dp0"
if not exist out mkdir out
javac -encoding UTF-8 -sourcepath src -d out src\csen503\PrivateHistorySelfTest.java
if errorlevel 1 exit /b 1
java -cp out csen503.PrivateHistorySelfTest
exit /b %errorlevel%
