@echo off
setlocal EnableExtensions

rem Change to repository root (parent of scripts\)
cd /d "%~dp0.."

echo ========================================
echo   FilzaDB - Git Commit ^& Push Helper
echo ========================================
echo Repository root: "%CD%"
echo.

where git >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Git was not found in PATH.
    echo Please install Git for Windows and add it to PATH.
    endlocal & exit /b 1
)

git rev-parse --is-inside-work-tree >nul 2>&1
if errorlevel 1 (
    echo [ERROR] "%CD%" is not a Git repository.
    endlocal & exit /b 1
)

for /f "delims=" %%b in ('git branch --show-current') do set "BRANCH=%%b"
if not defined BRANCH (
    echo [ERROR] Detached HEAD detected. Checkout a branch before pushing.
    endlocal & exit /b 1
)

echo Current branch: %BRANCH%
echo.
echo Working tree status:
git status --short
echo.

rem Stage intended changes while respecting .gitignore
git add -A
if errorlevel 1 (
    echo [ERROR] Failed to stage files.
    endlocal & exit /b 1
)

rem Safety guard: ensure generated output, runtime data, logs, and secrets are never committed
git reset -q -- target/ logs/ data/*.fdb data/*.fidx data/*.wal data/*.db .env .env.* *.key *.pem *.p12 *.jks credentials.* secrets.* *.fdb *.fidx *.wal *.db *.log >nul 2>&1

git diff --cached --quiet
if not errorlevel 1 (
    echo [INFO] No staged changes to commit.
    endlocal & exit /b 0
)

echo Staged diff summary:
echo ----------------------------------------
git diff --cached --stat
echo ----------------------------------------
echo.

set "COMMIT_MSG=%~1"
if not defined COMMIT_MSG (
    set /p "COMMIT_MSG=Enter commit message: "
)

if not defined COMMIT_MSG (
    echo [ERROR] Commit message cannot be empty.
    endlocal & exit /b 1
)

echo.
echo Branch         : %BRANCH%
echo Commit message : %COMMIT_MSG%
echo Remote         : origin/%BRANCH%
echo.
set "CONFIRM="
set /p "CONFIRM=Commit and push these changes? [y/N]: "
if /i not "%CONFIRM%"=="y" (
    echo [CANCELLED] Commit and push aborted. Changes remain staged for review.
    endlocal & exit /b 0
)

echo.
echo Committing changes...
git commit -m "%COMMIT_MSG%"
if errorlevel 1 (
    echo [FAILURE] Git commit failed.
    endlocal & exit /b 1
)

echo.
echo Pushing %BRANCH% to origin...
git push origin "%BRANCH%"
set "PUSH_EXIT=%ERRORLEVEL%"

echo.
if "%PUSH_EXIT%"=="0" (
    echo [SUCCESS] Changes committed and pushed to origin/%BRANCH%.
) else (
    echo [FAILURE] Git push failed with exit code %PUSH_EXIT%.
    echo Check your network connection and Git credentials ^(no force-push is performed^).
)

endlocal & exit /b %PUSH_EXIT%
