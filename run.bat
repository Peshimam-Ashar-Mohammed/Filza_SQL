@echo off
setlocal EnableExtensions

rem Change to project root (directory containing this script)
cd /d "%~dp0"

where java >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Java was not found in PATH.
    echo Please install JDK 21 or later and add it to PATH.
    endlocal & exit /b 1
)

if not exist "target\classes\com\filza\Main.class" (
    echo [INFO] Compiled classes not found. Building FilzaDB first...
    echo.
    where mvn >nul 2>&1
    if errorlevel 1 (
        echo [ERROR] Maven ^(mvn^) was not found in PATH, so FilzaDB cannot be built automatically.
        echo Please install Apache Maven and add its bin directory to PATH.
        endlocal & exit /b 1
    )

    call mvn clean package
    if errorlevel 1 (
        echo.
        echo [FAILURE] Build failed. Cannot start FilzaDB.
        endlocal & exit /b 1
    )
    echo.
)

echo Starting FilzaDB...
java -cp "%CD%\target\classes" com.filza.Main
set "EXIT_CODE=%ERRORLEVEL%"

if not "%EXIT_CODE%"=="0" (
    echo.
    echo [FAILURE] FilzaDB exited with code %EXIT_CODE%.
)

endlocal & exit /b %EXIT_CODE%
