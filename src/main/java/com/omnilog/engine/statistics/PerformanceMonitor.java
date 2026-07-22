package com.omnilog.engine.statistics;

import com.omnilog.config.Constants;
import com.omnilog.util.FileUtils;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * ============================================================
 * FILE         : PerformanceMonitor.java
 * PACKAGE      : com.omnilog.engine.statistics
 * LOCATION     : src/main/java/com/omnilog/engine/statistics/
 * LAYER        : Statistics Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Daemon monitor that periodically captures JVM performance metrics
 *   during analysis and makes them available for the Charts view.
 *
 *   METRICS CAPTURED PER SNAPSHOT:
 *   1. JVM Heap: used, committed, max (from MemoryMXBean)
 *   2. GC: total collection count, total collection time
 *      (from all GarbageCollectorMXBeans)
 *   3. Live lines processed (from StatisticsCollector snapshot)
 *   4. Timestamp of the snapshot
 *
 *   DESIGN:
 *   - Runs on a single ScheduledExecutorService daemon thread
 *     (from ThreadPoolManager.createMonitorPool())
 *   - Captures snapshots every 500ms (MONITOR_SAMPLE_INTERVAL_MS)
 *   - Stores up to MAX_SNAPSHOT_HISTORY snapshots in a List
 *     (older entries dropped to prevent unbounded growth)
 *   - Exposes snapshots for the ChartsView to render
 *   - Optional callback for real-time UI updates
 *
 * THREAD SAFETY:
 *   ✅ Snapshot list is synchronized (Collections.synchronizedList)
 *      because ChartsView reads it on the JavaFX thread while the
 *      monitor writes on the daemon thread.
 *   ✅ AtomicLong for throughput tracking.
 *   ✅ StatisticsCollector is thread-safe (LongAdder).
 *
 * MEMORY:
 *   Each PerformanceSnapshot is ~100 bytes.
 *   MAX 1000 snapshots = ~100 KB — negligible.
 * ============================================================
 */
public class PerformanceMonitor implements AutoCloseable {

    private static final Logger log = LoggerUtil.getLogger(PerformanceMonitor.class);

    // =========================================================
    // JMX BEANS (obtained once — lightweight to hold)
    // =========================================================

    /** JVM heap memory MX bean. */
    private static final MemoryMXBean MEMORY_MX = ManagementFactory.getMemoryMXBean();

    /** All GC MX beans for total GC stats. */
    private static final List<GarbageCollectorMXBean> GC_BEANS =
            ManagementFactory.getGarbageCollectorMXBeans();

    // =========================================================
    // DEPENDENCIES
    // =========================================================

    /** Source of live line count during analysis. */
    private final StatisticsCollector statisticsCollector;

    /** Executor for the periodic sampling task. */
    private final ScheduledExecutorService scheduler;

    // =========================================================
    // STATE
    // =========================================================

    /** Stored performance snapshots — synchronized for cross-thread access. */
    private final List<PerformanceSnapshot> snapshots =
            Collections.synchronizedList(new ArrayList<>(Constants.Concurrency.MAX_SNAPSHOT_HISTORY));

    /** Handle to the scheduled task — used for cancellation. */
    private ScheduledFuture<?> scheduledTask;

    /** Whether the monitor is currently running. */
    private final AtomicBoolean running = new AtomicBoolean(false);

    /** Whether this monitor has been closed. */
    private volatile boolean closed = false;

    /** Optional callback invoked on each new snapshot (for live UI updates). */
    private Consumer<PerformanceSnapshot> snapshotCallback;

    /** Lines processed at the start of the last interval (for throughput delta). */
    private final AtomicLong lastSnapshotLines = new AtomicLong(0L);

    /** Nanosecond time of the analysis start. */
    private volatile long analysisStartNanos = 0L;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a PerformanceMonitor.
     *
     * @param statisticsCollector the live statistics source
     * @param scheduler           the daemon scheduler thread pool
     * @throws NullPointerException if any parameter is null
     */
    public PerformanceMonitor(StatisticsCollector statisticsCollector,
                               ScheduledExecutorService scheduler) {
        this.statisticsCollector = ValidationUtils.requireNonNull(statisticsCollector, "statisticsCollector");
        this.scheduler           = ValidationUtils.requireNonNull(scheduler, "scheduler");
    }

    // =========================================================
    // LIFECYCLE
    // =========================================================

    /**
     * Starts the periodic monitoring task.
     * Captures a snapshot every {@link Constants.Concurrency#MONITOR_SAMPLE_INTERVAL_MS} ms.
     *
     * @throws IllegalStateException if already running
     */
    public void start() {
        if (running.getAndSet(true)) {
            throw new IllegalStateException("PerformanceMonitor is already running.");
        }
        snapshots.clear();
        lastSnapshotLines.set(0L);
        analysisStartNanos = System.nanoTime();

        long intervalMs = Constants.Concurrency.MONITOR_SAMPLE_INTERVAL_MS;
        scheduledTask = scheduler.scheduleAtFixedRate(
                this::captureSnapshot,
                0,              // start immediately
                intervalMs,
                TimeUnit.MILLISECONDS
        );

        log.info("PerformanceMonitor started (interval: {}ms).", intervalMs);
    }

    /**
     * Stops the periodic monitoring task.
     * Captures one final snapshot before stopping.
     * Idempotent — safe to call multiple times.
     */
    public void stop() {
        if (!running.getAndSet(false)) return; // Already stopped

        if (scheduledTask != null) {
            scheduledTask.cancel(false); // false = don't interrupt if running
        }

        // Capture final snapshot
        captureSnapshot();

        log.info("PerformanceMonitor stopped. Total snapshots: {}", snapshots.size());
    }

    /**
     * Sets a callback to receive each new snapshot as it is captured.
     * Used by DashboardController to update live metrics on the UI.
     *
     * <p>The callback is invoked on the monitor daemon thread.
     * Use Platform.runLater() inside the callback if updating JavaFX nodes.
     *
     * @param callback the snapshot consumer; null disables callbacks
     */
    public void setSnapshotCallback(Consumer<PerformanceSnapshot> callback) {
        this.snapshotCallback = callback;
    }

    // =========================================================
    // SNAPSHOT CAPTURE (HOT METHOD — runs every 500ms)
    // =========================================================

    /**
     * Captures a single performance snapshot.
     * Called by the scheduled daemon thread.
     */
    private void captureSnapshot() {
        try {
            // 1. Heap memory
            MemoryUsage heap = MEMORY_MX.getHeapMemoryUsage();
            long usedHeap    = heap.getUsed();
            long maxHeap     = heap.getMax();
            long committedHeap = heap.getCommitted();

            // 2. GC stats
            long totalGcCount  = GC_BEANS.stream()
                    .mapToLong(GarbageCollectorMXBean::getCollectionCount)
                    .filter(c -> c >= 0)
                    .sum();
            long totalGcTimeMs = GC_BEANS.stream()
                    .mapToLong(GarbageCollectorMXBean::getCollectionTime)
                    .filter(t -> t >= 0)
                    .sum();

            // 3. Line throughput (delta from last snapshot)
            long currentLines = statisticsCollector.getSnapshotParsedLines();
            long deltaLines   = currentLines - lastSnapshotLines.getAndSet(currentLines);
            double throughput = (deltaLines * 1000.0) /
                    Constants.Concurrency.MONITOR_SAMPLE_INTERVAL_MS;

            // 4. Elapsed time
            long elapsedMs = (System.nanoTime() - analysisStartNanos) / 1_000_000L;

            // 5. Build snapshot
            PerformanceSnapshot snapshot = new PerformanceSnapshot(
                    LocalDateTime.now(),
                    elapsedMs,
                    usedHeap,
                    maxHeap,
                    committedHeap,
                    totalGcCount,
                    totalGcTimeMs,
                    currentLines,
                    throughput
            );

            // 6. Store with bounded capacity
            if (snapshots.size() >= Constants.Concurrency.MAX_SNAPSHOT_HISTORY) {
                snapshots.remove(0); // Drop oldest — amortized cost
            }
            snapshots.add(snapshot);

            // 7. Invoke callback if set
            if (snapshotCallback != null) {
                try {
                    snapshotCallback.accept(snapshot);
                } catch (Exception e) {
                    log.warn("Snapshot callback threw an exception: {}", e.getMessage());
                }
            }

            // 8. Warn if heap usage is high (> 85%)
            if (maxHeap > 0) {
                double heapPercent = (usedHeap * 100.0) / maxHeap;
                if (heapPercent > 85.0) {
                    LoggerUtil.logHighMemory(log, usedHeap, maxHeap, 85.0);
                }
            }

        } catch (Exception e) {
            // Never let the monitor crash the daemon thread
            log.warn("PerformanceMonitor capture failed: {}", e.getMessage());
        }
    }

    // =========================================================
    // DATA ACCESS
    // =========================================================

    /**
     * Returns an unmodifiable snapshot of the collected metrics history.
     * Thread-safe — returns a copy to prevent ConcurrentModificationException
     * when the ChartsView iterates while the monitor is adding.
     *
     * @return copy of all snapshots collected so far
     */
    public List<PerformanceSnapshot> getSnapshots() {
        synchronized (snapshots) {
            return List.copyOf(snapshots);
        }
    }

    /**
     * Returns the most recently captured snapshot, or null if none yet.
     *
     * @return latest snapshot, or null
     */
    public PerformanceSnapshot getLatestSnapshot() {
        synchronized (snapshots) {
            return snapshots.isEmpty() ? null : snapshots.get(snapshots.size() - 1);
        }
    }

    /** @return true if the monitor is currently capturing snapshots */
    public boolean isRunning() { return running.get(); }

    // =========================================================
    // CLOSE
    // =========================================================

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        stop();
        log.info("PerformanceMonitor closed.");
    }

    // =========================================================
    // NESTED RECORD: PerformanceSnapshot
    // =========================================================

    /**
     * Immutable value object representing a single point-in-time
     * performance measurement captured by the monitor.
     *
     * <p>Used by ChartsView to render the live performance charts.
     *
     * @param capturedAt       the time this snapshot was taken
     * @param elapsedMs        ms since analysis started
     * @param usedHeapBytes    JVM heap currently in use
     * @param maxHeapBytes     maximum JVM heap available
     * @param committedHeap    committed heap from OS
     * @param totalGcCount     cumulative GC event count
     * @param totalGcTimeMs    cumulative GC pause time in ms
     * @param linesProcessed   total lines parsed at capture time
     * @param linesPerSecond   lines/sec in the last monitoring interval
     */
    public record PerformanceSnapshot(
            LocalDateTime capturedAt,
            long elapsedMs,
            long usedHeapBytes,
            long maxHeapBytes,
            long committedHeap,
            long totalGcCount,
            long totalGcTimeMs,
            long linesProcessed,
            double linesPerSecond
    ) {
        /** @return heap utilization as a fraction [0.0, 1.0] */
        public double heapUtilization() {
            if (maxHeapBytes <= 0) return 0.0;
            return (double) usedHeapBytes / maxHeapBytes;
        }

        /** @return formatted heap usage string (e.g., "512.0 MB / 1024.0 MB") */
        public String formattedHeap() {
            return FormatUtils.formatMb(usedHeapBytes) + " / " +
                    FormatUtils.formatMb(maxHeapBytes);
        }

        /** @return formatted throughput string (e.g., "1.23M lines/sec") */
        public String formattedThroughput() {
            return FormatUtils.formatThroughputLines(linesPerSecond);
        }

        /** @return formatted elapsed time (e.g., "2m 30s 450ms") */
        public String formattedElapsed() {
            return FileUtils.formatElapsedTime(elapsedMs);
        }
    }
}
