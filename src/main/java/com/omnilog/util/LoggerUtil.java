package com.omnilog.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.function.Supplier;

/**
 * ============================================================
 * FILE         : LoggerUtil.java
 * PACKAGE      : com.omnilog.util
 * LOCATION     : src/main/java/com/omnilog/util/
 * LAYER        : Utility Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Centralized logging utility providing structured, context-rich
 *   log events across all application layers.
 *
 *   Key features beyond raw SLF4J:
 *     1. Lazy evaluation via Supplier<String> — message string is
 *        NOT constructed if the log level is disabled.
 *        Critical for high-frequency log statements inside
 *        Consumer parse loops (1B+ iterations on large files).
 *
 *     2. MDC (Mapped Diagnostic Context) helpers — automatically
 *        attach thread name, chunk index, and file name to every
 *        log event in the pipeline. Logback includes these in
 *        every log line for traceability.
 *
 *     3. Structured event logging methods — logPhaseStart(),
 *        logPhaseEnd(), logChunkProcessed() — produce consistent
 *        structured log events for benchmark and audit purposes.
 *
 *     4. Performance warning helpers — logSlowOperation() and
 *        logHighMemory() provide standardized threshold-based
 *        warnings used by PerformanceMonitor.
 *
 *   Usage pattern — obtain a logger per class:
 *   <pre>
 *     private static final Logger log = LoggerUtil.getLogger(MyClass.class);
 *   </pre>
 *   Then use either raw SLF4J methods on 'log', or the static
 *   utility methods in LoggerUtil for structured events.
 *
 * DESIGN PATTERN:
 *   Utility Class (static methods only) + Facade over SLF4J.
 *   The Facade is intentionally thin — it does not replace
 *   SLF4J but enhances it with application-specific conventions.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — handles only logging concerns.
 *   Open/Closed — new structured events added as new static methods
 *                 without changing existing code.
 *   Interface Segregation — callers use only the methods they need;
 *                           not forced to use a heavy interface.
 *
 * THREAD SAFETY:
 *   ✅ All methods are static and stateless (SLF4J loggers are
 *   thread-safe; MDC values are ThreadLocal per SLF4J spec).
 *   The MDC methods cleanupMdc() must be called on the same thread
 *   that called setMdc() — they operate on ThreadLocal state.
 *
 * MDC KEYS USED:
 *   "thread"     → current thread name (set by ExecutorManager)
 *   "chunkIndex" → current chunk being processed
 *   "fileName"   → short name of the file being analyzed
 *   "phase"      → current pipeline phase (PRODUCER/CONSUMER/STATS)
 *
 * PERFORMANCE CONSIDERATIONS:
 *   - getLogger() delegates directly to LoggerFactory — O(1) map lookup.
 *   - Supplier<String> variants avoid string concatenation when
 *     log level is disabled. Use these inside tight loops.
 *   - MDC.put() writes to a ThreadLocal map — O(1), no contention.
 * ============================================================
 */
public final class LoggerUtil {

    // =========================================================
    // MDC KEY CONSTANTS
    // Centralized so typos in key names cause compile errors,
    // not silent missing-context log events.
    // =========================================================

    /** MDC key for the current thread name. */
    public static final String MDC_THREAD     = "thread";

    /** MDC key for the chunk index being processed. */
    public static final String MDC_CHUNK      = "chunkIndex";

    /** MDC key for the source file name (short name only). */
    public static final String MDC_FILE       = "fileName";

    /** MDC key for the current pipeline phase. */
    public static final String MDC_PHASE      = "phase";

    // =========================================================
    // PIPELINE PHASE NAMES (used as MDC_PHASE values)
    // =========================================================
    public static final String PHASE_STARTUP    = "STARTUP";
    public static final String PHASE_LOAD       = "LOAD";
    public static final String PHASE_PRODUCE    = "PRODUCE";
    public static final String PHASE_CONSUME    = "CONSUME";
    public static final String PHASE_STATS      = "STATS";
    public static final String PHASE_SEARCH     = "SEARCH";
    public static final String PHASE_EXPORT     = "EXPORT";
    public static final String PHASE_SHUTDOWN   = "SHUTDOWN";

    // =========================================================
    // PRIVATE CONSTRUCTOR — utility class, no instances
    // =========================================================

    private LoggerUtil() {
        throw new UnsupportedOperationException("LoggerUtil is a utility class.");
    }

    // =========================================================
    // LOGGER FACTORY
    // =========================================================

    /**
     * Returns an SLF4J {@link Logger} for the given class.
     * The logger name will be the fully-qualified class name,
     * which maps to the Logback logger hierarchy in logback.xml.
     *
     * <p>Usage (declare as class-level static field):
     * <pre>
     *   private static final Logger log = LoggerUtil.getLogger(Consumer.class);
     * </pre>
     *
     * @param clazz the class requesting the logger
     * @return the SLF4J Logger instance, never null
     */
    public static Logger getLogger(Class<?> clazz) {
        return LoggerFactory.getLogger(clazz);
    }

    // =========================================================
    // LAZY LOGGING WRAPPERS
    //
    // Use these inside tight loops (Parser, Consumer) to avoid
    // the overhead of String.format() / concatenation when
    // the log level is disabled (e.g., TRACE disabled in prod).
    //
    // SLF4J does support lazy evaluation via Supplier in 2.x:
    //   log.debug(() -> "message: " + expensiveComputation());
    // These wrappers provide a consistent API for this pattern.
    // =========================================================

    /**
     * Logs a DEBUG message only if DEBUG level is enabled,
     * using a lazy Supplier to avoid string construction overhead.
     *
     * <p>Use inside Consumer.run() parse loops:
     * <pre>
     *   LoggerUtil.debugLazy(log, () -> "Parsed line " + lineNum + ": " + level);
     * </pre>
     *
     * @param logger   the logger instance
     * @param supplier lazy message supplier; called only if DEBUG enabled
     */
    public static void debugLazy(Logger logger, Supplier<String> supplier) {
        if (logger.isDebugEnabled()) {
            logger.debug(supplier.get());
        }
    }

    /**
     * Logs a TRACE message only if TRACE level is enabled,
     * using a lazy Supplier.
     *
     * @param logger   the logger instance
     * @param supplier lazy message supplier
     */
    public static void traceLazy(Logger logger, Supplier<String> supplier) {
        if (logger.isTraceEnabled()) {
            logger.trace(supplier.get());
        }
    }

    // =========================================================
    // MDC (MAPPED DIAGNOSTIC CONTEXT) HELPERS
    //
    // MDC values are stored in a ThreadLocal map inside SLF4J.
    // Logback's PatternLayout can reference them with %X{key}.
    // Example logback.xml pattern:
    //   %d{HH:mm:ss} [%X{phase}] [%X{chunkIndex}] %-5level %msg%n
    //
    // IMPORTANT: MDC values must be set AND cleaned up on the
    // same thread. Failure to clean up leaks values into other
    // tasks reusing the same thread pool thread.
    // =========================================================

    /**
     * Sets the MDC context for a pipeline Consumer thread.
     * Call at the start of Consumer.run() before processing begins.
     * Always pair with {@link #cleanupMdc()}.
     *
     * @param phase      the pipeline phase name (use PHASE_* constants)
     * @param chunkIndex the current chunk index being processed
     * @param fileName   the short name of the source file
     */
    public static void setConsumerMdc(String phase, int chunkIndex, String fileName) {
        MDC.put(MDC_THREAD, Thread.currentThread().getName());
        MDC.put(MDC_PHASE, phase);
        MDC.put(MDC_CHUNK, String.valueOf(chunkIndex));
        MDC.put(MDC_FILE, fileName);
    }

    /**
     * Sets the MDC context for a Producer thread.
     *
     * @param chunkIndex the chunk index being produced/enqueued
     * @param fileName   the short name of the source file
     */
    public static void setProducerMdc(int chunkIndex, String fileName) {
        MDC.put(MDC_THREAD, Thread.currentThread().getName());
        MDC.put(MDC_PHASE, PHASE_PRODUCE);
        MDC.put(MDC_CHUNK, String.valueOf(chunkIndex));
        MDC.put(MDC_FILE, fileName);
    }

    /**
     * Sets the MDC phase key for any thread.
     * Useful for labeling phases without setting other MDC keys.
     *
     * @param phase phase name (use PHASE_* constants)
     */
    public static void setPhase(String phase) {
        MDC.put(MDC_PHASE, phase);
        MDC.put(MDC_THREAD, Thread.currentThread().getName());
    }

    /**
     * Removes all OmniLog MDC keys from the current thread's context.
     * MUST be called in a finally block after setConsumerMdc()
     * or setProducerMdc() to prevent MDC leakage across thread-pool tasks.
     *
     * <p>Example:
     * <pre>
     *   LoggerUtil.setConsumerMdc(PHASE_CONSUME, chunkIndex, fileName);
     *   try {
     *       // ... process chunk ...
     *   } finally {
     *       LoggerUtil.cleanupMdc();
     *   }
     * </pre>
     */
    public static void cleanupMdc() {
        MDC.remove(MDC_THREAD);
        MDC.remove(MDC_PHASE);
        MDC.remove(MDC_CHUNK);
        MDC.remove(MDC_FILE);
    }

    // =========================================================
    // STRUCTURED EVENT LOGGING METHODS
    // Produces consistent, machine-parseable log lines for
    // benchmark reports and audit logs.
    // =========================================================

    /**
     * Logs the start of a pipeline phase with standardized format.
     * Output: INFO  [PHASE_START] phaseName — description
     *
     * @param logger      the logger instance
     * @param phaseName   name of the phase starting
     * @param description optional human-readable context
     */
    public static void logPhaseStart(Logger logger, String phaseName, String description) {
        logger.info("[PHASE_START] {} — {}", phaseName, description);
    }

    /**
     * Logs the end of a pipeline phase with elapsed time.
     * Output: INFO  [PHASE_END] phaseName — elapsedMs ms
     *
     * @param logger    the logger instance
     * @param phaseName name of the phase ending
     * @param elapsedMs elapsed time in milliseconds
     */
    public static void logPhaseEnd(Logger logger, String phaseName, long elapsedMs) {
        logger.info("[PHASE_END] {} — {}ms", phaseName, elapsedMs);
    }

    /**
     * Logs a chunk processing event (DEBUG level — high frequency).
     *
     * @param logger     the logger instance
     * @param chunkIndex the chunk index processed
     * @param sizeBytes  chunk size in bytes
     * @param linesFound number of log lines parsed from this chunk
     * @param elapsedMs  time taken to process this chunk
     */
    public static void logChunkProcessed(Logger logger, int chunkIndex,
                                          int sizeBytes, int linesFound,
                                          long elapsedMs) {
        if (logger.isDebugEnabled()) {
            logger.debug("[CHUNK_DONE] chunk={} size={}B lines={} elapsed={}ms",
                    chunkIndex, sizeBytes, linesFound, elapsedMs);
        }
    }

    /**
     * Logs a warning when an operation exceeds a performance threshold.
     * Used by PerformanceMonitor to flag slow chunks.
     *
     * @param logger       the logger instance
     * @param operationName description of the slow operation
     * @param elapsedMs    actual elapsed time
     * @param thresholdMs  threshold that was exceeded
     */
    public static void logSlowOperation(Logger logger, String operationName,
                                         long elapsedMs, long thresholdMs) {
        logger.warn("[SLOW_OP] {} took {}ms (threshold: {}ms)",
                operationName, elapsedMs, thresholdMs);
    }

    /**
     * Logs a warning when JVM heap usage exceeds a threshold.
     * Used by MemoryMonitor.
     *
     * @param logger          the logger instance
     * @param usedBytes       current heap used in bytes
     * @param maxBytes        max heap in bytes
     * @param thresholdPercent the % threshold exceeded
     */
    public static void logHighMemory(Logger logger, long usedBytes,
                                      long maxBytes, double thresholdPercent) {
        double percentUsed = (usedBytes * 100.0) / maxBytes;
        logger.warn("[HIGH_MEMORY] Heap usage {}% ({} MB used of {} MB max) — threshold: {}%",
                String.format("%.1f", percentUsed),
                usedBytes / (1024 * 1024),
                maxBytes / (1024 * 1024),
                String.format("%.1f", thresholdPercent));
    }

    /**
     * Logs an analysis completion summary at INFO level.
     *
     * @param logger            the logger instance
     * @param totalLines        total lines processed
     * @param parsedLines       successfully parsed lines
     * @param elapsedMs         total elapsed time
     * @param throughputLinesPs lines per second achieved
     */
    public static void logAnalysisComplete(Logger logger, long totalLines,
                                            long parsedLines, long elapsedMs,
                                            double throughputLinesPs) {
        logger.info("[ANALYSIS_COMPLETE] total={} parsed={} elapsed={}ms throughput={} lines/sec",
                totalLines, parsedLines, elapsedMs,
                String.format("%.0f", throughputLinesPs));
    }
}
