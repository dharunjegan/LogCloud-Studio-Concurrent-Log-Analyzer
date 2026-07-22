package com.omnilog.model;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * ============================================================
 * FILE         : StatisticsReport.java
 * PACKAGE      : com.omnilog.model
 * LOCATION     : src/main/java/com/omnilog/model/
 * LAYER        : Domain Model Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Immutable snapshot of all aggregated statistics produced by
 *   StatisticsCollector after the full file analysis pipeline
 *   completes. This is the "final report" object passed from
 *   the engine layer to the controller and view layers.
 *
 *   Contains:
 *     - Line-level counts (total, parsed, unparseable)
 *     - Log-level distribution (INFO count, WARN count, etc.)
 *     - Top N error-producing modules (class names)
 *     - Top N most frequent IP addresses
 *     - Hourly distribution of log events (timeline data)
 *     - File-level metadata reference
 *     - Analysis timing information
 *
 *   Used by:
 *     - DashboardController → DashboardView (stats cards)
 *     - ChartsView → JFreeChart data source
 *     - All Exporters → report headers
 *     - BenchmarkController → performance summary
 *
 * DESIGN PATTERN:
 *   Value Object + Builder Pattern.
 *   StatisticsCollector builds this via Builder after all
 *   Consumer threads complete their work and results are merged.
 *
 * IMMUTABILITY:
 *   All Map fields are wrapped in Collections.unmodifiableMap().
 *   No defensive copies of maps are needed at access time —
 *   the single wrapping at construction is sufficient.
 *
 * THREAD SAFETY:
 *   ✅ Fully immutable — safe to pass between threads with no
 *   synchronization. The StatisticsCollector uses AtomicLong
 *   and ConcurrentHashMap internally; this report is produced
 *   only ONCE, after all threads have completed.
 *
 * TIME COMPLEXITY  : O(1) all getters
 * SPACE COMPLEXITY : O(k) where k = map sizes (bounded by top-N limits)
 * ============================================================
 */
public final class StatisticsReport {

    // =========================================================
    // LINE COUNTS
    // =========================================================

    /** Total number of lines in the file (including blank lines). */
    private final long totalLines;

    /** Number of lines successfully parsed into LogEntry objects. */
    private final long parsedLines;

    /**
     * Number of lines that could not be parsed by any parser.
     * These lines are counted but not included in level distributions.
     * High unparseable count may indicate wrong format was selected.
     */
    private final long unparseableLines;

    /** Number of blank or whitespace-only lines skipped. */
    private final long blankLines;

    // =========================================================
    // LOG LEVEL DISTRIBUTION
    // =========================================================

    /** Count of lines parsed with level TRACE. */
    private final long traceCount;

    /** Count of lines parsed with level DEBUG. */
    private final long debugCount;

    /** Count of lines parsed with level INFO. */
    private final long infoCount;

    /** Count of lines parsed with level WARN. */
    private final long warnCount;

    /** Count of lines parsed with level ERROR. */
    private final long errorCount;

    /** Count of lines parsed with level FATAL. */
    private final long fatalCount;

    /** Count of lines where level was UNKNOWN / unparseable. */
    private final long unknownLevelCount;

    // =========================================================
    // DISTRIBUTION MAPS
    // =========================================================

    /**
     * Top module/class names by error frequency.
     * Key: class name (e.g., "com.company.service.UserService")
     * Value: error count for that class
     * Sorted by value descending. Top 20 entries maximum.
     */
    private final Map<String, Long> topErrorModules;

    /**
     * Top IP addresses by request frequency (for Apache logs).
     * Key: IP address string (e.g., "192.168.1.100")
     * Value: hit count from that IP
     * Sorted by value descending. Top 20 entries maximum.
     */
    private final Map<String, Long> topIpAddresses;

    /**
     * Hourly log event distribution for timeline chart.
     * Key: "yyyy-MM-dd HH" (e.g., "2024-01-15 10")
     * Value: total event count in that hour
     * Used by ChartsView to build the timeline/area chart.
     */
    private final Map<String, Long> hourlyDistribution;

    /**
     * Log level counts by hour for stacked timeline chart.
     * Key: "yyyy-MM-dd HH|LEVEL" (e.g., "2024-01-15 10|ERROR")
     * Value: count of that level in that hour
     */
    private final Map<String, Long> hourlyLevelDistribution;

    /**
     * HTTP status code distribution (Apache logs only).
     * Key: status code string (e.g., "200", "404", "500")
     * Value: count of responses with that status code
     */
    private final Map<String, Long> httpStatusDistribution;

    // =========================================================
    // TIMING
    // =========================================================

    /** Wall-clock time when analysis started. */
    private final LocalDateTime analysisStartTime;

    /** Wall-clock time when analysis completed. */
    private final LocalDateTime analysisEndTime;

    /** Total elapsed analysis time in milliseconds. */
    private final long elapsedMs;

    /** Processed bytes per second (throughput). */
    private final double throughputBytesPerSecond;

    /** Parsed lines per second (throughput). */
    private final double throughputLinesPerSecond;

    // =========================================================
    // FILE REFERENCE
    // =========================================================

    /** Reference to the source file's metadata. */
    private final FileMetadata fileMetadata;

    // =========================================================
    // CONSTRUCTOR (Builder only)
    // =========================================================

    private StatisticsReport(Builder builder) {
        this.totalLines               = builder.totalLines;
        this.parsedLines              = builder.parsedLines;
        this.unparseableLines         = builder.unparseableLines;
        this.blankLines               = builder.blankLines;
        this.traceCount               = builder.traceCount;
        this.debugCount               = builder.debugCount;
        this.infoCount                = builder.infoCount;
        this.warnCount                = builder.warnCount;
        this.errorCount               = builder.errorCount;
        this.fatalCount               = builder.fatalCount;
        this.unknownLevelCount        = builder.unknownLevelCount;
        this.topErrorModules          = immutable(builder.topErrorModules);
        this.topIpAddresses           = immutable(builder.topIpAddresses);
        this.hourlyDistribution       = immutable(builder.hourlyDistribution);
        this.hourlyLevelDistribution  = immutable(builder.hourlyLevelDistribution);
        this.httpStatusDistribution   = immutable(builder.httpStatusDistribution);
        this.analysisStartTime        = builder.analysisStartTime;
        this.analysisEndTime          = builder.analysisEndTime;
        this.elapsedMs                = builder.elapsedMs;
        this.throughputBytesPerSecond = builder.throughputBytesPerSecond;
        this.throughputLinesPerSecond = builder.throughputLinesPerSecond;
        this.fileMetadata             = builder.fileMetadata;
    }

    private static <K, V> Map<K, V> immutable(Map<K, V> map) {
        return map != null ? Collections.unmodifiableMap(map) : Collections.emptyMap();
    }

    // =========================================================
    // COMPUTED GETTERS
    // =========================================================

    /** @return total line count */
    public long getTotalLines() { return totalLines; }

    /** @return successfully parsed line count */
    public long getParsedLines() { return parsedLines; }

    /** @return number of lines that failed to parse */
    public long getUnparseableLines() { return unparseableLines; }

    /** @return number of blank/empty lines */
    public long getBlankLines() { return blankLines; }

    /** @return TRACE level count */
    public long getTraceCount() { return traceCount; }

    /** @return DEBUG level count */
    public long getDebugCount() { return debugCount; }

    /** @return INFO level count */
    public long getInfoCount() { return infoCount; }

    /** @return WARN level count */
    public long getWarnCount() { return warnCount; }

    /** @return ERROR level count */
    public long getErrorCount() { return errorCount; }

    /** @return FATAL level count */
    public long getFatalCount() { return fatalCount; }

    /** @return UNKNOWN level count */
    public long getUnknownLevelCount() { return unknownLevelCount; }

    /**
     * Returns the count for a specific log level.
     * Convenience method for chart building code.
     *
     * @param level the log level to get count for
     * @return count of lines at the specified level
     */
    public long getCountForLevel(LogLevel level) {
        return switch (level) {
            case TRACE   -> traceCount;
            case DEBUG   -> debugCount;
            case INFO    -> infoCount;
            case WARN    -> warnCount;
            case ERROR   -> errorCount;
            case FATAL   -> fatalCount;
            case UNKNOWN -> unknownLevelCount;
        };
    }

    /**
     * Returns the error rate as a percentage.
     * (errorCount + fatalCount) / parsedLines * 100
     *
     * @return error rate 0.0–100.0, or 0.0 if no parsed lines
     */
    public double getErrorRatePercent() {
        if (parsedLines == 0) return 0.0;
        return ((errorCount + fatalCount) * 100.0) / parsedLines;
    }

    /**
     * Returns the parse success rate as a percentage.
     *
     * @return success rate 0.0–100.0
     */
    public double getParseSuccessRatePercent() {
        if (totalLines == 0) return 0.0;
        return (parsedLines * 100.0) / totalLines;
    }

    /** @return top error-producing modules map (unmodifiable) */
    public Map<String, Long> getTopErrorModules() { return topErrorModules; }

    /** @return top IP addresses by frequency map (unmodifiable) */
    public Map<String, Long> getTopIpAddresses() { return topIpAddresses; }

    /** @return hourly event distribution map (unmodifiable) */
    public Map<String, Long> getHourlyDistribution() { return hourlyDistribution; }

    /** @return hourly per-level distribution map (unmodifiable) */
    public Map<String, Long> getHourlyLevelDistribution() { return hourlyLevelDistribution; }

    /** @return HTTP status code distribution (unmodifiable) */
    public Map<String, Long> getHttpStatusDistribution() { return httpStatusDistribution; }

    /** @return analysis start time */
    public LocalDateTime getAnalysisStartTime() { return analysisStartTime; }

    /** @return analysis end time */
    public LocalDateTime getAnalysisEndTime() { return analysisEndTime; }

    /** @return elapsed analysis time in milliseconds */
    public long getElapsedMs() { return elapsedMs; }

    /** @return throughput in bytes/second */
    public double getThroughputBytesPerSecond() { return throughputBytesPerSecond; }

    /** @return throughput in lines/second */
    public double getThroughputLinesPerSecond() { return throughputLinesPerSecond; }

    /** @return source file metadata */
    public FileMetadata getFileMetadata() { return fileMetadata; }

    /** @return throughput in MB/second (convenience) */
    public double getThroughputMbPerSecond() {
        return throughputBytesPerSecond / (1024.0 * 1024.0);
    }

    /** @return total problematic lines (WARN + ERROR + FATAL) */
    public long getTotalProblematicLines() {
        return warnCount + errorCount + fatalCount;
    }

    // =========================================================
    // toString
    // =========================================================

    @Override
    public String toString() {
        return String.format(
                "StatisticsReport{totalLines=%d, parsed=%d, errors=%d, fatal=%d, " +
                "elapsedMs=%d, throughput=%.1f lines/sec, errorRate=%.2f%%}",
                totalLines, parsedLines, errorCount, fatalCount,
                elapsedMs, throughputLinesPerSecond, getErrorRatePercent());
    }

    // =========================================================
    // BUILDER
    // =========================================================

    /** Fluent builder for {@link StatisticsReport}. */
    public static final class Builder {

        private long totalLines               = 0L;
        private long parsedLines              = 0L;
        private long unparseableLines         = 0L;
        private long blankLines               = 0L;
        private long traceCount               = 0L;
        private long debugCount               = 0L;
        private long infoCount                = 0L;
        private long warnCount                = 0L;
        private long errorCount               = 0L;
        private long fatalCount               = 0L;
        private long unknownLevelCount        = 0L;
        private Map<String, Long> topErrorModules         = Collections.emptyMap();
        private Map<String, Long> topIpAddresses          = Collections.emptyMap();
        private Map<String, Long> hourlyDistribution      = Collections.emptyMap();
        private Map<String, Long> hourlyLevelDistribution = Collections.emptyMap();
        private Map<String, Long> httpStatusDistribution  = Collections.emptyMap();
        private LocalDateTime analysisStartTime           = null;
        private LocalDateTime analysisEndTime             = null;
        private long elapsedMs                            = 0L;
        private double throughputBytesPerSecond           = 0.0;
        private double throughputLinesPerSecond           = 0.0;
        private FileMetadata fileMetadata                 = null;

        public Builder totalLines(long v)              { this.totalLines = v; return this; }
        public Builder parsedLines(long v)             { this.parsedLines = v; return this; }
        public Builder unparseableLines(long v)        { this.unparseableLines = v; return this; }
        public Builder blankLines(long v)              { this.blankLines = v; return this; }
        public Builder traceCount(long v)              { this.traceCount = v; return this; }
        public Builder debugCount(long v)              { this.debugCount = v; return this; }
        public Builder infoCount(long v)               { this.infoCount = v; return this; }
        public Builder warnCount(long v)               { this.warnCount = v; return this; }
        public Builder errorCount(long v)              { this.errorCount = v; return this; }
        public Builder fatalCount(long v)              { this.fatalCount = v; return this; }
        public Builder unknownLevelCount(long v)       { this.unknownLevelCount = v; return this; }
        public Builder topErrorModules(Map<String, Long> m)        { this.topErrorModules = m; return this; }
        public Builder topIpAddresses(Map<String, Long> m)         { this.topIpAddresses = m; return this; }
        public Builder hourlyDistribution(Map<String, Long> m)     { this.hourlyDistribution = m; return this; }
        public Builder hourlyLevelDistribution(Map<String, Long> m){ this.hourlyLevelDistribution = m; return this; }
        public Builder httpStatusDistribution(Map<String, Long> m) { this.httpStatusDistribution = m; return this; }
        public Builder analysisStartTime(LocalDateTime t)           { this.analysisStartTime = t; return this; }
        public Builder analysisEndTime(LocalDateTime t)             { this.analysisEndTime = t; return this; }
        public Builder elapsedMs(long v)               { this.elapsedMs = v; return this; }
        public Builder throughputBytesPerSecond(double v){ this.throughputBytesPerSecond = v; return this; }
        public Builder throughputLinesPerSecond(double v){ this.throughputLinesPerSecond = v; return this; }
        public Builder fileMetadata(FileMetadata fm)   { this.fileMetadata = fm; return this; }

        /** Builds and returns the immutable {@link StatisticsReport}. */
        public StatisticsReport build() {
            return new StatisticsReport(this);
        }
    }
}
