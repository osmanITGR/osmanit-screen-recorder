@echo off
rem Double-click this to issue an unlock code.
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0Make-Code.ps1"
if errorlevel 1 (
  echo.
  echo The script stopped with an error. The message is above.
  pause
)
