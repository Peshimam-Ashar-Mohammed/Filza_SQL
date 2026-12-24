# Contributing to FilzaDB

Thank you for contributing to FilzaDB! This project is built incrementally from scratch in Java 21 to learn and implement real database engine internals.

## Core Principles

1. **Correctness before complexity.**
2. **No external database engines.** Do not add SQLite, MySQL, PostgreSQL, H2, Derby, or similar libraries.
3. **Minimal dependencies.** Stick to the Java 21 standard library and JUnit 5 unless clearly justified.
4. **Separation of concerns.** Keep CLI logic (`com.filza.cli`), engine coordination (`com.filza.engine`), language processing (`com.filza.sql`), execution (`com.filza.execution`), and storage (`com.filza.storage`) cleanly separated.
5. **Real behavior only.** Do not claim a feature works until it is implemented, persistent (where applicable), and tested.

## Development Workflow

1. Inspect existing code before making changes.
2. Work on one small, independently testable milestone at a time.
3. Write readable Java 21 code with meaningful comments explaining non-obvious decisions.
4. Avoid swallowed exceptions, empty catch blocks, unexplained hardcoded paths, and unnecessary global mutable state.
5. Validate user inputs and throw meaningful exceptions.
6. Add or update JUnit 5 tests for every meaningful feature.
7. Run the full build and tests before finishing:
   - Windows: `build.bat` (or `test.bat`)
   - Linux / macOS: `mvn clean package`
8. Update documentation whenever behavior changes:
   - `README.md`
   - `FSQL_LANGUAGE.md` (when language behavior changes)
   - `CHANGELOG.md`

## Git & Commit Guidelines

- Use small, focused commits with clear messages following Conventional Commits style:
  - `feat(lexer): add keyword tokenization`
  - `test(lexer): cover string literal handling`
  - `docs: document FSQL lexical rules`
  - `fix(parser): handle missing semicolon`
  - `chore: untrack Maven target output`
- Never commit `target/`, IDE files, logs, secrets, or runtime database files.
- Never force-push to `main`.
- On Windows, you can use `scripts\git-push.bat` to review staged changes, enter a commit message, confirm, and push safely.

## Pull Requests

- Keep changes focused on a single phase or bug fix.
- Verify GitHub Actions CI passes (`mvn --batch-mode clean package` on Java 21).
- Describe what changed, how it was tested, and any remaining limitations honestly.
