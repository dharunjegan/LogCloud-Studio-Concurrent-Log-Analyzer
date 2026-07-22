package com.omnilog.config;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * ============================================================
 * FILE         : AppConfig.java
 * PACKAGE      : com.omnilog.config
 * LOCATION     : src/main/java/com/omnilog/config/
 * LAYER        : Configuration Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Runtime configuration container for OmniLog Visualizer.
 *   Holds all user-configurable settings as strongly-typed
 *   Java fields. Loaded from app.properties by ConfigManager
 *   and made available application-wide via ConfigManager.get().
 *
 *   AppConfig acts as the single source of truth for:
 *     - Memory engine settings (chunk size)
 *     - Concurrency settings (thread pool sizes, queue capacity)
 *     - Parser settings (default format, detection mode)
 *     - Search settings (max results)
 *     - Export settings (directory, format options)
 *     - UI settings (dark mode, max table rows)
 *
 * DESIGN PATTERN:
 *   Mutable Configuration Object (intentionally mutable, unlike
 *   model objects, because the user changes settings at runtime
 *   via SettingsWindow). ConfigManager is responsible for
 *   persisting changes.
 *
 *   NOT a singleton itself — ConfigManager holds the singleton
 *   instance of AppConfig. This keeps AppConfig testable
 *   (you can construct a fresh AppConfig in unit tests).
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — pure configuration container.
 *   Dependency Inversion — callers depend on AppConfig (an
 *   abstraction of config values), not on Properties directly.
 *
 * THREAD SAFETY:
 *   ⚠️  AppConfig is intentionally NOT thread-safe. It is
 *   designed to be:
 *     1. Loaded once on the JavaFX Application Thread at startup
 *     2. Modified only on the JavaFX Application Thread via
 *        SettingsController (which updates fields and persists)
 *     3. Read by engine threads (read-only after initialization)
 *
 *   If concurrent write access is ever needed, wrap with
 *   ReadWriteLock in ConfigManager. For now, this is YAGNI.
 *
 * VALIDATION:
 *   All setters perform range validation against Constants limits.
 *   Invalid values are rejected with IllegalArgumentException
 *   to fail fast rather than silently using bad configuration.
 * ============================================================
 */
public class AppConfig {

    // =========================================================
    // MEMORY ENGINE SETTINGS
    // =========================================================

    /**
     * Size of each memory-mapped chunk in bytes.
     * Default: 64 MB. Range: [1MB, 512MB].
     * Larger chunks = fewer queue operations but more native memory
     * consumed per chunk in the OS page cache.
     */
    private int chunkSizeBytes = Constants.Memory.CHUNK_SIZE_BYTES;

    // =========================================================
    // CONCURRENCY SETTINGS
    // =========================================================

    /**
     * Number of Producer threads for file reading.
     * Default: 2. These are I/O-bound — more than 4 rarely helps.
     */
    private int producerThreadCount = Constants.Concurrency.PRODUCER_THREAD_COUNT;

    /**
     * Number of Consumer threads for log parsing (CPU-bound).
     * Default: max(1, availableProcessors - 2).
     * Calculated at construction time based on available CPUs.
     */
    private int consumerThreadCount;

    /**
     * Capacity of the LinkedBlockingQueue<Chunk> between producers
     * and consumers. Default: 200.
     * Higher capacity = more chunks buffered in native memory.
     * Lower capacity = tighter backpressure.
     */
    private int blockingQueueCapacity = Constants.Concurrency.BLOCKING_QUEUE_CAPACITY;

    /**
     * Maximum time (seconds) to wait for thread pool graceful shutdown.
     * Default: 60 seconds.
     */
    private long shutdownTimeoutSeconds = Constants.Concurrency.SHUTDOWN_TIMEOUT_SECONDS;

    // =========================================================
    // PARSER SETTINGS
    // =========================================================

    /**
     * Default log format name used when auto-detection is disabled
     * or confidence is below threshold.
     * Default: "Generic"
     */
    private String defaultLogFormat = Constants.Parser.FORMAT_GENERIC;

    /**
     * Whether to auto-detect the log format on file open.
     * If false, defaultLogFormat is used directly.
     * Default: true.
     */
    private boolean autoDetectFormat = true;

    // =========================================================
    // SEARCH SETTINGS
    // =========================================================

    /**
     * Maximum number of search results returned per query.
     * Default: 100,000. Prevents UI from freezing on broad matches.
     */
    private int maxSearchResults = Constants.Search.MAX_SEARCH_RESULTS;

    /**
     * Whether search queries are case-sensitive by default.
     * User can override per-search in the SearchPanel.
     * Default: false (case-insensitive by default).
     */
    private boolean defaultCaseSensitive = false;

    // =========================================================
    // EXPORT SETTINGS
    // =========================================================

    /**
     * Default directory for saving exported files.
     * Default: System.getProperty("user.home") + "/OmniLogExports"
     */
    private Path exportDirectory;

    /**
     * Whether to include the raw log line column in CSV/Excel exports.
     * Default: true.
     */
    private boolean exportIncludeRawLine = true;

    /**
     * Whether to include the metadata columns in CSV/Excel exports.
     * Default: true.
     */
    private boolean exportIncludeMetadata = true;

    // =========================================================
    // UI SETTINGS
    // =========================================================

    /**
     * Whether to use the dark theme.
     * Default: true (dark theme is the default for this application).
     */
    private boolean darkMode = true;

    /**
     * Maximum number of log entries displayed in DashboardView's
     * TableView ObservableList. Prevents JavaFX from slowing
     * on 100M+ entry lists. Default: 100,000.
     */
    private int maxTableRows = Constants.UI.MAX_TABLE_ROWS;

    /**
     * Progress bar update interval in milliseconds during analysis.
     * Default: 250ms (4 updates/second — smooth without overhead).
     */
    private long progressUpdateIntervalMs = Constants.UI.PROGRESS_UPDATE_INTERVAL_MS;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Constructs AppConfig with all default values.
     * Called by ConfigManager at startup.
     * Consumer thread count is calculated dynamically based on
     * the number of available CPU cores at JVM startup.
     */
    public AppConfig() {
        // Calculate optimal consumer thread count at construction time.
        // Reserve 2 cores: 1 for the JavaFX UI thread, 1 for the monitor.
        int availableCores = Runtime.getRuntime().availableProcessors();
        this.consumerThreadCount = Math.max(
                Constants.Concurrency.MIN_CONSUMER_THREAD_COUNT,
                Math.min(availableCores - 2,
                         Constants.Concurrency.MAX_CONSUMER_THREAD_COUNT));

        // Default export directory: ~/OmniLogExports
        this.exportDirectory = Paths.get(
                System.getProperty("user.home"),
                Constants.Export.DEFAULT_EXPORT_DIR);
    }

    // =========================================================
    // GETTERS
    // =========================================================

    /** @return chunk size in bytes for memory-mapped file reading */
    public int getChunkSizeBytes() { return chunkSizeBytes; }

    /** @return number of Producer I/O threads */
    public int getProducerThreadCount() { return producerThreadCount; }

    /** @return number of Consumer CPU-bound parsing threads */
    public int getConsumerThreadCount() { return consumerThreadCount; }

    /** @return capacity of the LinkedBlockingQueue */
    public int getBlockingQueueCapacity() { return blockingQueueCapacity; }

    /** @return max seconds to wait for thread pool shutdown */
    public long getShutdownTimeoutSeconds() { return shutdownTimeoutSeconds; }

    /** @return name of the default log parser format */
    public String getDefaultLogFormat() { return defaultLogFormat; }

    /** @return true if format auto-detection is enabled */
    public boolean isAutoDetectFormat() { return autoDetectFormat; }

    /** @return maximum search results per query */
    public int getMaxSearchResults() { return maxSearchResults; }

    /** @return true if default search mode is case-sensitive */
    public boolean isDefaultCaseSensitive() { return defaultCaseSensitive; }

    /** @return directory path for exported files */
    public Path getExportDirectory() { return exportDirectory; }

    /** @return true if exports should include the raw line column */
    public boolean isExportIncludeRawLine() { return exportIncludeRawLine; }

    /** @return true if exports should include metadata columns */
    public boolean isExportIncludeMetadata() { return exportIncludeMetadata; }

    /** @return true if dark theme is enabled */
    public boolean isDarkMode() { return darkMode; }

    /** @return maximum rows in the dashboard TableView */
    public int getMaxTableRows() { return maxTableRows; }

    /** @return progress bar update interval in ms */
    public long getProgressUpdateIntervalMs() { return progressUpdateIntervalMs; }

    // =========================================================
    // SETTERS WITH VALIDATION
    // =========================================================

    /**
     * Sets the memory-mapped chunk size.
     *
     * @param chunkSizeBytes new chunk size in bytes
     * @throws IllegalArgumentException if outside [1MB, 512MB]
     */
    public void setChunkSizeBytes(int chunkSizeBytes) {
        if (chunkSizeBytes < Constants.Memory.MIN_CHUNK_SIZE_BYTES
                || chunkSizeBytes > Constants.Memory.MAX_CHUNK_SIZE_BYTES) {
            throw new IllegalArgumentException(
                    "chunkSizeBytes must be between "
                    + Constants.Memory.MIN_CHUNK_SIZE_BYTES
                    + " and " + Constants.Memory.MAX_CHUNK_SIZE_BYTES
                    + ", got: " + chunkSizeBytes);
        }
        this.chunkSizeBytes = chunkSizeBytes;
    }

    /**
     * Sets the number of Producer threads.
     *
     * @param count thread count; must be between 1 and 8
     * @throws IllegalArgumentException if invalid
     */
    public void setProducerThreadCount(int count) {
        if (count < 1 || count > 8) {
            throw new IllegalArgumentException(
                    "producerThreadCount must be 1–8, got: " + count);
        }
        this.producerThreadCount = count;
    }

    /**
     * Sets the number of Consumer threads.
     *
     * @param count thread count; must be within allowed range
     * @throws IllegalArgumentException if invalid
     */
    public void setConsumerThreadCount(int count) {
        if (count < Constants.Concurrency.MIN_CONSUMER_THREAD_COUNT
                || count > Constants.Concurrency.MAX_CONSUMER_THREAD_COUNT) {
            throw new IllegalArgumentException(
                    "consumerThreadCount must be between "
                    + Constants.Concurrency.MIN_CONSUMER_THREAD_COUNT
                    + " and " + Constants.Concurrency.MAX_CONSUMER_THREAD_COUNT
                    + ", got: " + count);
        }
        this.consumerThreadCount = count;
    }

    /**
     * Sets the blocking queue capacity.
     *
     * @param capacity queue capacity; must be between 10 and 10000
     * @throws IllegalArgumentException if invalid
     */
    public void setBlockingQueueCapacity(int capacity) {
        if (capacity < 10 || capacity > 10_000) {
            throw new IllegalArgumentException(
                    "blockingQueueCapacity must be 10–10000, got: " + capacity);
        }
        this.blockingQueueCapacity = capacity;
    }

    public void setShutdownTimeoutSeconds(long timeout) {
        if (timeout < 5 || timeout > 600) {
            throw new IllegalArgumentException(
                    "shutdownTimeoutSeconds must be 5–600, got: " + timeout);
        }
        this.shutdownTimeoutSeconds = timeout;
    }

    public void setDefaultLogFormat(String format) {
        if (format == null || format.isBlank()) {
            throw new IllegalArgumentException("defaultLogFormat must not be blank");
        }
        this.defaultLogFormat = format;
    }

    public void setAutoDetectFormat(boolean autoDetectFormat) {
        this.autoDetectFormat = autoDetectFormat;
    }

    public void setMaxSearchResults(int max) {
        if (max < 1 || max > 10_000_000) {
            throw new IllegalArgumentException(
                    "maxSearchResults must be 1–10,000,000, got: " + max);
        }
        this.maxSearchResults = max;
    }

    public void setDefaultCaseSensitive(boolean caseSensitive) {
        this.defaultCaseSensitive = caseSensitive;
    }

    public void setExportDirectory(Path directory) {
        if (directory == null) {
            throw new IllegalArgumentException("exportDirectory must not be null");
        }
        this.exportDirectory = directory;
    }

    public void setExportIncludeRawLine(boolean include) {
        this.exportIncludeRawLine = include;
    }

    public void setExportIncludeMetadata(boolean include) {
        this.exportIncludeMetadata = include;
    }

    public void setDarkMode(boolean darkMode) {
        this.darkMode = darkMode;
    }

    public void setMaxTableRows(int max) {
        if (max < 100 || max > 10_000_000) {
            throw new IllegalArgumentException(
                    "maxTableRows must be 100–10,000,000, got: " + max);
        }
        this.maxTableRows = max;
    }

    public void setProgressUpdateIntervalMs(long ms) {
        if (ms < 50 || ms > 5000) {
            throw new IllegalArgumentException(
                    "progressUpdateIntervalMs must be 50–5000, got: " + ms);
        }
        this.progressUpdateIntervalMs = ms;
    }

    // =========================================================
    // toString
    // =========================================================

    @Override
    public String toString() {
        return "AppConfig{" +
                "chunkSizeBytes=" + chunkSizeBytes +
                ", producerThreads=" + producerThreadCount +
                ", consumerThreads=" + consumerThreadCount +
                ", queueCapacity=" + blockingQueueCapacity +
                ", format='" + defaultLogFormat + '\'' +
                ", autoDetect=" + autoDetectFormat +
                ", darkMode=" + darkMode +
                '}';
    }
}
