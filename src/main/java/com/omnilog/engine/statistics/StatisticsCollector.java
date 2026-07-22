package com.omnilog.engine.statistics;

import com.omnilog.config.Constants;
import com.omnilog.model.FileMetadata;
import com.omnilog.model.LogEntry;
import com.omnilog.model.LogLevel;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import org.slf4j.Logger;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * ============================================================
 * FILE         : StatisticsCollector.java
 * PACKAGE      : com.omnilog.engine.statistics
 * LOCATION     : src/main/java/com/omnilog/engine/statistics/
 * LAYER        : Statistics Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Thread-safe accumulator for log statistics during the analysis
 *   pipeline. Receives LogEntry objects from all Consumer threads
 *   concurrently and maintains aggregated counts and distributions.
 *
 *   STATISTICS COLLECTED:
 *   - Total lines (parsed + blank + unparseable)
 *   - Per-level counts (DEBUG, INFO, WARN, ERROR, FATAL, UNKNOWN)
 *   - Per-module error counts (top-N error-producing class names)
 *   - Hourly log entry distribution (for time-series chart)
 *   - First and last timestamp seen
 *   - Error rate = errorLines / totalLines
 *   - Total parse failures
 *
 * THREAD-SAFETY APPROACH:
 *
 *   LEVEL COUNTERS: LongAdder
 *   LongAdder is optimized for high-contention scenarios (many threads
 *   incrementing the same counter). It maintains per-CPU-stripe counts
 *   internally and sums them on sum(). Significantly faster than
 *   AtomicLong.incrementAndGet() under contention.
 *
 *   MAPS: ConcurrentHashMap
 *   compute() and merge() operations on ConcurrentHashMap are atomic
 *   at the key level (bucket-level locking). N threads updating N
 *   different keys have NO contention. This is ideal for the
 *   per-module and per-hour maps.
 *
 *   FIRST/LAST TIMESTAMP: AtomicLong (epoch milliseconds)
 *   Long comparisons and updates are done via compareAndSet()
 *   loops to maintain the minimum (first) and maximum (last) timestamps.
 *
 * DESIGN PATTERN:
 *   Collector (like Java Stream Collector).
 *   accept(LogEntry) is the "accumulator" function.
 *   buildReport() is the "finisher" function.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — collects statistics only.
 *   Open/Closed — new stat types added without touching Consumer.
 * ============================================================
 */
public class StatisticsCollector {

    private static final Logger log = LoggerUtil.getLogger(StatisticsCollector.class);

    // =========================================================
    // LINE COUNTERS (LongAdder — optimized for high contention)
    // =========================================================

    /** Total log lines seen (parsed + blank + unparseable). */
    private final LongAdder totalLines        = new LongAdder();

    /** Successfully parsed lines. */
    private final LongAdder parsedLines       = new LongAdder();

    /** Blank (whitespace-only) lines. */
    private final LongAdder blankLines        = new LongAdder();

    /** Lines the parser could not parse (null result from parseLine()). */
    private final LongAdder unparseableLines  = new LongAdder();

    // =========================================================
    // PER-LEVEL COUNTERS (LongAdder per level)
    // =========================================================

    private final LongAdder traceCount   = new LongAdder();
    private final LongAdder debugCount   = new LongAdder();
    private final LongAdder infoCount    = new LongAdder();
    private final LongAdder warnCount    = new LongAdder();
    private final LongAdder errorCount   = new LongAdder();
    private final LongAdder fatalCount   = new LongAdder();
    private final LongAdder unknownCount = new LongAdder();

    // =========================================================
    // MAPS (ConcurrentHashMap — lock-free per-key operations)
    // =========================================================

    /**
     * Per-module error count.
     * Key: logger name (e.g., "com.example.Service")
     * Value: count of ERROR/FATAL lines from that module.
     * Bounded by Constants.Statistics.MAX_ERROR_MODULES.
     */
    private final ConcurrentHashMap<String, LongAdder> errorsByModule =
            new ConcurrentHashMap<>(256);

    /**
     * Hourly distribution of log events.
     * Key: hourly bucket string (e.g., "2024-01-15 10")
     * Value: total line count in that hour.
     */
    private final ConcurrentHashMap<String, LongAdder> hourlyDistribution =
            new ConcurrentHashMap<>(8760); // pre-size for 1 year

    /**
     * IP address access count (from Apache logs).
     * Key: IP address string.
     * Value: request count from that IP.
     * Bounded by Constants.Statistics.MAX_IP_ADDRESSES.
     */
    private final ConcurrentHashMap<String, LongAdder> ipAccessCount =
            new ConcurrentHashMap<>(256);

    // =========================================================
    // TIMESTAMP TRACKING
    // =========================================================

    /**
     * First (earliest) timestamp observed, stored as epoch milliseconds.
     * Long.MAX_VALUE = not yet observed.
     * Updated via compareAndSet() loop — thread-safe, lock-free.
     */
    private final AtomicLong firstTimestampEpoch = new AtomicLong(Long.MAX_VALUE);

    /**
     * Last (latest) timestamp observed, stored as epoch milliseconds.
     * Long.MIN_VALUE = not yet observed.
     * Updated via compareAndSet() loop — thread-safe, lock-free.
     */
    private final AtomicLong lastTimestampEpoch  = new AtomicLong(Long.MIN_VALUE);

    // =========================================================
    // ACCEPT (HOT PATH — called billions of times)
    // =========================================================

    /**
     * Accepts a parsed LogEntry and updates all statistics.
     *
     * <p>This is the HOTTEST path in the entire application.
     * On a 100 GB file with 10^9 lines, this method is called
     * 10^9 times. Every nanosecond of overhead matters.
     *
     * <p>Optimizations applied:
     * <ul>
     *   <li>LongAdder.increment() instead of AtomicLong.incrementAndGet()</li>
     *   <li>ConcurrentHashMap.merge() is a single atomic operation</li>
     *   <li>Null checks are the first guard — return immediately</li>
     *   <li>Module map is bounded — check size before updating</li>
     * </ul>
     *
     * @param entry the parsed log entry to accumulate
     */
    public void accept(LogEntry entry) {
        if (entry == null) return;

        totalLines.increment();
        parsedLines.increment();

        // Increment the per-level counter
        incrementLevelCounter(entry.getLevel());

        // Update timestamp bounds
        if (entry.getTimestampRaw() != null) {
            updateTimestampBounds(entry.getTimestampRaw());
            updateHourlyDistribution(entry.getTimestampRaw());
        }

        // Track error-producing modules (only for ERROR and FATAL)
        entry.getLoggerName().ifPresent(name -> {
            if ((entry.getLevel() == LogLevel.ERROR || entry.getLevel() == LogLevel.FATAL) && !name.isBlank()) {
                updateModuleErrors(name);
            }
            if (looksLikeIp(name)) {
                updateIpCount(name);
            }
        });
    }

    // =========================================================
    // BLANK / UNPARSEABLE LINE COUNTING
    // =========================================================

    /**
     * Counts a blank line (whitespace only).
     * Called by Consumer when ChunkReader returns a blank LineRecord.
     */
    public void countBlankLine() {
        totalLines.increment();
        blankLines.increment();
    }

    /**
     * Counts an unparseable line (parser returned null).
     * Called by Consumer when parseLine() returns null.
     *
     * @param rawLine the raw line that could not be parsed
     */
    public void countUnparseable(String rawLine) {
        totalLines.increment();
        unparseableLines.increment();
        unknownCount.increment();
    }

    // =========================================================
    // PRIVATE HELPERS
    // =========================================================

    private void incrementLevelCounter(LogLevel level) {
        if (level == null) { unknownCount.increment(); return; }
        switch (level) {
            case TRACE   -> traceCount.increment();
            case DEBUG   -> debugCount.increment();
            case INFO    -> infoCount.increment();
            case WARN    -> warnCount.increment();
            case ERROR   -> errorCount.increment();
            case FATAL   -> fatalCount.increment();
            default      -> unknownCount.increment();
        }
    }

    private void updateTimestampBounds(LocalDateTime ts) {
        long epochMs = toEpochMs(ts);
        // CAS loop for minimum (firstTimestamp)
        long current;
        do {
            current = firstTimestampEpoch.get();
            if (epochMs >= current) break;
        } while (!firstTimestampEpoch.compareAndSet(current, epochMs));

        // CAS loop for maximum (lastTimestamp)
        do {
            current = lastTimestampEpoch.get();
            if (epochMs <= current) break;
        } while (!lastTimestampEpoch.compareAndSet(current, epochMs));
    }

    private void updateHourlyDistribution(LocalDateTime ts) {
        // Only accumulate up to MAX_HOURLY_BUCKETS distinct hours
        if (hourlyDistribution.size() >= Constants.Statistics.MAX_HOURLY_BUCKETS) return;
        String bucketKey = FormatUtils.formatHourlyBucket(ts);
        hourlyDistribution.computeIfAbsent(bucketKey, k -> new LongAdder()).increment();
    }

    private void updateModuleErrors(String moduleName) {
        // Bound the map size — don't track more than MAX_ERROR_MODULES
        if (errorsByModule.size() >= Constants.Statistics.MAX_ERROR_MODULES
                && !errorsByModule.containsKey(moduleName)) {
            return; // Module cap reached — ignore new modules
        }
        errorsByModule.computeIfAbsent(moduleName, k -> new LongAdder()).increment();
    }

    private void updateIpCount(String ip) {
        if (ipAccessCount.size() >= Constants.Statistics.MAX_IP_ADDRESSES
                && !ipAccessCount.containsKey(ip)) {
            return;
        }
        ipAccessCount.computeIfAbsent(ip, k -> new LongAdder()).increment();
    }

    /** Returns true if the string looks like an IPv4 address. */
    private static boolean looksLikeIp(String s) {
        // Fast heuristic: 7–15 chars, contains dots, no letters except digits/dots
        if (s.length() < 7 || s.length() > 15) return false;
        for (char c : s.toCharArray()) {
            if (!Character.isDigit(c) && c != '.') return false;
        }
        return s.contains(".");
    }

    /** Converts a LocalDateTime to epoch milliseconds. */
    private static long toEpochMs(LocalDateTime dt) {
        return dt.toEpochSecond(java.time.ZoneOffset.UTC) * 1000L;
    }

    /** Converts epoch milliseconds back to LocalDateTime. */
    private static LocalDateTime fromEpochMs(long epochMs) {
        return LocalDateTime.ofEpochSecond(epochMs / 1000L, 0, java.time.ZoneOffset.UTC);
    }

    // =========================================================
    // BUILD REPORT
    // =========================================================

    /**
     * Builds and returns the final {@link StatisticsReport} from
     * all accumulated statistics. Typically called once after all
     * Consumer threads have finished.
     *
     * <p>This method is NOT called from the hot path — performance
     * is not critical here.
     *
     * @param metadata    the file metadata (name, size, etc.)
     * @param elapsedMs   total analysis elapsed time in milliseconds
     * @param bytesRead   total bytes read from the file
     * @return the completed StatisticsReport
     */
    public StatisticsReport buildReport(FileMetadata metadata, long elapsedMs, long bytesRead) {
        long total     = totalLines.sum();
        long parsed    = parsedLines.sum();
        long blank     = blankLines.sum();
        long failed    = unparseableLines.sum();
        long errors    = errorCount.sum();
        long fatals    = fatalCount.sum();

        // Compute throughput
        double throughputLines = elapsedMs > 0
                ? (parsed * 1000.0) / elapsedMs : 0.0;
        double throughputBytes = elapsedMs > 0
                ? (bytesRead * 1000.0) / elapsedMs : 0.0;

        // Convert ConcurrentHashMap<String, LongAdder> to Map<String, Long>
        Map<String, Long> moduleErrors = convertToLongMap(errorsByModule);
        Map<String, Long> hourly       = convertToLongMap(hourlyDistribution);
        Map<String, Long> ipCounts     = convertToLongMap(ipAccessCount);

        // Timestamps
        LocalDateTime firstTs = firstTimestampEpoch.get() == Long.MAX_VALUE
                ? null : fromEpochMs(firstTimestampEpoch.get());
        LocalDateTime lastTs  = lastTimestampEpoch.get() == Long.MIN_VALUE
                ? null : fromEpochMs(lastTimestampEpoch.get());

        return new StatisticsReport.Builder()
                .fileMetadata(metadata)
                .totalLines(total)
                .parsedLines(parsed)
                .blankLines(blank)
                .unparseableLines(failed)
                .traceCount(traceCount.sum())
                .debugCount(debugCount.sum())
                .infoCount(infoCount.sum())
                .warnCount(warnCount.sum())
                .errorCount(errors)
                .fatalCount(fatals)
                .unknownLevelCount(unknownCount.sum())
                .analysisStartTime(firstTs)
                .analysisEndTime(lastTs)
                .topErrorModules(moduleErrors)
                .hourlyDistribution(hourly)
                .topIpAddresses(ipCounts)
                .elapsedMs(elapsedMs)
                .throughputLinesPerSecond(throughputLines)
                .throughputBytesPerSecond(throughputBytes)
                .build();
    }

    /**
     * Converts a ConcurrentHashMap<String, LongAdder> to a regular
     * Map<String, Long> for inclusion in the immutable StatisticsReport.
     */
    private static Map<String, Long> convertToLongMap(
            ConcurrentHashMap<String, LongAdder> source) {
        Map<String, Long> result = new java.util.HashMap<>(source.size());
        source.forEach((key, adder) -> result.put(key, adder.sum()));
        return java.util.Collections.unmodifiableMap(result);
    }

    // =========================================================
    // SNAPSHOT (for live progress monitoring)
    // =========================================================

    /**
     * Returns a snapshot of current counters without finalizing.
     * Used by PerformanceMonitor to update the live stats display
     * on the DashboardView while analysis is still running.
     *
     * @return current total lines seen
     */
    public long getSnapshotTotalLines() { return totalLines.sum(); }

    /** @return current error count snapshot */
    public long getSnapshotErrorCount() { return errorCount.sum(); }

    /** @return current warn count snapshot */
    public long getSnapshotWarnCount()  { return warnCount.sum(); }

    /** @return current parsed lines snapshot */
    public long getSnapshotParsedLines() { return parsedLines.sum(); }

    /** @return current unparseable lines snapshot */
    public long getSnapshotUnparseableLines() { return unparseableLines.sum(); }

    /** Resets all counters. Called between analysis runs. */
    public void reset() {
        totalLines.reset();
        parsedLines.reset();
        blankLines.reset();
        unparseableLines.reset();
        traceCount.reset(); debugCount.reset(); infoCount.reset();
        warnCount.reset(); errorCount.reset(); fatalCount.reset();
        unknownCount.reset();
        errorsByModule.clear();
        hourlyDistribution.clear();
        ipAccessCount.clear();
        firstTimestampEpoch.set(Long.MAX_VALUE);
        lastTimestampEpoch.set(Long.MIN_VALUE);
        log.info("StatisticsCollector reset to initial state.");
    }
}
