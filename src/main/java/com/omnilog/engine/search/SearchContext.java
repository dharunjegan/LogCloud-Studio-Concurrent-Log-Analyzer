package com.omnilog.engine.search;

import com.omnilog.config.AppConfig;
import com.omnilog.engine.parser.LogParser;
import com.omnilog.model.LogLevel;
import com.omnilog.util.ValidationUtils;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * ============================================================
 * FILE         : SearchContext.java
 * PACKAGE      : com.omnilog.engine.search
 * LOCATION     : src/main/java/com/omnilog/engine/search/
 * LAYER        : Search Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Immutable value object that bundles all parameters needed
 *   by a SearchEngine to execute a search operation.
 *
 *   Instead of having SearchEngine implementations accept 8+
 *   parameters per method, we pack all search parameters into
 *   one object. This makes the SearchEngine interface stable:
 *   new search options can be added to SearchContext without
 *   changing the SearchEngine interface signature.
 *
 *   PARAMETERS:
 *   - filePath      → the file to search
 *   - charset       → file's encoding
 *   - parser        → the LogParser to use for decoding lines
 *   - config        → runtime config (chunk size, max results)
 *   - query         → the search string (keyword, regex, etc.)
 *   - caseSensitive → whether the search is case-sensitive
 *   - levelFilter   → optional set of LogLevels to include
 *   - startTime     → optional start of timestamp range filter
 *   - endTime       → optional end of timestamp range filter
 *   - maxResults    → maximum number of results to return
 *
 * DESIGN PATTERN:
 *   Parameter Object — bundles related parameters.
 *   Builder — fluent construction with optional fields.
 *
 * THREAD SAFETY:
 *   ✅ Fully immutable after construction.
 *   ✅ Safe to pass to multiple concurrent search threads.
 * ============================================================
 */
public final class SearchContext {

    // =========================================================
    // REQUIRED FIELDS
    // =========================================================

    /** The log file to search. */
    private final Path filePath;

    /** The file's character encoding. */
    private final java.nio.charset.Charset charset;

    /** The log parser to decode lines during search. */
    private final LogParser parser;

    /** Application runtime configuration. */
    private final AppConfig config;

    /** The search query string. */
    private final String query;

    // =========================================================
    // OPTIONAL FILTERS
    // =========================================================

    /** Whether the query is case-sensitive. Default: false. */
    private final boolean caseSensitive;

    /**
     * Optional set of log levels to include in results.
     * If null or empty, all levels are included.
     */
    private final Set<LogLevel> levelFilter;

    /**
     * Optional start of the timestamp range filter (inclusive).
     * If null, no lower bound is applied.
     */
    private final LocalDateTime startTime;

    /**
     * Optional end of the timestamp range filter (inclusive).
     * If null, no upper bound is applied.
     */
    private final LocalDateTime endTime;

    /**
     * Maximum number of results to return. Default: from config.
     * Prevents memory exhaustion on overly broad searches.
     */
    private final int maxResults;

    // =========================================================
    // CONSTRUCTOR (private — use Builder)
    // =========================================================

    private SearchContext(Builder b) {
        this.filePath      = ValidationUtils.requireNonNull(b.filePath, "filePath");
        this.charset       = ValidationUtils.requireNonNull(b.charset, "charset");
        this.parser        = ValidationUtils.requireNonNull(b.parser, "parser");
        this.config        = ValidationUtils.requireNonNull(b.config, "config");
        this.query         = ValidationUtils.requireNonBlank(b.query, "query");
        this.caseSensitive = b.caseSensitive;
        this.levelFilter   = b.levelFilter != null
                ? Set.copyOf(b.levelFilter) : Set.of();
        this.startTime     = b.startTime;
        this.endTime       = b.endTime;
        this.maxResults    = b.maxResults > 0
                ? b.maxResults : config.getMaxSearchResults();
    }

    // =========================================================
    // ACCESSORS
    // =========================================================

    /** @return path to the log file to search */
    public Path getFilePath()   { return filePath; }

    /** @return the file's charset */
    public java.nio.charset.Charset getCharset() { return charset; }

    /** @return the log parser to use during search */
    public LogParser getParser() { return parser; }

    /** @return runtime application configuration */
    public AppConfig getConfig() { return config; }

    /** @return the search query string */
    public String getQuery()    { return query; }

    /** @return true if the search is case-sensitive */
    public boolean isCaseSensitive() { return caseSensitive; }

    /**
     * @return set of log levels to filter results by;
     *         empty set means all levels are included
     */
    public Set<LogLevel> getLevelFilter() { return levelFilter; }

    /** @return optional start of the timestamp range, or null */
    public LocalDateTime getStartTime() { return startTime; }

    /** @return optional end of the timestamp range, or null */
    public LocalDateTime getEndTime()   { return endTime; }

    /** @return maximum number of results to return */
    public int getMaxResults() { return maxResults; }

    /**
     * Returns true if a log level filter is active
     * (i.e., the level filter set is non-empty).
     *
     * @return true if level filtering is active
     */
    public boolean hasLevelFilter() { return !levelFilter.isEmpty(); }

    /**
     * Returns true if a timestamp range filter is active
     * (either startTime or endTime is non-null).
     *
     * @return true if timestamp filtering is active
     */
    public boolean hasTimeFilter() { return startTime != null || endTime != null; }

    // =========================================================
    // BUILDER
    // =========================================================

    /** Fluent builder for {@link SearchContext}. */
    public static final class Builder {

        private Path filePath;
        private java.nio.charset.Charset charset = java.nio.charset.StandardCharsets.UTF_8;
        private LogParser parser;
        private AppConfig config;
        private String query;
        private boolean caseSensitive = false;
        private Set<LogLevel> levelFilter;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private int maxResults = 0; // 0 = use config default

        public Builder filePath(Path path)    { this.filePath  = path; return this; }
        public Builder charset(java.nio.charset.Charset c) { this.charset = c; return this; }
        public Builder parser(LogParser p)    { this.parser    = p; return this; }
        public Builder config(AppConfig c)    { this.config    = c; return this; }
        public Builder query(String q)        { this.query     = q; return this; }
        public Builder caseSensitive(boolean cs) { this.caseSensitive = cs; return this; }
        public Builder levelFilter(Set<LogLevel> levels) { this.levelFilter = levels; return this; }
        public Builder startTime(LocalDateTime st) { this.startTime = st; return this; }
        public Builder endTime(LocalDateTime et)   { this.endTime   = et; return this; }
        public Builder maxResults(int max)    { this.maxResults = max; return this; }

        /** @return new immutable SearchContext */
        public SearchContext build() { return new SearchContext(this); }
    }

    @Override
    public String toString() {
        return "SearchContext{query='" + query + "', caseSensitive=" + caseSensitive +
                ", levelFilter=" + levelFilter + ", timeFilter=" + hasTimeFilter() +
                ", maxResults=" + maxResults + '}';
    }
}
