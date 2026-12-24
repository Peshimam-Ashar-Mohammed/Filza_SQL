# Changelog

All notable changes to FilzaDB will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project tracks milestones sequentially starting at `0.1.0`.

## [Unreleased]

### Phase A — Project Stabilization
- **Added** `.gitignore` excluding Maven `target/`, runtime database files, logs, IDE files, OS artifacts, and secrets.
- **Added** `data/.gitkeep` to preserve the runtime data directory in Git while ignoring its contents.
- **Added** Windows automation scripts: `build.bat`, `run.bat`, `test.bat`, `dev.bat`, and `scripts/git-push.bat`.
- **Added** GitHub Actions CI workflow (`.github/workflows/ci.yml`) running `mvn --batch-mode clean package` on Java 21.
- **Added** `FSQL_LANGUAGE.md` (draft language specification), `CHANGELOG.md`, and `CONTRIBUTING.md`.
- **Added** `DatabaseEngineTest` JUnit 5 smoke test verifying `DatabaseEngine` start/shutdown lifecycle.
- **Changed** `pom.xml` to include project metadata, explicit compiler release/encoding config, and `maven-jar-plugin` `mainClass` manifest (`com.filza.Main`).
- **Changed** `README.md` to accurately reflect implemented features, Windows quick-start, Linux/macOS commands, architecture, project structure, and roadmap.
- **Removed** tracked Maven build artifacts (`target/`) from Git tracking.
- **Removed** stray empty directories (`clean/`, `scriptsmvn/`, `test/`).

### Pre-existing Untracked Work Preserved (Not Yet Implemented)
- `src/main/java/com/filza/sql/lexer/TokenType.java` (draft enum)
- `src/main/java/com/filza/sql/lexer/Token.java` (draft token class)
- `src/main/java/com/filza/sql/lexer/Lexer.java` (empty placeholder)

## [0.1.0] - Initial Working Shell (`05c190d`)
- Initial Maven Java 21 project setup with JUnit 5 dependency.
- `Main` entry point wiring `DatabaseEngine` and `Shell`.
- Interactive CLI shell with purple/lavender ANSI theme and startup banner.
- `CommandProcessor` with `HELP`, `VERSION`, `STATUS`, `ABOUT`, `SYSINFO`, `CLEAR`, `BANNER`, `TIME`, and `EXIT`.
- `DatabaseEngine` lifecycle skeleton (`start`, `shutdown`, `isRunning`).
