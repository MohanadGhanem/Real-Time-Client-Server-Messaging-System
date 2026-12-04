@echo off
cd /d "%~dp0"
if not exist out mkdir out
javac --add-modules jdk.httpserver -sourcepath src -d out src\csen503\Main.java
if errorlevel 1 (
  echo Compilation failed. Make sure JDK 17+ is installed.
  exit /b 1
)
java --add-modules jdk.httpserver -cp out csen503.Main %*
