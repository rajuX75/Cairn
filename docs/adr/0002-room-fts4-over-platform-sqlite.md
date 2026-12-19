# ADR 0002: Use Room `@Fts4` on Platform SQLite Instead of FTS5 for MVP

- **Status:** Accepted
- **Date:** 2026-12-15

## Context

PRD Section 19 specifies Full-Text Search (FTS5) over `message.content` and `conversation.title`. During Phase 1 Robolectric verification against Android API 35's native SQLite binary (`android.database.sqlite`), executing `CREATE VIRTUAL TABLE ... USING fts5(...)` failed with:

```
android.database.sqlite.SQLiteException: no such module: fts5 (code 1 SQLITE_ERROR)
```

Android's AOSP platform SQLite (API 28–35) is compiled with `FTS3` and `FTS4`, not `FTS5`. Room 2.7.0 likewise exposes `@Fts3` and `@Fts4`, not `@Fts5`.

## Decision

For MVP (Phases 1–8), Cairn uses Room-managed `@Fts4(contentEntity = ...)` virtual tables (`conversation_fts` and `message_fts`) backed by Android's built-in SQLite engine rather than shipping an extra 2–3 MB bundled SQLite binary (`androidx.sqlite:sqlite-bundled`) solely for FTS5.

## Consequences

- **Pros:** Works identically across all Android API 28–36 devices and Robolectric without extra native SQLite binaries; Room KSP validates queries at compile time, generates synchronization triggers automatically, and exports the virtual tables into `core/database/schemas/com.cairn.core.database.CairnDatabase/1.json`.
- **Cons:** Lacks FTS5-specific `bm25()` ranking until v1.1.
- **Upgrade Path (v1.1):** When SQLCipher (bundled SQLite with FTS5 enabled) is introduced for optional encrypted conversations in v1.1, a tested Room migration can upgrade `conversation_fts` / `message_fts` to FTS5 without changing the `conversation` or `message` tables.
