package com.omnilog.engine.concurrency;

import com.omnilog.config.AppConfig;
import com.omnilog.engine.memory.MemoryMappedFileReader;
import com.omnilog.engine.parser.LogParser;
import com.omnilog.engine.statistics.StatisticsCollector;
import com.omnilog.model.FileMetadata;
import com.omnilog.model.LogEntry;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * ============================================================
 * FILE         : ExecutorManager.java
 * PACKAGE      : com.omnilog.engine.concurrency
 * LOCATION     : src/main/java/com/omnilog/engine/concurrency/
 * LAYER        : Concurrency Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Orchestrator of the entire OmniLog analysis pipeline.
 *   Coordinates:
 *     1. Starting the Producer thread(s) with the MemoryMappedFileReader
 *     2. Starting N Consumer threads with their LogParser and StatisticsCollector
 *     3. Waiting for all threads to complete via CountDownLatch
 *     4. Collecting per-consumer metrics and merging them
 *     5. Building the final StatisticsReport from StatisticsCollector
 *     6. Providing an async API via CompletableFuture for the JavaFX UI
 *     7. Supporting progress callbacks for the ProgressBar update
 *     8. Graceful cancellation and thread pool shutdown
 *
 *   COORDINATION PROTOCOL:
 *
 *     ExecutorManager.runAsync()
 *         │
 *         ├── submit Producer → producerLatch (1)
 *         │       │ produces chunks →
 *         │       └── enqueues POISON_PILL × N consumers
 *         │
 *         ├── submit N Consumers → consumerLatch (N)
 *         │       │ each consumer:
 *         │       │   dequeues chunks → parses → feeds stats
 *         │       └── dequeues POISON_PILL → countDown
 *         │
 *         └── await producerLatch + consumerLatch
 *                 │
 *                 └── build StatisticsReport → return via CompletableFuture
 *
 *   WHY CountDownLatch?
 *   CountDownLatch is the canonical Java tool for "wait for N events."
 *   It's simpler than CompletableFuture.allOf() when events come from
 *   Runnable threads (not tasks returning values).
 *
 * DESIGN PATTERN:
 *   Template Method — runAnalysis() defines the steps; each step
 *   is a separate method that can be overridden in tests.
 *   Facade — presents a simple runAsync() to controllers.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only orchestrates; no parsing/stats logic.
 *   Dependency Inversion — depends on interfaces (LogParser, etc.)
 *
 * THREAD SAFETY:
 *   ✅ The CompletableFuture is created on the calling (UI) thread.
 *   ✅ StatisticsCollector is thread-safe (AtomicLong, ConcurrentHashMap).
 *   ✅ CountDownLatch is thread-safe by specification.
 *   ✅ Cancellation via AtomicBoolean propagated to Producer/Consumers.
 *
 * LIFECYCLE:
 *   ExecutorManager is created per-analysis. Do not reuse across files.
 *   Create → runAsync() → [wait] → close()
 * ============================================================
 */
public class ExecutorManager implements Closeable {

    private static final Logger log = LoggerUtil.getLogger(ExecutorManager.class);

    // =========================================================
    // DEPENDENCIES
    // =========================================================

    private final AppConfig               config;
    private final MemoryMappedFileReader  fileReader;
    private final LogParser               logParser;
    private final StatisticsCollector     statisticsCollector;
    private final BlockingQueueManager    queueManager;
    private final ThreadPoolManager       threadPoolManager;

    // =========================================================
    // RUNTIME STATE
    // =========================================================

    /** Producer thread pool (1 thread). */
    private ThreadPoolExecutor producerPool;

    /** Consumer thread pool (N threads). */
    private ThreadPoolExecutor consumerPool;

    /** The active Producer instance. */
    private Producer producer;

    /** All active Consumer instances. */
    private final List<Consumer> consumers = new ArrayList<>();

    /** Latch for Producer completion. */
    private CountDownLatch producerLatch;

    /** Latch for all Consumer completions. */
    private CountDownLatch consumerLatch;

    /** True if the analysis has been requested to cancel. */
    private volatile boolean cancelled = false;

    /** True if this manager has been closed. */
    private volatile boolean closed = false;

    // =========================================================
    // PROGRESS CALLBACK
    // =========================================================

    /**
     * Optional progress callback — invoked periodically with a
     * value 0.0–1.0. Used by DashboardController to update the
     * ProgressBar on the JavaFX thread.
     */
    private java.util.function.Consumer<Double> progressCallback;

    /** Callback to stream parsed entries back to the UI. */
    private java.util.function.Consumer<List<LogEntry>> entryCallback;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Constructs an ExecutorManager for a single analysis run.
     *
     * @param config              runtime configuration
     * @param fileReader          the open file reader
     * @param logParser           the parser for this file's format
     * @param statisticsCollector the collector to aggregate into
     */
    public ExecutorManager(AppConfig config,
                           MemoryMappedFileReader fileReader,
                           LogParser logParser,
                           StatisticsCollector statisticsCollector) {
        this.config               = ValidationUtils.requireNonNull(config, "config");
        this.fileReader           = ValidationUtils.requireNonNull(fileReader, "fileReader");
        this.logParser            = ValidationUtils.requireNonNull(logParser, "logParser");
        this.statisticsCollector  = ValidationUtils.requireNonNull(statisticsCollector, "statisticsCollector");
        this.queueManager         = new BlockingQueueManager(config);
        this.threadPoolManager    = new ThreadPoolManager(config);
    }

    // =========================================================
    // ASYNC ANALYSIS API
    // =========================================================

    /**
     * Starts the analysis pipeline asynchronously and returns a
     * {@link CompletableFuture} that completes with the
     * {@link StatisticsReport} when analysis finishes.
     *
     * <p>The returned future completes exceptionally if any
     * component encounters a fatal error.
     *
     * <p>Called from the JavaFX Application Thread.
     * The analysis runs entirely on the engine thread pools —
     * the UI thread is never blocked.
     *
     * @return CompletableFuture completing with the analysis result
     */
    public CompletableFuture<StatisticsReport> runAsync() {
        LoggerUtil.setPhase(LoggerUtil.PHASE_PRODUCE);
        log.info("Starting analysis pipeline: {} producer thread, {} consumer threads.",
                config.getProducerThreadCount(), config.getConsumerThreadCount());

        return CompletableFuture.supplyAsync(() -> {
            try {
                return runAnalysis();
            } catch (Exception e) {
                log.error("Analysis pipeline failed: {}", e.getMessage(), e);
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    /**
     * Runs the full analysis pipeline synchronously.
     * Called internally by runAsync() on a CompletableFuture thread.
     *
     * @return the completed StatisticsReport
     * @throws IOException          if file reading fails
     * @throws InterruptedException if interrupted while waiting
     */
    private StatisticsReport runAnalysis() throws IOException, InterruptedException {
        long analysisStart = System.currentTimeMillis();
        LoggerUtil.logPhaseStart(log, LoggerUtil.PHASE_PRODUCE, "Starting analysis pipeline");

        FileMetadata metadata = fileReader.getFileMetadata();

        // Step 1: Initialize thread pools
        producerPool  = threadPoolManager.createProducerPool();
        consumerPool  = threadPoolManager.createConsumerPool();

        int consumerCount = config.getConsumerThreadCount();

        // Step 2: Create latches
        producerLatch = new CountDownLatch(1);         // 1 producer
        consumerLatch = new CountDownLatch(consumerCount); // N consumers

        // Step 3: Create and submit Producer
        producer = new Producer(fileReader, queueManager, consumerCount, producerLatch);
        producerPool.execute(producer);
        log.debug("Producer submitted to thread pool.");

        // Step 4: Create and submit N Consumers
        for (int i = 0; i < consumerCount; i++) {
            Consumer consumer = new Consumer(
                    i, queueManager, logParser, statisticsCollector,
                    metadata, consumerLatch);
            consumer.setEntryCallback(entryCallback);
            consumers.add(consumer);
            consumerPool.execute(consumer);
        }
        log.debug("{} consumers submitted to thread pool.", consumerCount);

        // Step 5: Wait for Producer to complete
        long shutdownTimeout = config.getShutdownTimeoutSeconds();
        if (!producerLatch.await(shutdownTimeout, TimeUnit.SECONDS)) {
            log.error("Producer did not complete within {}s — aborting.", shutdownTimeout);
            cancel();
            throw new IOException("Analysis timed out waiting for Producer.");
        }
        LoggerUtil.logPhaseEnd(log, "PRODUCE", System.currentTimeMillis() - analysisStart);

        // Step 6: Wait for all Consumers to complete
        LoggerUtil.setPhase(LoggerUtil.PHASE_CONSUME);
        if (!consumerLatch.await(shutdownTimeout, TimeUnit.SECONDS)) {
            log.error("Consumers did not complete within {}s — aborting.", shutdownTimeout);
            cancel();
            throw new IOException("Analysis timed out waiting for Consumers.");
        }
        LoggerUtil.logPhaseEnd(log, "CONSUME", System.currentTimeMillis() - analysisStart);

        // Step 7: Check for errors
        checkForErrors();

        // Step 8: Build the final statistics report
        LoggerUtil.setPhase(LoggerUtil.PHASE_STATS);
        long analysisEnd = System.currentTimeMillis();
        long elapsedMs   = analysisEnd - analysisStart;

        StatisticsReport report = statisticsCollector.buildReport(
                metadata, elapsedMs, producer.getBytesProduced());

        LoggerUtil.logAnalysisComplete(log,
                report.getTotalLines(),
                report.getParsedLines(),
                elapsedMs,
                report.getThroughputLinesPerSecond());

        queueManager.logSummary();
        log.info("Total Consumer lines: {}",
                consumers.stream().mapToLong(Consumer::getLinesProcessed).sum());

        return report;
    }

    // =========================================================
    // ERROR HANDLING
    // =========================================================

    /**
     * Checks all Producer and Consumer instances for errors.
     * If any reported an error, logs them and throws an IOException.
     *
     * @throws IOException if any pipeline component failed
     */
    private void checkForErrors() throws IOException {
        if (producer.hasError() && producer.getProductionError() != null) {
            throw new IOException("Producer failed: " + producer.getProductionError().getMessage(),
                    producer.getProductionError());
        }

        List<String> consumerErrors = new ArrayList<>();
        for (Consumer consumer : consumers) {
            if (consumer.hasError() && consumer.getConsumerError() != null) {
                consumerErrors.add("Consumer-" + consumer.getConsumerId() + ": "
                        + consumer.getConsumerError().getMessage());
            }
        }

        if (!consumerErrors.isEmpty()) {
            throw new IOException("Consumer error(s): " + String.join("; ", consumerErrors));
        }
    }

    // =========================================================
    // PROGRESS MONITORING
    // =========================================================

    /**
     * Sets a callback to receive progress updates (0.0–1.0)
     * during analysis. The callback will be invoked from the analysis
     * thread — use Platform.runLater() inside it for JavaFX updates.
     *
     * @param callback the progress consumer; null disables callbacks
     */
    public void setProgressCallback(java.util.function.Consumer<Double> callback) {
        this.progressCallback = callback;
    }

    /**
     * Sets a callback to receive parsed LogEntry batches as they are completed.
     *
     * @param callback the entry consumer
     */
    public void setEntryCallback(java.util.function.Consumer<List<LogEntry>> callback) {
        this.entryCallback = callback;
    }

    /**
     * Returns the current analysis progress as a fraction (0.0–1.0).
     * Delegates to MemoryMappedFileReader for byte-level accuracy.
     *
     * @return progress fraction
     */
    public double getProgress() {
        return fileReader.getProgress();
    }

    // =========================================================
    // CANCELLATION
    // =========================================================

    /**
     * Cancels the running analysis.
     * Signals both the Producer and all Consumers to stop gracefully.
     * The Poison Pills are still injected to unblock waiting consumers.
     */
    public void cancel() {
        if (cancelled) return;
        cancelled = true;
        log.info("Analysis cancellation requested.");

        if (producer != null) producer.cancel();
        consumers.forEach(Consumer::cancel);
    }

    /** @return true if cancellation was requested */
    public boolean isCancelled() { return cancelled; }

    // =========================================================
    // CLOSE / CLEANUP
    // =========================================================

    /**
     * Shuts down all thread pools gracefully and releases resources.
     * Must be called after runAsync() completes (or fails).
     * Implements Closeable for try-with-resources.
     */
    @Override
    public void close() {
        if (closed) return;
        closed = true;

        LoggerUtil.setPhase(LoggerUtil.PHASE_SHUTDOWN);
        log.info("Shutting down ExecutorManager...");

        long timeout = config.getShutdownTimeoutSeconds();

        if (producerPool != null) {
            threadPoolManager.shutdownGracefully(producerPool, "Producer", timeout);
        }
        if (consumerPool != null) {
            threadPoolManager.shutdownGracefully(consumerPool, "Consumer", timeout);
        }

        log.info("ExecutorManager shutdown complete.");
        LoggerUtil.cleanupMdc();
    }

    // =========================================================
    // ACCESSORS FOR METRICS
    // =========================================================

    /** @return the BlockingQueueManager (for BenchmarkController metrics) */
    public BlockingQueueManager getQueueManager() { return queueManager; }

    /** @return the list of Consumer instances (for per-thread metrics) */
    public List<Consumer> getConsumers() { return List.copyOf(consumers); }

    /** @return the Producer instance (for production metrics) */
    public Producer getProducer() { return producer; }
}
