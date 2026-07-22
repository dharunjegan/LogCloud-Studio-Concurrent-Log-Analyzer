package com.omnilog.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * ============================================================
 * FILE         : BenchmarkResult.java
 * PACKAGE      : com.omnilog.model
 * LOCATION     : src/main/java/com/omnilog/model/
 * LAYER        : Domain Model Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Immutable value object capturing a single benchmark run's
 *   performance measurements. One BenchmarkResult is produced
 *   per "Benchmark Run" triggered by the user in the
 *   BenchmarkWindow UI.
 *
 *   A benchmark run includes:
 *     - File parsing throughput (lines/sec, MB/sec)
 *     - JVM heap usage (min, max, avg) during the run
 *     - CPU load percentage (min, max, avg)
 *     - Thread pool utilization
 *     - Per-phase timing breakdown:
 *         file-open, chunk-read, parse, stats-aggregate, total
 *     - GC event count and total GC pause time
 *     - BlockingQueue saturation metrics
 *
 *   BenchmarkController collects these values from
 *   PerformanceMonitor, MemoryMonitor, CpuMonitor, and
 *   StatisticsCollector, then builds a BenchmarkResult.
 *
 *   Used by:
 *     - BenchmarkWindow  → displays results in real-time table
 *     - ChartsView       → feeds JFreeChart line charts
 *     - BenchmarkController → stores history of runs
 *     - Exporters        → exports benchmark comparison report
 *
 * DESIGN PATTERN:
 *   Value Object + Builder Pattern
 *
 * THREAD SAFETY:
 *   ✅ Fully immutable after construction.
 *   The List<Long> snapshots are wrapped unmodifiable.
 * ============================================================
 */
public final class BenchmarkResult {

    // =========================================================
    // RUN IDENTITY
    // =========================================================

    /** Sequential run number (1, 2, 3...) within the session. */
    private final int runNumber;

    /** Label shown in the BenchmarkWindow table (e.g., "Run #1 — server.log"). */
    private final String runLabel;

    /** When this benchmark run started. */
    private final LocalDateTime runTime;

    /** The file that was benchmarked. */
    private final FileMetadata fileMetadata;

    // =========================================================
    // THROUGHPUT METRICS
    // =========================================================

    /** Total elapsed wall-clock time in milliseconds. */
    private final long totalElapsedMs;

    /** File I/O phase time (memory mapping + chunk reading) in ms. */
    private final long ioPhaseMs;

    /** Parse phase time (Consumer threads parsing chunks) in ms. */
    private final long parsePhaseMs;

    /** Statistics aggregation phase time in ms. */
    private final long statsPhaseMs;

    /** Throughput: log lines parsed per second. */
    private final double linesPerSecond;

    /** Throughput: file bytes processed per second. */
    private final double bytesPerSecond;

    /** Total lines processed in this run. */
    private final long totalLinesProcessed;

    /** Total bytes processed in this run. */
    private final long totalBytesProcessed;

    // =========================================================
    // MEMORY METRICS
    // =========================================================

    /** JVM heap used at the start of the run (bytes). */
    private final long heapUsedAtStartBytes;

    /** Peak JVM heap used during the run (bytes). */
    private final long peakHeapUsedBytes;

    /** JVM heap used at the end of the run (bytes). */
    private final long heapUsedAtEndBytes;

    /** Maximum JVM heap available (-Xmx) in bytes. */
    private final long maxHeapBytes;

    /**
     * Heap usage snapshots taken every 500ms during the run.
     * Used by BenchmarkWindow to draw a live heap line chart.
     * Values are in bytes.
     */
    private final List<Long> heapSnapshots;

    // =========================================================
    // CPU METRICS
    // =========================================================

    /** Average JVM process CPU load (0.0–1.0) during the run. */
    private final double avgCpuLoad;

    /** Peak JVM process CPU load (0.0–1.0) during the run. */
    private final double peakCpuLoad;

    /**
     * CPU load snapshots taken every 500ms during the run.
     * Values are in range 0.0–1.0.
     */
    private final List<Double> cpuSnapshots;

    // =========================================================
    // THREAD POOL METRICS
    // =========================================================

    /** Number of Producer threads used in this run. */
    private final int producerThreadCount;

    /** Number of Consumer threads used in this run. */
    private final int consumerThreadCount;

    /**
     * Peak BlockingQueue size observed during the run.
     * Max possible = queue capacity (200 by default).
     * High value indicates consumers were slower than producers.
     */
    private final int peakQueueSize;

    /**
     * Number of times producers blocked waiting for queue space.
     * Indicates backpressure — consumers couldn't keep up.
     */
    private final long producerBlockCount;

    // =========================================================
    // GC METRICS
    // =========================================================

    /** Total number of GC events during the run. */
    private final long gcEventCount;

    /** Total GC pause time in milliseconds during the run. */
    private final long gcPauseMs;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    private BenchmarkResult(Builder builder) {
        this.runNumber              = builder.runNumber;
        this.runLabel               = builder.runLabel != null ? builder.runLabel : "Run #" + builder.runNumber;
        this.runTime                = builder.runTime != null ? builder.runTime : LocalDateTime.now();
        this.fileMetadata           = builder.fileMetadata;
        this.totalElapsedMs         = builder.totalElapsedMs;
        this.ioPhaseMs              = builder.ioPhaseMs;
        this.parsePhaseMs           = builder.parsePhaseMs;
        this.statsPhaseMs           = builder.statsPhaseMs;
        this.linesPerSecond         = builder.linesPerSecond;
        this.bytesPerSecond         = builder.bytesPerSecond;
        this.totalLinesProcessed    = builder.totalLinesProcessed;
        this.totalBytesProcessed    = builder.totalBytesProcessed;
        this.heapUsedAtStartBytes   = builder.heapUsedAtStartBytes;
        this.peakHeapUsedBytes      = builder.peakHeapUsedBytes;
        this.heapUsedAtEndBytes     = builder.heapUsedAtEndBytes;
        this.maxHeapBytes           = builder.maxHeapBytes;
        this.heapSnapshots          = builder.heapSnapshots != null
                ? Collections.unmodifiableList(builder.heapSnapshots)
                : Collections.emptyList();
        this.avgCpuLoad             = builder.avgCpuLoad;
        this.peakCpuLoad            = builder.peakCpuLoad;
        this.cpuSnapshots           = builder.cpuSnapshots != null
                ? Collections.unmodifiableList(builder.cpuSnapshots)
                : Collections.emptyList();
        this.producerThreadCount    = builder.producerThreadCount;
        this.consumerThreadCount    = builder.consumerThreadCount;
        this.peakQueueSize          = builder.peakQueueSize;
        this.producerBlockCount     = builder.producerBlockCount;
        this.gcEventCount           = builder.gcEventCount;
        this.gcPauseMs              = builder.gcPauseMs;
    }

    // =========================================================
    // ACCESSORS
    // =========================================================

    public int getRunNumber()                   { return runNumber; }
    public String getRunLabel()                 { return runLabel; }
    public LocalDateTime getRunTime()           { return runTime; }
    public FileMetadata getFileMetadata()       { return fileMetadata; }
    public long getTotalElapsedMs()             { return totalElapsedMs; }
    public long getIoPhaseMs()                  { return ioPhaseMs; }
    public long getParsePhaseMs()               { return parsePhaseMs; }
    public long getStatsPhaseMs()               { return statsPhaseMs; }
    public double getLinesPerSecond()           { return linesPerSecond; }
    public double getBytesPerSecond()           { return bytesPerSecond; }
    public long getTotalLinesProcessed()        { return totalLinesProcessed; }
    public long getTotalBytesProcessed()        { return totalBytesProcessed; }
    public long getHeapUsedAtStartBytes()       { return heapUsedAtStartBytes; }
    public long getPeakHeapUsedBytes()          { return peakHeapUsedBytes; }
    public long getHeapUsedAtEndBytes()         { return heapUsedAtEndBytes; }
    public long getMaxHeapBytes()               { return maxHeapBytes; }
    public List<Long> getHeapSnapshots()        { return heapSnapshots; }
    public double getAvgCpuLoad()               { return avgCpuLoad; }
    public double getPeakCpuLoad()              { return peakCpuLoad; }
    public List<Double> getCpuSnapshots()       { return cpuSnapshots; }
    public int getProducerThreadCount()         { return producerThreadCount; }
    public int getConsumerThreadCount()         { return consumerThreadCount; }
    public int getPeakQueueSize()               { return peakQueueSize; }
    public long getProducerBlockCount()         { return producerBlockCount; }
    public long getGcEventCount()               { return gcEventCount; }
    public long getGcPauseMs()                  { return gcPauseMs; }

    // =========================================================
    // COMPUTED HELPERS
    // =========================================================

    /** @return throughput in MB/sec (convenience) */
    public double getMbPerSecond() {
        return bytesPerSecond / (1024.0 * 1024.0);
    }

    /** @return peak heap used as a % of max heap */
    public double getPeakHeapUsagePercent() {
        if (maxHeapBytes <= 0) return 0.0;
        return (peakHeapUsedBytes * 100.0) / maxHeapBytes;
    }

    /** @return average CPU load as a percentage (0–100) */
    public double getAvgCpuPercent() {
        return avgCpuLoad * 100.0;
    }

    /** @return peak CPU load as a percentage (0–100) */
    public double getPeakCpuPercent() {
        return peakCpuLoad * 100.0;
    }

    /** @return formatted total elapsed time (e.g., "1m 23s 456ms") */
    public String getFormattedElapsedTime() {
        long ms = totalElapsedMs;
        long minutes = ms / 60_000;
        long seconds = (ms % 60_000) / 1000;
        long millis  = ms % 1000;
        if (minutes > 0) return String.format("%dm %ds %dms", minutes, seconds, millis);
        if (seconds > 0) return String.format("%ds %dms", seconds, millis);
        return millis + "ms";
    }

    @Override
    public String toString() {
        return String.format(
                "BenchmarkResult{run=%d, file='%s', elapsed=%s, " +
                "lines=%.1fK/sec, throughput=%.2f MB/sec, peakHeap=%s}",
                runNumber,
                fileMetadata != null ? fileMetadata.getFileName() : "unknown",
                getFormattedElapsedTime(),
                linesPerSecond / 1000.0,
                getMbPerSecond(),
                formatBytes(peakHeapUsedBytes));
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format("%.1f MB", mb);
        return String.format("%.2f GB", mb / 1024.0);
    }

    // =========================================================
    // BUILDER
    // =========================================================

    /** Fluent builder for {@link BenchmarkResult}. */
    public static final class Builder {

        private int            runNumber           = 0;
        private String         runLabel            = null;
        private LocalDateTime  runTime             = null;
        private FileMetadata   fileMetadata        = null;
        private long           totalElapsedMs      = 0L;
        private long           ioPhaseMs           = 0L;
        private long           parsePhaseMs        = 0L;
        private long           statsPhaseMs        = 0L;
        private double         linesPerSecond      = 0.0;
        private double         bytesPerSecond      = 0.0;
        private long           totalLinesProcessed = 0L;
        private long           totalBytesProcessed = 0L;
        private long           heapUsedAtStartBytes= 0L;
        private long           peakHeapUsedBytes   = 0L;
        private long           heapUsedAtEndBytes  = 0L;
        private long           maxHeapBytes        = 0L;
        private List<Long>     heapSnapshots       = null;
        private double         avgCpuLoad          = 0.0;
        private double         peakCpuLoad         = 0.0;
        private List<Double>   cpuSnapshots        = null;
        private int            producerThreadCount = 0;
        private int            consumerThreadCount = 0;
        private int            peakQueueSize       = 0;
        private long           producerBlockCount  = 0L;
        private long           gcEventCount        = 0L;
        private long           gcPauseMs           = 0L;

        public Builder runNumber(int v)                         { this.runNumber = v; return this; }
        public Builder runLabel(String v)                       { this.runLabel = v; return this; }
        public Builder runTime(LocalDateTime v)                 { this.runTime = v; return this; }
        public Builder fileMetadata(FileMetadata v)             { this.fileMetadata = v; return this; }
        public Builder totalElapsedMs(long v)                   { this.totalElapsedMs = v; return this; }
        public Builder ioPhaseMs(long v)                        { this.ioPhaseMs = v; return this; }
        public Builder parsePhaseMs(long v)                     { this.parsePhaseMs = v; return this; }
        public Builder statsPhaseMs(long v)                     { this.statsPhaseMs = v; return this; }
        public Builder linesPerSecond(double v)                 { this.linesPerSecond = v; return this; }
        public Builder bytesPerSecond(double v)                 { this.bytesPerSecond = v; return this; }
        public Builder totalLinesProcessed(long v)              { this.totalLinesProcessed = v; return this; }
        public Builder totalBytesProcessed(long v)              { this.totalBytesProcessed = v; return this; }
        public Builder heapUsedAtStartBytes(long v)             { this.heapUsedAtStartBytes = v; return this; }
        public Builder peakHeapUsedBytes(long v)                { this.peakHeapUsedBytes = v; return this; }
        public Builder heapUsedAtEndBytes(long v)               { this.heapUsedAtEndBytes = v; return this; }
        public Builder maxHeapBytes(long v)                     { this.maxHeapBytes = v; return this; }
        public Builder heapSnapshots(List<Long> v)              { this.heapSnapshots = v; return this; }
        public Builder avgCpuLoad(double v)                     { this.avgCpuLoad = v; return this; }
        public Builder peakCpuLoad(double v)                    { this.peakCpuLoad = v; return this; }
        public Builder cpuSnapshots(List<Double> v)             { this.cpuSnapshots = v; return this; }
        public Builder producerThreadCount(int v)               { this.producerThreadCount = v; return this; }
        public Builder consumerThreadCount(int v)               { this.consumerThreadCount = v; return this; }
        public Builder peakQueueSize(int v)                     { this.peakQueueSize = v; return this; }
        public Builder producerBlockCount(long v)               { this.producerBlockCount = v; return this; }
        public Builder gcEventCount(long v)                     { this.gcEventCount = v; return this; }
        public Builder gcPauseMs(long v)                        { this.gcPauseMs = v; return this; }

        /** @return new immutable BenchmarkResult */
        public BenchmarkResult build() {
            return new BenchmarkResult(this);
        }
    }
}
