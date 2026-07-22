package com.omnilog.model;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * ============================================================
 * FILE         : SearchResult.java
 * PACKAGE      : com.omnilog.model
 * LOCATION     : src/main/java/com/omnilog/model/
 * LAYER        : Domain Model Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Immutable value object representing a single search match
 *   produced by any SearchEngine implementation.
 *
 *   When a user runs a Keyword/Regex/Timestamp/IP/Module search,
 *   the SearchEngine scans the file and emits one SearchResult
 *   per matched log line. These results are:
 *     - Displayed in SearchPanel's TableView
 *     - Highlighted in DashboardView when user clicks a result
 *     - Exported via ExportController
 *
 *   A SearchResult wraps:
 *     - The matched LogEntry (for full structured access)
 *     - The byte offset in the file (for "Jump to" feature)
 *     - The matched text excerpt (for inline preview in table)
 *     - Highlight positions within the raw line (for text highlighting)
 *     - The search query that produced this match
 *     - The search type (KEYWORD, REGEX, TIMESTAMP, MODULE, IP)
 *
 * DESIGN PATTERN:
 *   Value Object. Immutable after construction.
 *   Uses a compact constructor approach (record-like, but not a
 *   Java record so we can add validation and display helpers).
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — carries only search match data.
 *   No search logic, no file I/O, no display logic.
 *
 * THREAD SAFETY:
 *   ✅ Fully immutable — safe for use across threads.
 *   SearchEngine implementations can create these from multiple
 *   Consumer threads and collect them into a thread-safe list.
 *
 * MEMORY:
 *   Each SearchResult holds a reference to its LogEntry.
 *   Since LogEntry is immutable and small, no defensive copy needed.
 *   The highlightRanges list is unmodifiable after construction.
 * ============================================================
 */
public final class SearchResult {

    // =========================================================
    // SEARCH TYPE ENUM (nested for cohesion)
    // =========================================================

    /**
     * Identifies which SearchEngine implementation produced
     * this result. Used by SearchPanel to display the correct
     * icon and color code per result type.
     */
    public enum SearchType {
        KEYWORD   ("Keyword",   "#64B5F6"),
        REGEX     ("Regex",     "#CE93D8"),
        TIMESTAMP ("Timestamp", "#80CBC4"),
        MODULE    ("Module",    "#A5D6A7"),
        IP        ("IP Address","#FFE082");

        private final String displayName;
        private final String color;

        SearchType(String displayName, String color) {
            this.displayName = displayName;
            this.color = color;
        }

        public String getDisplayName() { return displayName; }
        public String getColor()       { return color; }
    }

    // =========================================================
    // HIGHLIGHT RANGE (nested for cohesion)
    //
    // Represents the start+end character positions within
    // the raw log line where the match was found.
    // Used by SearchPanel's cell factory to render highlighted
    // text (matching portion in a bold/colored TextFlow).
    // =========================================================

    /**
     * Represents a character range [start, end) within a string
     * where the search match occurred. Used for text highlighting.
     */
    public record HighlightRange(int start, int end) {
        /**
         * Validates that start ≤ end and both are non-negative.
         *
         * @throws IllegalArgumentException if range is invalid
         */
        public HighlightRange {
            if (start < 0 || end < 0 || start > end) {
                throw new IllegalArgumentException(
                        "Invalid highlight range: [" + start + ", " + end + ")");
            }
        }

        /** @return length of the highlighted region */
        public int length() { return end - start; }
    }

    // =========================================================
    // FIELDS
    // =========================================================

    /**
     * The matched log entry. Never null.
     * Provides access to lineNumber, level, timestamp, etc.
     */
    private final LogEntry matchedEntry;

    /**
     * The query string that produced this match.
     * E.g., "NullPointerException" or "192.168.1.*" or "ERROR"
     */
    private final String query;

    /** Type of search that produced this result. */
    private final SearchType searchType;

    /**
     * Short excerpt of the matched line for inline display
     * in the SearchPanel results table (max 200 characters).
     * Typically the portion around the match, not the entire line.
     */
    private final String matchExcerpt;

    /**
     * Character ranges within matchedEntry.getRawLine()
     * where the match occurs. Used for text highlighting.
     * May be empty if highlighting is not supported by the
     * search type (e.g., timestamp range matches).
     */
    private final List<HighlightRange> highlightRanges;

    /**
     * Sequential rank of this result in the full result set.
     * 1-based. Used for display numbering in the result table.
     */
    private final int resultRank;

    /**
     * Time taken to produce this specific result in nanoseconds.
     * Used by BenchmarkController for search performance analysis.
     */
    private final long matchTimeNanos;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    private SearchResult(Builder builder) {
        this.matchedEntry    = Objects.requireNonNull(builder.matchedEntry,
                "matchedEntry must not be null");
        this.query           = builder.query != null ? builder.query : "";
        this.searchType      = builder.searchType != null
                ? builder.searchType : SearchType.KEYWORD;
        this.matchExcerpt    = buildExcerpt(builder.matchExcerpt,
                matchedEntry.getRawLine());
        this.highlightRanges = builder.highlightRanges != null
                ? Collections.unmodifiableList(builder.highlightRanges)
                : Collections.emptyList();
        this.resultRank      = builder.resultRank;
        this.matchTimeNanos  = builder.matchTimeNanos;
    }

    /**
     * Builds a safe excerpt: uses provided excerpt if non-null,
     * otherwise truncates the raw line to 200 chars.
     */
    private static String buildExcerpt(String provided, String rawLine) {
        if (provided != null && !provided.isBlank()) return provided;
        if (rawLine == null || rawLine.isBlank()) return "";
        return rawLine.length() > 200
                ? rawLine.substring(0, 200) + "…"
                : rawLine;
    }

    // =========================================================
    // ACCESSORS
    // =========================================================

    /**
     * Returns the full matched LogEntry.
     * Use this to access lineNumber, level, timestamp, message, etc.
     *
     * @return the matched LogEntry, never null
     */
    public LogEntry getMatchedEntry() { return matchedEntry; }

    /**
     * Convenience: returns the line number of the match.
     * Equivalent to getMatchedEntry().getLineNumber().
     *
     * @return 1-based line number
     */
    public long getLineNumber() { return matchedEntry.getLineNumber(); }

    /**
     * Convenience: returns the byte offset of the match.
     * Used by the "Jump to" feature to seek directly to this line.
     *
     * @return byte offset in the source file
     */
    public long getByteOffset() { return matchedEntry.getByteOffset(); }

    /**
     * Convenience: returns the log level of the matched entry.
     *
     * @return the log level, never null
     */
    public LogLevel getLevel() { return matchedEntry.getLevel(); }

    /** @return the search query that produced this match */
    public String getQuery() { return query; }

    /** @return the type of search that produced this result */
    public SearchType getSearchType() { return searchType; }

    /** @return short excerpt of the matched line (max 200 chars) */
    public String getMatchExcerpt() { return matchExcerpt; }

    /**
     * Returns the list of character ranges where the match
     * occurs within the raw log line. Used for text highlighting.
     *
     * @return unmodifiable list of HighlightRange, may be empty
     */
    public List<HighlightRange> getHighlightRanges() { return highlightRanges; }

    /** @return 1-based rank of this result in the full result set */
    public int getResultRank() { return resultRank; }

    /** @return time taken to find this match, in nanoseconds */
    public long getMatchTimeNanos() { return matchTimeNanos; }

    /** @return true if this result has highlight ranges for UI rendering */
    public boolean hasHighlights() { return !highlightRanges.isEmpty(); }

    // =========================================================
    // toString / equals / hashCode
    // =========================================================

    @Override
    public String toString() {
        return "SearchResult{" +
                "rank=" + resultRank +
                ", type=" + searchType.getDisplayName() +
                ", line=" + getLineNumber() +
                ", query='" + query + '\'' +
                ", excerpt='" + matchExcerpt + '\'' +
                '}';
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof SearchResult other)) return false;
        return Objects.equals(matchedEntry, other.matchedEntry)
                && searchType == other.searchType
                && Objects.equals(query, other.query);
    }

    @Override
    public int hashCode() {
        return Objects.hash(matchedEntry, searchType, query);
    }

    // =========================================================
    // BUILDER
    // =========================================================

    /** Fluent builder for {@link SearchResult}. */
    public static final class Builder {

        private LogEntry            matchedEntry    = null;
        private String              query           = null;
        private SearchType          searchType      = SearchType.KEYWORD;
        private String              matchExcerpt    = null;
        private List<HighlightRange> highlightRanges = null;
        private int                 resultRank      = 0;
        private long                matchTimeNanos  = 0L;

        public Builder matchedEntry(LogEntry entry) {
            this.matchedEntry = entry; return this;
        }

        public Builder query(String query) {
            this.query = query; return this;
        }

        public Builder searchType(SearchType type) {
            this.searchType = type; return this;
        }

        public Builder matchExcerpt(String excerpt) {
            this.matchExcerpt = excerpt; return this;
        }

        public Builder highlightRanges(List<HighlightRange> ranges) {
            this.highlightRanges = ranges; return this;
        }

        public Builder resultRank(int rank) {
            this.resultRank = rank; return this;
        }

        public Builder matchTimeNanos(long nanos) {
            this.matchTimeNanos = nanos; return this;
        }

        /** @return new immutable SearchResult */
        public SearchResult build() {
            return new SearchResult(this);
        }
    }
}
