package com.omnilog.engine.concurrency;

import com.omnilog.engine.memory.ChunkReader;
import com.omnilog.engine.parser.LogParser;
import com.omnilog.engine.statistics.StatisticsCollector;
import com.omnilog.model.Chunk;
import com.omnilog.model.FileMetadata;
import com.omnilog.model.LogEntry;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ============================================================
 * FILE         : Consumer.java
 * PACKAGE      : com.omnilog.engine.concurrency
 * LOCATION     : src/main/java/com/omnilog/engine/concurrency/
 * LAYER        : Concurrency Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   The Consumer is the CPU-side worker of the Producer-Consumer
 *   pipeline. N Consumer instances run concurrently on the Consumer
 *   ThreadPoolExecutor. Each Consumer:
 *     1. Dequeues a Chunk from the BlockingQueueManager
 *     2. Converts the Chunk's bytes into log line strings via ChunkReader
 *     3. Parses each line into a LogEntry via the LogParser
 *     4. Feeds each LogEntry to the StatisticsCollector
 *     5. Checks for the Poison Pill sentinel → shuts down gracefully
 *
 *   EACH CONSUMER HAS ITS OWN:
 *   - ChunkReader instance (carries its own partial-line carry-over buffer
 *     and line number counter — NOT shared across consumers)
 *
 *   SHARED ACROSS ALL CONSUMERS (thread-safe):
 *   - BlockingQueueManager (ConcurrentLinkedQueue internals are thread-safe)
 *   - StatisticsCollector (AtomicLong + ConcurrentHashMap internally)
 *   - LogParser implementations (stateless, re-entrant, shared fine)
 *
 *   CHUNK ORDERING:
 *   Consumer threads process chunks in whatever order they arrive.
 *   This means log entries may be processed out of file order.
 *   StatisticsCollector handles this correctly because:
 *     - Counters (AtomicLong) are order-independent
 *     - Maps (ConcurrentHashMap) are order-independent
 *   The UI sorts entries by lineNumber for display.
 *
 * DESIGN PATTERN:
 *   Active Object — implements Runnable for submission to thread pool.
 *   Strategy — uses LogParser strategy for format-specific parsing.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — dequeues, decodes, parses, feeds stats.
 *   Dependency Inversion — depends on LogParser interface, not a
 *   concrete parser. The correct parser is injected by ExecutorManager.
 *
 * THREAD SAFETY:
 *   ✅ ChunkReader — per-instance (not shared)
 *   ✅ BlockingQueueManager — fully thread-safe
 *   ✅ StatisticsCollector — atomic operations only
 *   ✅ LogParser — stateless, safe to share
 *   ⚠️  Consumer.run() must run on exactly ONE thread per instance.
 *      Do NOT submit the same Consumer instance to multiple threads.
 *
 * SHUTDOWN:
 *   Consumer exits its loop when it dequeues a Poison Pill.
 *   It re-enqueues the Poison Pill to cascade shutdown to other
 *   Consumer threads, then counts down the completion latch.
 * ============================================================
 */
public class Consumer implements Runnable {

    private static final Logger log = LoggerUtil.getLogger(Consumer.class);

    // =========================================================
    // DEPENDENCIES (injected)
    // =========================================================

    /** Unique consumer ID within the pool (for logging/debugging). */
    private final int consumerId;

    /** Queue to dequeue chunks from. */
    private final BlockingQueueManager queueManager;

    /** Log format parser — shared, stateless. */
    private final LogParser logParser;

    /** Statistics aggregator — shared, thread-safe. */
    private final StatisticsCollector statisticsCollector;

    /** File metadata — for charset and filename in logs. */
    private final FileMetadata fileMetadata;

    /** Latch counted down when this consumer finishes. */
    private final CountDownLatch completionLatch;

    /** Optional callback to stream parsed entries back to the UI. */
    private java.util.function.Consumer<List<LogEntry>> entryCallback;

    // =========================================================
    // PER-INSTANCE STATE (not shared)
    // =========================================================

    /**
     * Per-consumer ChunkReader.
     * NOT shared across consumers — each consumer has its own
     * line carry-over buffer and line number counter.
     *
     * IMPORTANT: The line number tracking in ChunkReader is relative
     * to THIS consumer's chunks. Since consumers process chunks in
     * arbitrary order, line numbers across consumers may not be
     * sequential — the lineNumber embedded in each Chunk's fileOffset
     * is the source of truth for absolute positioning.
     */
    private final ChunkReader chunkReader;

    /** Set to true to request early termination. */
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    /** Set to true if a fatal error occurred. */
    private final AtomicBoolean hasError = new AtomicBoolean(false);

    /** The error that occurred, if any. */
    private volatile Exception consumerError = null;

    // =========================================================
    // METRICS (per-consumer)
    // =========================================================

    /** Total chunks processed by this consumer. */
    private final AtomicLong chunksProcessed = new AtomicLong(0L);

    /** Total lines parsed by this consumer. */
    private final AtomicLong linesProcessed = new AtomicLong(0L);

    /** Total parse failures encountered by this consumer. */
    private final AtomicLong parseFailures = new AtomicLong(0L);

    /** Nanosecond start time. */
    private volatile long startNanos = 0L;

    /** Nanosecond end time. */
    private volatile long endNanos = 0L;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a new Consumer instance.
     *
     * @param consumerId          unique identifier for this consumer (for logging)
     * @param queueManager        the shared blocking queue
     * @param logParser           the log parser to use (shared, stateless)
     * @param statisticsCollector the statistics aggregator (shared, thread-safe)
     * @param fileMetadata        metadata of the file being processed
     * @param completionLatch     latch to count down when this consumer finishes
     */
    public Consumer(int consumerId,
                    BlockingQueueManager queueManager,
                    LogParser logParser,
                    StatisticsCollector statisticsCollector,
                    FileMetadata fileMetadata,
                    CountDownLatch completionLatch) {
        this.consumerId           = consumerId;
        this.queueManager         = ValidationUtils.requireNonNull(queueManager, "queueManager");
        this.logParser            = ValidationUtils.requireNonNull(logParser, "logParser");
        this.statisticsCollector  = ValidationUtils.requireNonNull(statisticsCollector, "statisticsCollector");
        this.fileMetadata         = ValidationUtils.requireNonNull(fileMetadata, "fileMetadata");
        this.completionLatch      = ValidationUtils.requireNonNull(completionLatch, "completionLatch");

        // Each consumer gets its own ChunkReader — NOT shared
        Charset charset = fileMetadata.getCharset() != null
                ? fileMetadata.getCharset()
                : StandardCharsets.UTF_8;
        this.chunkReader = new ChunkReader(charset);
    }

    // =========================================================
    // RUNNABLE: run()
    //
    // MAIN CONSUMER LOOP:
    //   loop:
    //     chunk = queue.dequeue()     // blocks until available
    //     if (chunk == POISON_PILL):
    //       queue.enqueue(POISON_PILL) // cascade to next consumer
    //       break
    //     lines = chunkReader.readLines(chunk)
    //     for each line:
    //       entry = logParser.parseLine(line)
    //       statisticsCollector.accept(entry)
    //   completionLatch.countDown()
    // =========================================================

    @Override
    public void run() {
        LoggerUtil.setConsumerMdc(LoggerUtil.PHASE_CONSUME, 0, fileMetadata.getFileName());
        startNanos = System.nanoTime();

        log.info("Consumer-{} started.", consumerId);

        try {
            processChunks();
        } catch (InterruptedException e) {
            log.warn("Consumer-{} interrupted.", consumerId);
            Thread.currentThread().interrupt();
            hasError.set(true);
            consumerError = e;
        } catch (Exception e) {
            log.error("Consumer-{} unexpected error: {}", consumerId, e.getMessage(), e);
            hasError.set(true);
            consumerError = e;
        } finally {
            endNanos = System.nanoTime();
            completionLatch.countDown();
            log.info("Consumer-{} finished: chunks={}, lines={}, failures={}, elapsed={}ms",
                    consumerId, chunksProcessed.get(), linesProcessed.get(),
                    parseFailures.get(), getElapsedMs());
            LoggerUtil.cleanupMdc();
        }
    }

    // =========================================================
    // PRIVATE HELPERS
    // =========================================================

    /**
     * The main processing loop. Runs until a Poison Pill is dequeued
     * or cancellation is requested.
     *
     * @throws InterruptedException if interrupted while dequeuing
     */
    private void processChunks() throws InterruptedException {
        while (!cancelled.get()) {
            // Dequeue next chunk — blocks if queue is empty
            Chunk chunk = queueManager.dequeue();

            // =====================================================
            // POISON PILL CHECK — must be before processing
            // =====================================================
            if (chunk.isPoisonPill()) {
                log.debug("Consumer-{} received POISON_PILL — shutting down.", consumerId);
                // Re-enqueue for the next consumer in the pool
                queueManager.enqueue(chunk);
                break;
            }

            // =====================================================
            // PROCESS CHUNK
            // =====================================================
            long chunkStart = System.nanoTime();
            LoggerUtil.setConsumerMdc(LoggerUtil.PHASE_CONSUME,
                    chunk.getChunkIndex(), fileMetadata.getFileName());

            try {
                processChunk(chunk);
            } catch (Exception e) {
                log.warn("Consumer-{} error processing chunk {}: {}",
                        consumerId, chunk.getChunkIndex(), e.getMessage());
                parseFailures.incrementAndGet();
                // Continue to next chunk — don't stop the pipeline for one bad chunk
            }

            long chunkElapsedMs = (System.nanoTime() - chunkStart) / 1_000_000L;
            chunksProcessed.incrementAndGet();

            // Warn if a chunk took surprisingly long
            if (chunkElapsedMs > 10_000) { // > 10 seconds
                LoggerUtil.logSlowOperation(log,
                        "Consumer-" + consumerId + " chunk " + chunk.getChunkIndex(),
                        chunkElapsedMs, 10_000L);
            }
        }
    }

    /**
     * Processes a single chunk:
     * 1. Converts bytes to line strings via ChunkReader
     * 2. Parses each line into a LogEntry via LogParser
     * 3. Feeds each LogEntry to StatisticsCollector
     *
     * @param chunk the chunk to process
     */
    private void processChunk(Chunk chunk) {
        // Convert raw bytes to line strings (handles partial lines, encodings)
        List<ChunkReader.LineRecord> lines = chunkReader.readLines(chunk);
        List<LogEntry> chunkEntries = new java.util.ArrayList<>(lines.size());

        for (ChunkReader.LineRecord lineRecord : lines) {
            // Skip blank lines — don't waste parse cycles on empty lines
            if (lineRecord.isBlank()) {
                statisticsCollector.countBlankLine();
                linesProcessed.incrementAndGet();
                continue;
            }

            // Parse the line into a structured LogEntry
            LogEntry entry = logParser.parseLine(
                    lineRecord.lineContent(),
                    lineRecord.lineNumber(),
                    lineRecord.byteOffset());

            if (entry != null) {
                // Feed to statistics collector (atomic operations — thread-safe)
                statisticsCollector.accept(entry);
                chunkEntries.add(entry);
            } else {
                // Parser returned null — line was unparseable
                statisticsCollector.countUnparseable(lineRecord.lineContent());
                parseFailures.incrementAndGet();
            }

            linesProcessed.incrementAndGet();
        }

        // Stream entries back to UI if callback is registered
        if (entryCallback != null && !chunkEntries.isEmpty()) {
            entryCallback.accept(chunkEntries);
        }
    }

    /**
     * Sets a callback to receive parsed LogEntry batches as they are completed.
     *
     * @param callback the entry consumer
     */
    public void setEntryCallback(java.util.function.Consumer<List<LogEntry>> callback) {
        this.entryCallback = callback;
    }

    // =========================================================
    // CONTROL
    // =========================================================

    /**
     * Requests cancellation of this consumer.
     * The consumer will stop after the current chunk is processed.
     */
    public void cancel() {
        log.info("Consumer-{} cancellation requested.", consumerId);
        cancelled.set(true);
    }

    // =========================================================
    // RESULT ACCESSORS
    // =========================================================

    /** @return true if consumer completed without errors */
    public boolean isSuccessful() { return !hasError.get() && !cancelled.get(); }

    /** @return true if consumer encountered a fatal error */
    public boolean hasError() { return hasError.get(); }

    /** @return the error that caused this consumer to fail, or null */
    public Exception getConsumerError() { return consumerError; }

    /** @return total chunks processed by this consumer */
    public long getChunksProcessed() { return chunksProcessed.get(); }

    /** @return total lines processed by this consumer */
    public long getLinesProcessed() { return linesProcessed.get(); }

    /** @return total parse failures encountered */
    public long getParseFailures() { return parseFailures.get(); }

    /** @return this consumer's unique ID */
    public int getConsumerId() { return consumerId; }

    /**
     * @return elapsed processing time in milliseconds, or -1 if not started
     */
    public long getElapsedMs() {
        if (startNanos == 0L) return -1L;
        long end = endNanos > 0L ? endNanos : System.nanoTime();
        return (end - startNanos) / 1_000_000L;
    }

    /**
     * @return lines processed per second (throughput for this consumer)
     */
    public double getLinesPerSecond() {
        long elapsed = getElapsedMs();
        if (elapsed <= 0) return 0.0;
        return (linesProcessed.get() * 1000.0) / elapsed;
    }
}
