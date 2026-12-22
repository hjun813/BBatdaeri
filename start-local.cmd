@echo off
setlocal
cd /d "%~dp0backend"
set "PATH=%ProgramFiles%\Docker\Docker\resources\bin;%PATH%"
docker info >nul 2>&1
if errorlevel 1 (
  echo Start Docker Desktop and finish first-time setup.
  if exist "%ProgramFiles%\Docker\Docker\Docker Desktop.exe" start "" "%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
  powershell -NoProfile -Command "foreach ($i in 1..60) { docker info *> $null; if ($LASTEXITCODE -eq 0) {exit 0}; Start-Sleep 3 }; exit 1"
  if errorlevel 1 goto failed
)
docker compose up -d --wait || goto failed
start "bbatdaeri API" cmd /k mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local -Dspring-boot.run.arguments=--spring.config.location=classpath:/
powershell -NoProfile -Command "foreach ($i in 1..120) { try { if ((Invoke-RestMethod http://127.0.0.1:8080/actuator/health -TimeoutSec 2).status -eq 'UP') {exit 0} } catch {}; Start-Sleep 2 }; exit 1"
if errorlevel 1 goto failed
cd /d "%~dp0frontend"
call npm.cmd run dev -- --open
exit /b
:failed
echo Startup failed. Check Docker Desktop and the API window.
pause
exit /b 1
