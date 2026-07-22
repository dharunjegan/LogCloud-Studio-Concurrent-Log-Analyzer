package com.omnilog.app;

import com.omnilog.config.AppConfig;
import com.omnilog.config.ConfigManager;
import com.omnilog.engine.concurrency.ExecutorManager;
import com.omnilog.engine.memory.MemoryMappedFileReader;
import com.omnilog.engine.parser.LogParser;
import com.omnilog.engine.parser.ParserFactory;
import com.omnilog.engine.statistics.PerformanceMonitor;
import com.omnilog.engine.statistics.StatisticsCollector;
import com.omnilog.model.FileMetadata;
import com.omnilog.model.LogEntry;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.FileUtils;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * ============================================================
 * FILE         : AnalysisService.java
 * PACKAGE      : com.omnilog.app
 * LOCATION     : src/main/java/com/omnilog/app/
 * LAYER        : Application Service Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Application-level service that provides a clean, high-level
 *   API for the DashboardController to start, monitor, and cancel
 *   a log analysis run.
 *
 *   Encapsulates:
 *   - Validating the input file
 *   - Auto-detecting the log format (ParserFactory)
 *   - Opening the MemoryMappedFileReader
 *   - Creating the ExecutorManager and StatisticsCollector
 *   - Starting the PerformanceMonitor
 *   - Running the pipeline asynchronously
 *   - Cleaning up all resources when done
 *
 *   THE CONTROLLER DOESN'T TOUCH ENGINE INTERNALS:
 *   DashboardController calls analyzeAsync(path, progressCb) and
 *   receives a CompletableFuture<StatisticsReport>. All engine
 *   wiring is hidden here. This is the Facade pattern.
 *
 * DESIGN PATTERN:
 *   Facade — simplifies the engine subsystem for controllers.
 *   Command — analyzeAsync() is the command; cancel() revokes it.
 *
 * THREAD SAFETY:
 *   ✅ AtomicBoolean analysisRunning guards against concurrent analyses.
 *   ✅ cancel() is safe to call from any thread (JavaFX or worker).
 *   ✅ CompletableFuture provides thread-safe result delivery.
 *
 * LIFECYCLE:
 *   New instance per application session (created in OmniLogApp).
 *   Reused across multiple analyses (call analyzeAsync() each time).
 *   close() called when the application exits.
 * ============================================================
 */
public class AnalysisService implements AutoCloseable {

    private static final Logger log = LoggerUtil.getLogger(AnalysisService.class);

    // =========================================================
    // DEPENDENCIES
    // =========================================================

    private final AppConfig config;
    private final ParserFactory parserFactory;
    private final ScheduledExecutorService monitorScheduler;

    // =========================================================
    // STATE
    // =========================================================

    /** True if an analysis is currently running. */
    private final AtomicBoolean analysisRunning = new AtomicBoolean(false);

    /** The active ExecutorManager — null between analyses. */
    private volatile ExecutorManager activeExecutor;

    /** The active PerformanceMonitor — null between analyses. */
    private volatile PerformanceMonitor activeMonitor;

    /** The active StatisticsCollector — available during and after analysis. */
    private volatile StatisticsCollector activeCollector;

    /** Whether this service has been closed. */
    private volatile boolean closed = false;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a new AnalysisService.
     * Typically created once in {@code OmniLogApp.start()}.
     */
    public AnalysisService() {
        this.config         = ConfigManager.getInstance().getConfig();
        this.parserFactory  = new ParserFactory(config);
        // Create the monitor scheduler daemon thread
        this.monitorScheduler = new com.omnilog.engine.concurrency.ThreadPoolManager(config)
                .createMonitorPool();
        log.info("AnalysisService initialized.");
    }

    // =========================================================
    // PRIMARY API
    // =========================================================

    /**
     * Starts an asynchronous log analysis of the given file.
     *
     * @param filePath         path to the log file to analyze
     * @param selectedFormat   the log format to use (Auto-Detect or specific)
     * @param progressCallback optional callback for progress updates [0.0, 1.0]
     * @param entryCallback    optional callback to stream parsed log entries
     * @param snapshotCallback optional callback for live metric snapshots
     * @return CompletableFuture completing with the StatisticsReport
     * @throws IllegalStateException if an analysis is already running
     */
    public CompletableFuture<StatisticsReport> analyzeAsync(
            Path filePath,
            String selectedFormat,
            Consumer<Double> progressCallback,
            java.util.function.Consumer<java.util.List<LogEntry>> entryCallback,
            Consumer<PerformanceMonitor.PerformanceSnapshot> snapshotCallback) {

        if (!analysisRunning.compareAndSet(false, true)) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("An analysis is already running."));
        }

        ValidationUtils.requireNonNull(filePath, "filePath");
        LoggerUtil.setPhase(LoggerUtil.PHASE_LOAD);
        log.info("Starting analysis for: {}", filePath.getFileName());

        return CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return runAnalysis(filePath, selectedFormat, progressCallback, entryCallback, snapshotCallback);
                    } catch (Exception e) {
                        log.error("Analysis failed: {}", e.getMessage(), e);
                        throw new java.util.concurrent.CompletionException(e);
                    } finally {
                        analysisRunning.set(false);
                        cleanupActiveResources();
                    }
                });
    }

    // =========================================================
    // INTERNAL PIPELINE
    // =========================================================

    private StatisticsReport runAnalysis(
            Path filePath,
            String selectedFormat,
            Consumer<Double> progressCallback,
            java.util.function.Consumer<java.util.List<LogEntry>> entryCallback,
            Consumer<PerformanceMonitor.PerformanceSnapshot> snapshotCallback)
            throws IOException, InterruptedException {

        // Step 1: Validate file
        var validationError = FileUtils.validateLogFile(filePath);
        if (validationError.isPresent()) {
            throw new IOException("File validation failed: " + validationError.get());
        }

        // Step 2: Open file reader and read metadata
        MemoryMappedFileReader fileReader = new MemoryMappedFileReader(filePath, config);
        fileReader.open();

        FileMetadata metadata = fileReader.getFileMetadata();
        log.info("File opened: {} ({}, {} chunks)",
                metadata.getFileName(),
                metadata.getFormattedSize(),
                metadata.getTotalChunks());

        // Step 3: Detect log format
        LogParser parser;
        if (selectedFormat == null || "Auto-Detect".equalsIgnoreCase(selectedFormat)) {
            parser = parserFactory.detect(filePath, metadata.getCharset());
        } else {
            parser = parserFactory.create(selectedFormat);
        }
        log.info("Selected parser: {}", parser.getFormatName());

        // Step 4: Create statistics collector
        activeCollector = new StatisticsCollector();

        // Step 5: Create performance monitor
        activeMonitor = new PerformanceMonitor(activeCollector, monitorScheduler);
        if (snapshotCallback != null) {
            activeMonitor.setSnapshotCallback(snapshotCallback);
        }
        activeMonitor.start();

        // Step 6: Create and run executor
        activeExecutor = new ExecutorManager(config, fileReader, parser, activeCollector);
        if (progressCallback != null) {
            activeExecutor.setProgressCallback(progressCallback);
        }
        if (entryCallback != null) {
            activeExecutor.setEntryCallback(entryCallback);
        }

        StatisticsReport report;
        try {
            report = activeExecutor.runAsync().get(); // blocks until complete
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException ioEx) throw ioEx;
            throw new IOException("Analysis execution failed: " + cause.getMessage(), cause);
        } finally {
            activeMonitor.stop();
            activeExecutor.close();
            fileReader.close();
        }

        log.info("Analysis complete: {} lines, {} lines/sec",
                report.getTotalLines(),
                String.format("%.2f", report.getThroughputLinesPerSecond()));
        return report;
    }

    // =========================================================
    // CANCELLATION
    // =========================================================

    /**
     * Cancels the currently running analysis.
     * Safe to call if no analysis is running (no-op).
     * Called from the JavaFX thread when the user clicks "Cancel."
     */
    public void cancelAnalysis() {
        if (analysisRunning.get()) {
            log.info("User requested analysis cancellation.");
            if (activeExecutor != null) activeExecutor.cancel();
            if (activeMonitor  != null) activeMonitor.stop();
        }
    }

    // =========================================================
    // STATE ACCESSORS
    // =========================================================

    /** @return true if an analysis is currently running */
    public boolean isAnalysisRunning() { return analysisRunning.get(); }

    /**
     * Returns the active PerformanceMonitor (or null if not running).
     * Used by DashboardController to register snapshot callbacks.
     */
    public PerformanceMonitor getActiveMonitor() { return activeMonitor; }

    /**
     * Returns the current analysis progress [0.0, 1.0].
     * Returns 0.0 if no analysis is running.
     */
    public double getProgress() {
        return activeExecutor != null ? activeExecutor.getProgress() : 0.0;
    }

    // =========================================================
    // CLEANUP
    // =========================================================

    private void cleanupActiveResources() {
        // Resources are closed in runAnalysis() finally block.
        // Additional cleanup if needed.
        LoggerUtil.cleanupMdc();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;

        cancelAnalysis();

        // Shut down the monitor scheduler daemon
        monitorScheduler.shutdown();
        try {
            if (!monitorScheduler.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)) {
                monitorScheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            monitorScheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }

        log.info("AnalysisService closed.");
    }
}
