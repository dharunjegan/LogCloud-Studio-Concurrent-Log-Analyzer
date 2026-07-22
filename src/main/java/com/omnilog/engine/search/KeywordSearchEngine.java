package com.omnilog.engine.search;

import com.omnilog.model.LogEntry;
import com.omnilog.model.SearchResult;

/**
 * ============================================================
 * FILE         : KeywordSearchEngine.java
 * PACKAGE      : com.omnilog.engine.search
 * LOCATION     : src/main/java/com/omnilog/engine/search/
 * LAYER        : Search Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Searches log entries for a literal keyword string.
 *   The match is performed against the FULL raw log line —
 *   not just the parsed message field — so users can search
 *   for any text fragment (thread names, logger names, etc.).
 *
 *   CASE SENSITIVITY:
 *   Controlled by SearchContext.isCaseSensitive().
 *   Default: case-insensitive (most user-friendly).
 *   For case-insensitive: converts both line and query to lowercase
 *   once per match call — O(n) but unavoidable.
 *
 * PERFORMANCE:
 *   String.contains() (or indexOf) is implemented in Java using
 *   the Boyer-Moore-Horspool algorithm in the JDK — O(n) average.
 *   For very short queries (< 3 chars), naive O(n*m) applies, but
 *   log lines are typically < 500 chars, so this is fine.
 *
 * THREAD SAFETY: ✅ Stateless — inherits from AbstractSearchEngine.
 * ============================================================
 */
public class KeywordSearchEngine extends AbstractSearchEngine {

    @Override
    public String getSearchTypeName() { return "Keyword Search"; }

    @Override
    public SearchResult.SearchType getSearchType() {
        return SearchResult.SearchType.KEYWORD;
    }

    @Override
    protected boolean matches(LogEntry entry, SearchContext context) {
        if (entry == null || entry.getRawLine() == null) return false;
        String rawLine = entry.getRawLine();
        String query   = context.getQuery();

        if (context.isCaseSensitive()) {
            return rawLine.contains(query);
        } else {
            return rawLine.toLowerCase().contains(query.toLowerCase());
        }
    }
}
