package com.omnilog.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * ============================================================
 * FILE         : LogEntry.java
 * PACKAGE      : com.omnilog.model
 * LOCATION     : src/main/java/com/omnilog/model/
 * LAYER        : Domain Model Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Immutable domain object representing a single parsed log line.
 *   This is the central data carrier of the entire OmniLog pipeline.
 *   Every log line read from disk is ultimately converted into a
 *   LogEntry by a LogParser implementation, then:
 *     - Counted by StatisticsCollector
 *     - Displayed in DashboardView's TableView
 *     - Matched by SearchEngine implementations
 *     - Written by Exporter implementations
 *
 * IMMUTABILITY STRATEGY:
 *   LogEntry is fully immutable after construction:
 *     - All fields are private and final
 *     - No setters exist
 *     - The 'metadata' map is wrapped in Collections.unmodifiableMap()
 *     - LocalDateTime is already immutable (java.time)
 *     - Constructed exclusively via the nested Builder
 *   This makes LogEntry inherently thread-safe — Consumer threads
 *   can share LogEntry references across threads with zero locking.
 *
 * DESIGN PATTERN:
 *   Builder Pattern — LogEntry.Builder provides a fluent, readable
 *   construction API. Required because:
 *     1. The class has 8+ fields — constructor would be unreadable
 *     2. Several fields are optional (threadName, logger, metadata)
 *     3. Construction validation (null checks, defaults) lives in
 *        one place — the Builder.build() method
 *
 * SOLID PRINCIPLES APPLIED:
 *   Single Responsibility — pure data carrier, no parsing logic
 *   Open/Closed — new optional fields can be added to Builder
 *                 without breaking existing code
 *
 * INTEGRATION:
 *   - Created by: GenericLogParser, ApacheLogParser, Log4jLogParser
 *   - Consumed by: StatisticsCollector, SearchEngine impls, Exporters
 *   - Displayed by: DashboardView (TableView<LogEntry>)
 *
 * TIME COMPLEXITY  : O(1) all operations
 * SPACE COMPLEXITY : O(m) where m = metadata map size (usually 0–5)
 *
 * THREAD SAFETY:
 *   ✅ Fully thread-safe — immutable after construction.
 *   Multiple Consumer threads can read the same LogEntry
 *   concurrently without synchronization.
 *
 * MEMORY CONSIDERATIONS:
 *   Each LogEntry holds:
 *     - 1 long   (lineNumber)       = 8 bytes
 *     - 1 long   (byteOffset)       = 8 bytes
 *     - 1 ref    (timestamp)        ~ 48 bytes (LocalDateTime)
 *     - 1 ref    (level)            = object ref (enum singleton)
 *     - 3 Strings (thread, logger, message) = variable
 *     - 1 String (rawLine)          = variable
 *     - 1 Map    (metadata)         = variable (usually empty)
 *   At 1M entries in memory, expect ~200–500 MB.
 *   However: the pipeline STREAMS entries — we never hold all
 *   LogEntry objects simultaneously. StatisticsCollector processes
 *   and discards each entry after counting it.
 *
 * COMMON MISTAKES AVOIDED:
 *   1. Using null for optional fields → use Optional<> getters
 *   2. Mutable metadata map → wrapped in unmodifiableMap
 *   3. equals/hashCode based on mutable state → based on
 *      lineNumber + byteOffset (stable identifiers)
 * ============================================================
 */
public final class LogEntry {

    // =========================================================
    // FIELDS — all final, all private
    // =========================================================

    /**
     * 1-based line number in the source log file.
     * Used for UI display and for locating the entry in the file
     * when the user double-clicks to open context.
     */
    private final long lineNumber;

    /**
     * Byte offset from the start of the file where this log line begins.
     * Used by the Memory Engine to seek directly to this entry without
     * re-scanning the file from the beginning.
     * Critical for "Jump to line" functionality in DashboardView.
     */
    private final long byteOffset;

    /**
     * Parsed timestamp of the log event.
     * Null-safe: parsers set this to null if timestamp extraction fails.
     * The Optional<LocalDateTime> getter wraps this safely.
     */
    private final LocalDateTime timestamp;

    /**
     * Log severity level — strongly typed via LogLevel enum.
     * Never null: parsers default to LogLevel.UNKNOWN if level
     * cannot be determined.
     */
    private final LogLevel level;

    /**
     * Thread name that produced this log line (if present).
     * E.g., "[main]", "[http-nio-8080-exec-1]" in Log4j format.
     * Optional: null if the format does not include thread names.
     */
    private final String threadName;

    /**
     * Logger name / class name that produced this log line.
     * E.g., "com.company.service.UserService" in Log4j format.
     * Used by ModuleSearch to filter by package/class.
     * Optional: null if format does not include logger name.
     */
    private final String loggerName;

    /**
     * The actual log message content — the human-readable part
     * of the log line after the level/timestamp prefix.
     * Never null: defaults to empty string if unparseable.
     */
    private final String message;

    /**
     * The complete, original raw log line as read from the file.
     * Preserved for:
     *   - "View raw" feature in the UI
     *   - Export of unmodified lines
     *   - Regex search that operates on the full line
     */
    private final String rawLine;

    /**
     * Optional extra fields parsed from structured log formats.
     * E.g., Apache log: {"statusCode": "200", "responseSize": "1234",
     *                     "clientIp": "192.168.1.1", "method": "GET"}
     * Always an unmodifiable map — never null (may be empty).
     */
    private final Map<String, String> metadata;

    // =========================================================
    // CONSTANTS
    // =========================================================

    /** Shared formatter for timestamp display in UI and exports. */
    public static final DateTimeFormatter DISPLAY_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /** Shared formatter for ISO-8601 output in JSON/CSV exports. */
    public static final DateTimeFormatter ISO_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    // =========================================================
    // CONSTRUCTOR — private, only Builder can call this
    // =========================================================

    private LogEntry(Builder builder) {
        this.lineNumber  = builder.lineNumber;
        this.byteOffset  = builder.byteOffset;
        this.timestamp   = builder.timestamp;
        this.level       = builder.level != null ? builder.level : LogLevel.UNKNOWN;
        this.threadName  = builder.threadName;
        this.loggerName  = builder.loggerName;
        this.message     = builder.message != null ? builder.message : "";
        this.rawLine     = builder.rawLine != null ? builder.rawLine : "";
        this.metadata    = builder.metadata != null
                ? Collections.unmodifiableMap(builder.metadata)
                : Collections.emptyMap();
    }

    // =========================================================
    // GETTERS
    // =========================================================

    /**
     * Returns the 1-based line number of this entry in the source file.
     *
     * @return line number ≥ 1
     */
    public long getLineNumber() {
        return lineNumber;
    }

    /**
     * Returns the byte offset from the start of the file.
     * Used by ChunkReader to locate this entry directly via seek.
     *
     * @return byte offset ≥ 0
     */
    public long getByteOffset() {
        return byteOffset;
    }

    /**
     * Returns the parsed timestamp as an Optional.
     * Empty if the parser could not extract a valid timestamp.
     *
     * @return Optional containing the timestamp, or empty
     */
    public Optional<LocalDateTime> getTimestamp() {
        return Optional.ofNullable(timestamp);
    }

    /**
     * Returns the raw LocalDateTime — may be null.
     * Prefer {@link #getTimestamp()} for safe access.
     * Direct access provided for Jackson serialization and
     * comparators that handle null explicitly.
     *
     * @return timestamp or null
     */
    public LocalDateTime getTimestampRaw() {
        return timestamp;
    }

    /**
     * Returns the log severity level.
     * Never null — defaults to {@link LogLevel#UNKNOWN}.
     *
     * @return the log level enum constant
     */
    public LogLevel getLevel() {
        return level;
    }

    /**
     * Returns the thread name as an Optional.
     * Empty if this log format does not include thread information.
     *
     * @return Optional thread name
     */
    public Optional<String> getThreadName() {
        return Optional.ofNullable(threadName);
    }

    /**
     * Returns the logger/class name as an Optional.
     * Empty if this log format does not include logger name.
     * Used by ModuleSearch for package/class filtering.
     *
     * @return Optional logger name
     */
    public Optional<String> getLoggerName() {
        return Optional.ofNullable(loggerName);
    }

    /**
     * Returns the log message content.
     * Never null — defaults to empty string.
     *
     * @return the message text
     */
    public String getMessage() {
        return message;
    }

    /**
     * Returns the complete raw log line as it appeared in the file.
     * Never null — defaults to empty string.
     * Used by full-line regex search and "view raw" feature.
     *
     * @return the raw log line
     */
    public String getRawLine() {
        return rawLine;
    }

    /**
     * Returns an unmodifiable view of the extra metadata map.
     * Never null — may be empty if no extra fields were parsed.
     *
     * @return unmodifiable metadata map (key=field name, value=field value)
     */
    public Map<String, String> getMetadata() {
        return metadata;
    }

    /**
     * Returns a specific metadata value by key, as an Optional.
     * Convenience method for accessing parsed structured fields.
     *
     * @param key the metadata field name (e.g., "statusCode", "clientIp")
     * @return Optional value for the key
     */
    public Optional<String> getMetadataValue(String key) {
        return Optional.ofNullable(metadata.get(key));
    }

    // =========================================================
    // DISPLAY HELPERS
    // =========================================================

    /**
     * Returns the timestamp formatted for UI table display.
     * Format: "yyyy-MM-dd HH:mm:ss.SSS"
     *
     * @return formatted timestamp string, or "—" if null
     */
    public String getFormattedTimestamp() {
        return timestamp != null
                ? timestamp.format(DISPLAY_FORMATTER)
                : "—";
    }

    /**
     * Returns the timestamp formatted for ISO-8601 export.
     * Format: "yyyy-MM-dd'T'HH:mm:ss"
     *
     * @return ISO timestamp string, or empty string if null
     */
    public String getIsoTimestamp() {
        return timestamp != null
                ? timestamp.format(ISO_FORMATTER)
                : "";
    }

    // =========================================================
    // equals / hashCode / toString
    //
    // Equality based on (lineNumber, byteOffset) — the two
    // values that uniquely identify a position in a log file.
    // We do NOT include message/timestamp because:
    //   a) Two different files could have identical messages
    //   b) lineNumber+offset is the natural primary key
    // =========================================================

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof LogEntry other)) return false;
        return lineNumber == other.lineNumber
                && byteOffset == other.byteOffset;
    }

    @Override
    public int hashCode() {
        return Objects.hash(lineNumber, byteOffset);
    }

    @Override
    public String toString() {
        return "LogEntry{" +
                "line=" + lineNumber +
                ", offset=" + byteOffset +
                ", level=" + level +
                ", timestamp=" + getFormattedTimestamp() +
                ", message='" + (message.length() > 80
                        ? message.substring(0, 80) + "..."
                        : message) + '\'' +
                '}';
    }

    // =========================================================
    // BUILDER
    //
    // Fluent Builder pattern for constructing immutable LogEntry.
    //
    // Usage example:
    //   LogEntry entry = new LogEntry.Builder()
    //       .lineNumber(42)
    //       .byteOffset(2048L)
    //       .level(LogLevel.ERROR)
    //       .timestamp(LocalDateTime.now())
    //       .message("Connection refused to 10.0.0.1:5432")
    //       .rawLine("2024-01-15 10:30:00 ERROR Connection refused...")
    //       .build();
    // =========================================================

    /**
     * Fluent builder for constructing immutable {@link LogEntry} instances.
     *
     * <p>All fields are optional except that calling {@link #build()}
     * will apply safe defaults:
     * <ul>
     *   <li>{@code level} defaults to {@link LogLevel#UNKNOWN}</li>
     *   <li>{@code message} defaults to {@code ""}</li>
     *   <li>{@code rawLine} defaults to {@code ""}</li>
     *   <li>{@code metadata} defaults to an empty unmodifiable map</li>
     * </ul>
     */
    public static final class Builder {

        private long lineNumber;
        private long byteOffset;
        private LocalDateTime timestamp;
        private LogLevel level;
        private String threadName;
        private String loggerName;
        private String message;
        private String rawLine;
        private Map<String, String> metadata;

        /** Creates a new Builder with all fields at their default values. */
        public Builder() {}

        /**
         * Sets the 1-based line number.
         *
         * @param lineNumber line number ≥ 1
         * @return this builder for chaining
         */
        public Builder lineNumber(long lineNumber) {
            this.lineNumber = lineNumber;
            return this;
        }

        /**
         * Sets the byte offset from the start of the file.
         *
         * @param byteOffset byte offset ≥ 0
         * @return this builder for chaining
         */
        public Builder byteOffset(long byteOffset) {
            this.byteOffset = byteOffset;
            return this;
        }

        /**
         * Sets the parsed timestamp. May be null if not parseable.
         *
         * @param timestamp the log event timestamp, or null
         * @return this builder for chaining
         */
        public Builder timestamp(LocalDateTime timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        /**
         * Sets the log severity level.
         *
         * @param level the log level; null will be converted to UNKNOWN
         * @return this builder for chaining
         */
        public Builder level(LogLevel level) {
            this.level = level;
            return this;
        }

        /**
         * Sets the thread name (optional).
         *
         * @param threadName the thread name, or null if not available
         * @return this builder for chaining
         */
        public Builder threadName(String threadName) {
            this.threadName = threadName;
            return this;
        }

        /**
         * Sets the logger/class name (optional).
         *
         * @param loggerName the fully qualified class name, or null
         * @return this builder for chaining
         */
        public Builder loggerName(String loggerName) {
            this.loggerName = loggerName;
            return this;
        }

        /**
         * Sets the log message content.
         *
         * @param message the human-readable log message
         * @return this builder for chaining
         */
        public Builder message(String message) {
            this.message = message;
            return this;
        }

        /**
         * Sets the complete raw log line as read from disk.
         *
         * @param rawLine the original, unmodified log line
         * @return this builder for chaining
         */
        public Builder rawLine(String rawLine) {
            this.rawLine = rawLine;
            return this;
        }

        /**
         * Sets the optional metadata map for structured log formats.
         * The map will be wrapped in an unmodifiable view on build().
         *
         * @param metadata key-value pairs of extra parsed fields
         * @return this builder for chaining
         */
        public Builder metadata(Map<String, String> metadata) {
            this.metadata = metadata;
            return this;
        }

        /**
         * Builds and returns an immutable {@link LogEntry}.
         * Applies all default values for null/unset fields.
         *
         * @return a new, fully immutable LogEntry instance
         */
        public LogEntry build() {
            return new LogEntry(this);
        }
    }
}
