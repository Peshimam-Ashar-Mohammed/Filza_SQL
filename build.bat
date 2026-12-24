@echo off
setlocal EnableExtensions

rem Change to project root (directory containing this script)
cd /d "%~dp0"

set "NO_PAUSE=0"
if /i "%~1"=="--no-pause" set "NO_PAUSE=1"
if defined CI set "NO_PAUSE=1"

echo ========================================
echo   FilzaDB - Build ^& Package
echo ========================================
echo Project root: "%CD%"
echo.

where java >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Java was not found in PATH.
    echo Please install JDK 21 or later and add it to PATH.
    set "EXIT_CODE=1"
    goto :done
)

where mvn >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Maven ^(mvn^) was not found in PATH.
    echo Please install Apache Maven and add its bin directory to PATH.
    set "EXIT_CODE=1"
    goto :done
)

echo Running: mvn clean package
echo.
call mvn clean package
set "EXIT_CODE=%ERRORLEVEL%"

echo.
if "%EXIT_CODE%"=="0" (
    echo [SUCCESS] FilzaDB build and tests completed successfully.
) else (
    echo [FAILURE] FilzaDB build failed with exit code %EXIT_CODE%.
)

:done
echo.
if "%NO_PAUSE%"=="0" (
    echo %CMDCMDLINE% | find /i "/c" >nul
    if not errorlevel 1 (
        echo %CMDCMDLINE% | find /i "%~nx0" >nul
        if not errorlevel 1 pause
    )
)
endlocal & exit /b %EXIT_CODE%
