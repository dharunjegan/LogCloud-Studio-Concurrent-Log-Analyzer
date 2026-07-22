package com.omnilog.engine.search;

import com.omnilog.engine.parser.PatternCompiler;
import com.omnilog.model.LogEntry;
import com.omnilog.model.SearchResult;
import com.omnilog.util.LoggerUtil;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * ============================================================
 * FILE         : RegexSearchEngine.java
 * PACKAGE      : com.omnilog.engine.search
 * LOCATION     : src/main/java/com/omnilog/engine/search/
 * LAYER        : Search Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Searches log entries using a full regular expression pattern.
 *   Supports all Java regex features (lookahead, groups, etc.).
 *
 *   KEY DIFFERENCE FROM KEYWORD SEARCH:
 *   - Uses RegexUtils.compile() cache — pattern compiled ONCE
 *   - Finds ALL match positions in the line (for highlighting)
 *   - Returns groups from named capture groups if present
 *   - Overrides findHighlightRanges() to use regex match positions
 *
 *   VALIDATION:
 *   validateQuery() compiles the regex eagerly to detect syntax errors
 *   before the search starts — provides immediate user feedback.
 *
 * THREAD SAFETY: ✅ Stateless — Matcher created per-call (local var).
 * ============================================================
 */
public class RegexSearchEngine extends AbstractSearchEngine {

    private static final Logger log = LoggerUtil.getLogger(RegexSearchEngine.class);

    @Override
    public String getSearchTypeName() { return "Regex Search"; }

    @Override
    public SearchResult.SearchType getSearchType() {
        return SearchResult.SearchType.REGEX;
    }

    @Override
    public Optional<String> validateQuery(String query) {
        Optional<String> base = super.validateQuery(query);
        if (base.isPresent()) return base;
        // Attempt to compile — report syntax errors to user
        try {
            Pattern.compile(query);
            return Optional.empty();
        } catch (PatternSyntaxException e) {
            return Optional.of("Invalid regex pattern: " + e.getDescription() +
                    " at index " + e.getIndex());
        }
    }

    @Override
    protected boolean matches(LogEntry entry, SearchContext context) {
        if (entry == null || entry.getRawLine() == null) return false;
        try {
            int flags = context.isCaseSensitive()
                    ? 0 : Pattern.CASE_INSENSITIVE;
            Pattern p = PatternCompiler.compileCustom(context.getQuery(), flags);
            return p.matcher(entry.getRawLine()).find();
        } catch (PatternSyntaxException e) {
            // Invalid regex — should have been caught by validateQuery()
            log.warn("Invalid regex during search: {}", e.getMessage());
            return false;
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>Overrides the default string-search highlighting to use
     * regex Matcher.start()/end() positions for accurate highlighting
     * even when the match is non-contiguous (e.g., regex with wildcards).
     */
    @Override
    protected List<SearchResult.HighlightRange> findHighlightRanges(
            String rawLine, SearchContext context) {
        if (rawLine == null || context.getQuery() == null) return List.of();

        List<SearchResult.HighlightRange> ranges = new ArrayList<>(4);
        try {
            int flags = context.isCaseSensitive()
                    ? 0 : Pattern.CASE_INSENSITIVE;
            Pattern p = PatternCompiler.compileCustom(context.getQuery(), flags);
            Matcher m = p.matcher(rawLine);
            while (m.find()) {
                ranges.add(new SearchResult.HighlightRange(m.start(), m.end()));
            }
        } catch (PatternSyntaxException e) {
            return List.of(); // Graceful degradation
        }
        return ranges;
    }
}
