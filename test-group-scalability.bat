@echo off
setlocal
where node >nul 2>nul
if errorlevel 1 (
  echo Node.js is required to run browser benchmark regression checks.
  exit /b 1
)
node tests\group-scalability-core.test.js
if errorlevel 1 exit /b 1
node tests\group-scalability-page.test.js
exit /b %errorlevel%
