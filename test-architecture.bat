@echo off
cd /d "%~dp0"
if not exist out mkdir out
javac --add-modules jdk.httpserver -sourcepath src -d out src\csen503\ArchitectureSelfTest.java
if errorlevel 1 exit /b 1
java -cp out csen503.ArchitectureSelfTest
