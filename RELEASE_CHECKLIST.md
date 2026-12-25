# FilzaDB Release Acceptance Checklist

- [x] Clean Java 21 Maven build (`mvn clean package`)
- [x] All automated tests pass (**46 tests run, 0 failures, 0 errors, 0 skipped**)
- [x] No known critical or high-severity data-integrity defects from `docs/PRODUCTION_AUDIT.md` remain open
- [x] True WAL-before-data ordering verified with deterministic crash-injection tests across 4 persistence boundaries
- [x] Committed data survives clean shutdown and simulated post-commit crash restart
- [x] Uncommitted transactions are rolled back cleanly on startup recovery
- [x] Index results match sequential scans across exact, range, and 200-step randomized differential tests
- [x] `CHECK DATABASE;` detects deliberate corruption strictly read-only; `REINDEX <table>;` restores safely
- [x] Existing v0.1.0 `data/ashza/` database files verified readable via read-only temp copy
- [x] Exclusive OS-level `FileLock` prevents concurrent write access to the same data directory
- [x] Multiline FSQL handles strings with `;`, `''` escapes, comments, paren balance, blank-Enter/CANCEL/`EXIT`/`Ctrl+C`/`Ctrl+Z+Enter`
- [x] Friendly errors with typo suggestions, available DB/table lists, and unguarded `REMOVE`/`DELETE` safety blocking
- [x] Native FSQL & SQL-compatible syntaxes compile into identical ASTs and pass end-to-end tests
- [x] Windows scripts (`build.bat`, `test.bat`, `run.bat`, `dev.bat`, `scripts\git-push.bat`) work in paths containing spaces
- [x] No user `data/` files or generated `target/` artifacts are tracked in Git
- [x] Documentation (`README.md`, `QUICKSTART.md`, `FSQL_LANGUAGE.md`, `ARCHITECTURE.md`, `STORAGE_FORMAT.md`, `RELIABILITY.md`, `TESTING.md`, `LIMITATIONS.md`, `docs/PRODUCTION_AUDIT.md`) matches verified behavior
- [x] Release artifacts (`target/filzadb-0.1.0.jar`) build reproducibly on Java 21
