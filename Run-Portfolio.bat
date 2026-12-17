@echo off
title Engineering Portfolio - Docker Manager
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\docker-manager.ps1" %*
if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [ERROR] Command exited with code %ERRORLEVEL%.
    pause
)
