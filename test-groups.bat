@echo off
cd /d "%~dp0"
if not exist out mkdir out
javac -sourcepath src -d out src\csen503\GroupSyncSelfTest.java
if errorlevel 1 exit /b 1
java -cp out csen503.GroupSyncSelfTest
