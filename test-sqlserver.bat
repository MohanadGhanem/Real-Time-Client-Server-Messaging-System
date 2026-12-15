@echo off
setlocal
cd /d "%~dp0"
if not "%CSEN503_SQL_TEST_CONFIRM%"=="development" (
  echo ERROR: Set CSEN503_SQL_TEST_CONFIRM=development only for a disposable development DB.
  exit /b 1
)
call mvn -q compile exec:java -Dexec.mainClass=csen503.SqlServerIntegrationSelfTest
exit /b %ERRORLEVEL%
