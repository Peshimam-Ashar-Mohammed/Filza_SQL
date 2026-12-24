@echo off
setlocal EnableExtensions

rem Change to project root (directory containing this script)
cd /d "%~dp0"

echo ========================================
echo   FilzaDB - Dev Build ^& Run
echo ========================================
echo.

call "%~dp0build.bat" --no-pause
set "BUILD_EXIT=%ERRORLEVEL%"

if not "%BUILD_EXIT%"=="0" (
    echo.
    echo [FAILURE] Stopping dev workflow because the build failed.
    endlocal & exit /b %BUILD_EXIT%
)

echo.
echo [INFO] Build succeeded. Launching FilzaDB CLI...
echo.
call "%~dp0run.bat"
set "RUN_EXIT=%ERRORLEVEL%"

endlocal & exit /b %RUN_EXIT%
