package com.omnilog.config;

/**
 * ============================================================
 * FILE         : Constants.java
 * PACKAGE      : com.omnilog.config
 * LOCATION     : src/main/java/com/omnilog/config/
 * LAYER        : Configuration Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Central repository for all magic numbers and string literals
 *   used across the OmniLog Visualizer codebase.
 *
 *   Every numeric constant (buffer sizes, thread counts, timeouts)
 *   and every string literal (property keys, log messages,
 *   format names) that appears in more than one class must be
 *   defined here. Source files MUST reference Constants.XYZ
 *   instead of hardcoding values.
 *
 *   This is the DRY principle applied to configuration: one
 *   authoritative source for every "magic value."
 *
 * DESIGN PATTERN:
 *   Constants Class (Utility Class anti-pattern mitigated by
 *   making the class final with a private constructor).
 *   Grouped into nested static classes by domain for readability.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only holds constants, no logic.
 *   Open/Closed — add new constants in new nested classes
 *                 without modifying existing ones.
 *
 * THREAD SAFETY:
 *   ✅ All fields are public static final primitives or Strings.
 *   Primitives are always thread-safe in Java.
 *   String literals are interned and immutable.
 *   No synchronization ever required.
 *
 * MEMORY:
 *   Negligible — a handful of static fields in Metaspace.
 *   All loaded once at class initialization time.
 *
 * COMMON MISTAKES AVOIDED:
 *   1. Hardcoded "64 * 1024 * 1024" scattered across files.
 *      → Use Constants.Memory.CHUNK_SIZE_BYTES
 *   2. Hardcoded "200" for queue capacity in 3 different files.
 *      → Use Constants.Concurrency.BLOCKING_QUEUE_CAPACITY
 *   3. Hardcoded property key strings in ConfigManager AND
 *      SettingsController separately.
 *      → Use Constants.Config.KEY_* everywhere
 * ============================================================
 */
public final class Constants {

    // =========================================================
    // Private constructor — prevents instantiation.
    // Constants is a utility class; it should never be
    // instantiated. If someone tries new Constants(), fail fast.
    // =========================================================
    private Constants() {
        throw new UnsupportedOperationException(
                "Constants is a utility class and must not be instantiated.");
    }

    // =========================================================
    // NESTED CLASS: Memory
    // All constants related to memory mapping and buffer sizes.
    // =========================================================

    /**
     * Memory mapping and buffer configuration constants.
     */
    public static final class Memory {
        private Memory() {}

        /**
         * Default chunk size for MappedByteBuffer: 64 MB.
         *
         * WHY 64 MB?
         *   - MappedByteBuffer uses a 32-bit integer size limit
         *     (Integer.MAX_VALUE = ~2GB), so any value up to 2GB works.
         *   - 64 MB is large enough to hold thousands of log lines
         *     in one chunk, reducing context-switching overhead.
         *   - Small enough that we can have 200 chunks in the
         *     BlockingQueue with comfortable heap overhead.
         *   - Aligns well with OS page sizes (4KB pages × 16K = 64MB).
         *
         * Override via: app.properties → memory.chunk.size.bytes
         */
        public static final int CHUNK_SIZE_BYTES = 64 * 1024 * 1024; // 64 MB

        /**
         * Minimum chunk size: 1 MB.
         * Prevents configuration of chunks so small that overhead
         * of queue operations dominates processing time.
         */
        public static final int MIN_CHUNK_SIZE_BYTES = 1024 * 1024; // 1 MB

        /**
         * Maximum chunk size: 512 MB.
         * Keeps us safely under Integer.MAX_VALUE (~2GB) limit of
         * MappedByteBuffer while leaving headroom for JVM overhead.
         */
        public static final int MAX_CHUNK_SIZE_BYTES = 512 * 1024 * 1024; // 512 MB

        /**
         * Read buffer size for line-by-line byte processing: 8 KB.
         * Used by ChunkReader when scanning for newline characters.
         */
        public static final int LINE_READ_BUFFER_BYTES = 8 * 1024; // 8 KB

        /**
         * Maximum expected length of a single log line in characters.
         * Lines longer than this are likely corrupt/binary data.
         * Used by parsers to skip pathologically long lines.
         */
        public static final int MAX_LINE_LENGTH_CHARS = 65_536; // 64 KB

        /**
         * UTF-8 Byte Order Mark (BOM) as a byte array.
         * Checked by MemoryMappedFileReader at file start.
         */
        public static final byte[] UTF8_BOM = new byte[] {
                (byte) 0xEF, (byte) 0xBB, (byte) 0xBF
        };

        /**
         * Number of bytes to sample from the start of a file
         * for encoding and format detection.
         */
        public static final int SAMPLE_SIZE_BYTES = 4096; // 4 KB
    }

    // =========================================================
    // NESTED CLASS: Concurrency
    // All threading and queue configuration constants.
    // =========================================================

    /**
     * Thread pool and blocking queue configuration constants.
     */
    public static final class Concurrency {
        private Concurrency() {}

        /**
         * Default number of Producer threads (I/O-bound).
         * I/O is the bottleneck — 2–4 threads are sufficient.
         * More threads won't help because NIO memory-mapping is
         * limited by disk bandwidth, not CPU cores.
         */
        public static final int PRODUCER_THREAD_COUNT = 2;

        /**
         * Default number of Consumer threads (CPU-bound).
         * Set to (availableProcessors - 2) at runtime.
         * This constant is the fallback if detection fails.
         */
        public static final int DEFAULT_CONSUMER_THREAD_COUNT = 4;

        /**
         * Minimum Consumer threads (always at least 1).
         */
        public static final int MIN_CONSUMER_THREAD_COUNT = 1;

        /**
         * Maximum Consumer threads.
         * Even on a 128-core server, more threads won't help
         * because regex parsing has synchronization overhead.
         */
        public static final int MAX_CONSUMER_THREAD_COUNT = 32;

        /**
         * Capacity of the LinkedBlockingQueue<Chunk>.
         *
         * WHY 200?
         *   - With 64MB chunks, 200 queued chunks = 12.8 GB max queue.
         *   - In practice, queue fills only if consumers are slow.
         *   - This bounded capacity provides natural backpressure:
         *     if consumers are overloaded, producers block here
         *     instead of consuming unlimited memory.
         *   - 200 is large enough to keep consumers busy during
         *     brief I/O hiccups without starving them.
         */
        public static final int BLOCKING_QUEUE_CAPACITY = 200;

        /**
         * Maximum time (seconds) to wait for graceful thread pool
         * shutdown before forcing termination.
         */
        public static final long SHUTDOWN_TIMEOUT_SECONDS = 60L;

        /**
         * Interval (milliseconds) between PerformanceMonitor
         * sampling events (heap + CPU snapshots).
         */
        public static final long MONITOR_SAMPLE_INTERVAL_MS = 500L;

        /**
         * Maximum number of performance snapshots to retain
         * in memory for chart display (limits memory growth
         * on very long analysis runs).
         */
        public static final int MAX_SNAPSHOT_HISTORY = 1000;

        /**
         * Thread name prefix for Producer threads.
         * Visible in thread dumps and monitoring tools.
         */
        public static final String PRODUCER_THREAD_PREFIX = "omnilog-producer-";

        /**
         * Thread name prefix for Consumer threads.
         */
        public static final String CONSUMER_THREAD_PREFIX = "omnilog-consumer-";

        /**
         * Thread name for the performance monitor daemon thread.
         */
        public static final String MONITOR_THREAD_NAME = "omnilog-monitor";
    }

    // =========================================================
    // NESTED CLASS: Parser
    // All parser-related constants.
    // =========================================================

    /**
     * Log parser configuration constants.
     */
    public static final class Parser {
        private Parser() {}

        /** Display name for Apache Combined Log format. */
        public static final String FORMAT_APACHE   = "Apache Combined";

        /** Display name for Log4j/Logback format. */
        public static final String FORMAT_LOG4J    = "Log4j/Logback";

        /** Display name for the Generic fallback parser. */
        public static final String FORMAT_GENERIC  = "Generic";

        /**
         * Number of lines sampled from the file start for
         * automatic format detection by ParserFactory.
         */
        public static final int FORMAT_DETECT_SAMPLE_LINES = 20;

        /**
         * Minimum % of sample lines that must match a pattern
         * for that format to be selected by ParserFactory.
         * (0.7 = 70% match confidence required)
         */
        public static final double FORMAT_DETECT_CONFIDENCE = 0.7;

        /**
         * Maximum number of parse failures per chunk before
         * the Consumer logs a warning about format mismatch.
         */
        public static final int MAX_PARSE_FAILURES_PER_CHUNK = 100;

        /**
         * Separator used between date and time in Generic parser
         * timestamp detection. Tried in order: space, 'T'.
         */
        public static final String[] TIMESTAMP_SEPARATORS = {" ", "T"};
    }

    // =========================================================
    // NESTED CLASS: Statistics
    // Statistics engine configuration.
    // =========================================================

    /**
     * Statistics collection constants.
     */
    public static final class Statistics {
        private Statistics() {}

        /**
         * Maximum number of distinct module names tracked in the
         * "top error modules" map. Limits ConcurrentHashMap growth.
         */
        public static final int MAX_ERROR_MODULES = 500;

        /**
         * Maximum number of distinct IP addresses tracked.
         */
        public static final int MAX_IP_ADDRESSES = 1000;

        /**
         * Number of top entries to include in the "Top N" reports.
         * E.g., top 20 error-producing modules.
         */
        public static final int TOP_N_RESULTS = 20;

        /**
         * Maximum number of hourly distribution buckets.
         * A 30-day log would have 720 hourly buckets.
         * Beyond this, older buckets are aggregated.
         */
        public static final int MAX_HOURLY_BUCKETS = 8760; // 1 year
    }

    // =========================================================
    // NESTED CLASS: Search
    // Search engine constants.
    // =========================================================

    /**
     * Search engine configuration constants.
     */
    public static final class Search {
        private Search() {}

        /**
         * Maximum number of search results returned per search.
         * Prevents the UI from being overwhelmed by millions of matches.
         * Users can export the full result set via ExportController.
         */
        public static final int MAX_SEARCH_RESULTS = 100_000;

        /**
         * Length of the match excerpt shown in SearchPanel table.
         */
        public static final int EXCERPT_MAX_CHARS = 200;

        /**
         * Maximum length of the search query string (UI validation).
         */
        public static final int MAX_QUERY_LENGTH = 1024;
    }

    // =========================================================
    // NESTED CLASS: Export
    // Export engine constants.
    // =========================================================

    /**
     * Export engine configuration constants.
     */
    public static final class Export {
        private Export() {}

        /**
         * Streaming row window size for Apache POI SXSSF Excel export.
         * Only this many rows are kept in memory at once.
         * Rows beyond this window are flushed to disk (temp file).
         *
         * WHY 100?
         *   Smaller window = less memory. 100 rows is sufficient
         *   for the flush cycle without noticeable performance impact.
         */
        public static final int EXCEL_STREAMING_WINDOW_ROWS = 100;

        /** Default CSV delimiter character. */
        public static final char CSV_DELIMITER = ',';

        /** Default PDF page title text. */
        public static final String PDF_REPORT_TITLE = "OmniLog Visualizer — Analysis Report";

        /** PDF font size for body text. */
        public static final float PDF_BODY_FONT_SIZE = 10.0f;

        /** PDF font size for headers. */
        public static final float PDF_HEADER_FONT_SIZE = 14.0f;

        /** JSON export indentation (pretty-print spaces). */
        public static final int JSON_INDENT_SPACES = 2;

        /** Default export directory name (relative to user home). */
        public static final String DEFAULT_EXPORT_DIR = "OmniLogExports";
    }

    // =========================================================
    // NESTED CLASS: UI
    // JavaFX UI constants.
    // =========================================================

    /**
     * JavaFX UI configuration constants.
     */
    public static final class UI {
        private UI() {}

        /** Application window title. */
        public static final String APP_TITLE = "LogCloud Studio";

        /** Application version string. */
        public static final String APP_VERSION = "1.0.0";

        /** Default window width in pixels. */
        public static final double DEFAULT_WINDOW_WIDTH  = 1400.0;

        /** Default window height in pixels. */
        public static final double DEFAULT_WINDOW_HEIGHT = 860.0;

        /** Minimum window width in pixels. */
        public static final double MIN_WINDOW_WIDTH  = 900.0;

        /** Minimum window height in pixels. */
        public static final double MIN_WINDOW_HEIGHT = 600.0;

        /**
         * Maximum number of rows shown in the Dashboard TableView
         * without virtualization override. JavaFX VirtualFlow
         * handles display-side virtualization; this limits
         * the ObservableList backing the table during live analysis.
         */
        public static final int MAX_TABLE_ROWS = 100_000;

        /** Progress bar update interval in milliseconds. */
        public static final long PROGRESS_UPDATE_INTERVAL_MS = 250L;

        /** Primary accent color for the dark theme. */
        public static final String COLOR_ACCENT     = "#6C63FF";

        /** Background color for the dark theme. */
        public static final String COLOR_BACKGROUND = "#1A1A2E";

        /** Card/panel background color. */
        public static final String COLOR_SURFACE    = "#16213E";

        /** Success indicator color. */
        public static final String COLOR_SUCCESS    = "#4CAF50";

        /** Warning indicator color. */
        public static final String COLOR_WARNING    = "#FFB74D";

        /** Error indicator color. */
        public static final String COLOR_ERROR      = "#EF5350";
    }

    // =========================================================
    // NESTED CLASS: Config
    // app.properties key constants.
    // =========================================================

    /**
     * Property key names for app.properties configuration file.
     * Used by ConfigManager for consistent property lookup.
     */
    public static final class Config {
        private Config() {}

        /** Property key: chunk size in bytes. */
        public static final String KEY_CHUNK_SIZE        = "memory.chunk.size.bytes";

        /** Property key: producer thread count. */
        public static final String KEY_PRODUCER_THREADS  = "concurrency.producer.threads";

        /** Property key: consumer thread count. */
        public static final String KEY_CONSUMER_THREADS  = "concurrency.consumer.threads";

        /** Property key: blocking queue capacity. */
        public static final String KEY_QUEUE_CAPACITY    = "concurrency.queue.capacity";

        /** Property key: max search results. */
        public static final String KEY_MAX_SEARCH_RESULTS= "search.max.results";

        /** Property key: default log format. */
        public static final String KEY_DEFAULT_FORMAT    = "parser.default.format";

        /** Property key: export directory path. */
        public static final String KEY_EXPORT_DIR        = "export.directory";

        /** Property key: UI dark mode enabled. */
        public static final String KEY_DARK_MODE         = "ui.dark.mode";

        /** Property key: max table rows. */
        public static final String KEY_MAX_TABLE_ROWS    = "ui.max.table.rows";

        /** Default app.properties resource filename. */
        public static final String PROPERTIES_FILE       = "app.properties";
    }
}
