@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-pos.ps1" -Action run
if errorlevel 1 pause
