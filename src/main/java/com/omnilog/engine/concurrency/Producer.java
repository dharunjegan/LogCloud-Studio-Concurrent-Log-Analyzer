package com.omnilog.engine.concurrency;

import com.omnilog.engine.memory.MemoryMappedFileReader;
import com.omnilog.model.Chunk;
import com.omnilog.model.FileMetadata;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ============================================================
 * FILE         : Producer.java
 * PACKAGE      : com.omnilog.engine.concurrency
 * LOCATION     : src/main/java/com/omnilog/engine/concurrency/
 * LAYER        : Concurrency Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   The Producer is the I/O-side worker of the Producer-Consumer
 *   pipeline. It runs on the Producer thread pool and is responsible
 *   for:
 *     1. Iterating through all chunks of the memory-mapped file
 *     2. Enqueuing each Chunk into the BlockingQueueManager
 *     3. After all chunks are enqueued, injecting Poison Pills to
 *        signal all Consumer threads to shut down gracefully
 *     4. Signaling via CompletionLatch that production is done
 *
 *   PRODUCER-CONSUMER PIPELINE OVERVIEW:
 *
 *     MemoryMappedFileReader
 *           │ mapNextChunk()
 *           ▼
 *        Producer.run()
 *           │ enqueue(chunk)
 *           ▼
 *     BlockingQueueManager ───► [BACKPRESSURE if full]
 *           │ dequeue()
 *           ▼
 *        Consumer.run()
 *           │ ChunkReader.readLines() + LogParser.parse()
 *           ▼
 *     StatisticsCollector.merge()
 *
 *   SINGLE vs. MULTI-PRODUCER:
 *   Memory-mapped file reading is fundamentally sequential at the
 *   MemoryMappedFileReader level (nextChunkOffset is not thread-safe).
 *   Therefore, we use a SINGLE Producer instance with ONE execution
 *   thread. The concurrency benefit comes from the CONSUMER side.
 *   Adding more producers would require partitioning the file into
 *   N equal regions — a more complex design not needed here.
 *
 * DESIGN PATTERN:
 *   Active Object / Command Pattern — implements Runnable for
 *   submission to the Producer ThreadPoolExecutor.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only reads chunks and enqueues them.
 *   Dependency Inversion — depends on MemoryMappedFileReader and
 *   BlockingQueueManager abstractions, not concrete implementations.
 *
 * THREAD SAFETY:
 *   ✅ AtomicBoolean/AtomicLong for shared state.
 *   ✅ The MemoryMappedFileReader instance MUST NOT be accessed
 *      from Consumer threads — Producer owns it exclusively.
 *   ✅ BlockingQueueManager is fully thread-safe.
 *
 * SHUTDOWN PROTOCOL:
 *   1. Normal: Producer finishes all chunks → injects Poison Pills
 *   2. Cancelled: cancel() is called → stop flag set → loop exits
 *      → Poison Pills still injected to unblock Consumer threads
 *   3. Error: IOException → error recorded → Poison Pills injected
 *      → ExecutorManager reads hasError() and propagates exception
 *
 * MEMORY CONSIDERATIONS:
 *   Producer holds no chunk data in heap — it passes the read-only
 *   ByteBuffer reference from MemoryMappedFileReader to the queue.
 *   The actual data is in the OS page cache (native memory).
 * ============================================================
 */
public class Producer implements Runnable {

    private static final Logger log = LoggerUtil.getLogger(Producer.class);

    // =========================================================
    // DEPENDENCIES
    // =========================================================

    /** The file reader providing chunks one at a time. */
    private final MemoryMappedFileReader fileReader;

    /** The queue where produced chunks are placed. */
    private final BlockingQueueManager queueManager;

    /** Number of Consumer threads — determines how many Poison Pills to inject. */
    private final int consumerCount;

    /** Latch signaled when production is complete (success or error). */
    private final CountDownLatch completionLatch;

    // =========================================================
    // STATE
    // =========================================================

    /** Set to true to request early cancellation of production. */
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    /** Set to true if an error occurred during production. */
    private final AtomicBoolean hasError = new AtomicBoolean(false);

    /** The exception that caused production to fail, if any. */
    private volatile Exception productionError = null;

    /** Total number of chunks produced and enqueued. */
    private final AtomicLong chunksProduced = new AtomicLong(0L);

    /** Total bytes produced (sum of chunk sizes). */
    private final AtomicLong bytesProduced = new AtomicLong(0L);

    /** Start time in nanoseconds for throughput calculation. */
    private volatile long startNanos = 0L;

    /** End time in nanoseconds. */
    private volatile long endNanos = 0L;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a new Producer.
     *
     * @param fileReader      the memory-mapped file reader (must be open)
     * @param queueManager    the queue to enqueue chunks into
     * @param consumerCount   number of consumer threads to signal on completion
     * @param completionLatch latch to count down when production is done
     * @throws NullPointerException if any parameter is null
     */
    public Producer(MemoryMappedFileReader fileReader,
                    BlockingQueueManager queueManager,
                    int consumerCount,
                    CountDownLatch completionLatch) {
        this.fileReader       = ValidationUtils.requireNonNull(fileReader, "fileReader");
        this.queueManager     = ValidationUtils.requireNonNull(queueManager, "queueManager");
        this.consumerCount    = ValidationUtils.requirePositive(consumerCount, "consumerCount");
        this.completionLatch  = ValidationUtils.requireNonNull(completionLatch, "completionLatch");
    }

    // =========================================================
    // RUNNABLE: run()
    //
    // This method is submitted to the Producer ThreadPoolExecutor
    // and runs on a dedicated "omnilog-producer-N" thread.
    //
    // ALGORITHM:
    //   while (fileReader.hasMoreChunks() && !cancelled) {
    //       chunk = fileReader.mapNextChunk()
    //       queueManager.enqueue(chunk)   // blocks if queue full
    //       chunksProduced++
    //   }
    //   queueManager.signalConsumersToStop(consumerCount) // inject poison pills
    //   completionLatch.countDown()
    // =========================================================

    @Override
    public void run() {
        LoggerUtil.setProducerMdc(0, getFileName());
        startNanos = System.nanoTime();

        log.info("Producer started. File: {}, Consumers: {}",
                getFileName(), consumerCount);

        try {
            produceChunks();
        } catch (InterruptedException e) {
            log.warn("Producer interrupted — stopping chunk production.");
            Thread.currentThread().interrupt();
            hasError.set(true);
            productionError = e;
        } catch (IOException e) {
            log.error("Producer I/O error: {} — stopping chunk production.", e.getMessage(), e);
            hasError.set(true);
            productionError = e;
        } catch (Exception e) {
            log.error("Unexpected Producer error: {}", e.getMessage(), e);
            hasError.set(true);
            productionError = e;
        } finally {
            endNanos = System.nanoTime();
            injectPoisonPills();
            completionLatch.countDown();
            LoggerUtil.cleanupMdc();
        }
    }

    // =========================================================
    // PRIVATE HELPERS
    // =========================================================

    /**
     * The main production loop.
     * Reads chunks from the file reader and enqueues them.
     *
     * @throws IOException          if mapping a chunk fails
     * @throws InterruptedException if interrupted while enqueuing
     */
    private void produceChunks() throws IOException, InterruptedException {
        int chunkIndex = 0;

        while (fileReader.hasMoreChunks() && !cancelled.get()) {
            Chunk chunk = fileReader.mapNextChunk();
            chunkIndex = chunk.getChunkIndex();

            // Update MDC with current chunk index for logging context
            LoggerUtil.setProducerMdc(chunkIndex, getFileName());

            // Enqueue — this blocks if the queue is full (backpressure)
            queueManager.enqueue(chunk);

            chunksProduced.incrementAndGet();
            bytesProduced.addAndGet(chunk.getSizeBytes());

            LoggerUtil.traceLazy(log, () ->
                    "Enqueued chunk " + chunk.getChunkIndex() +
                    " (" + chunk.getSizeBytes() + " bytes). " +
                    "Queue: " + queueManager.getCurrentSize() + "/" + queueManager.getCapacity());
        }

        if (cancelled.get()) {
            log.info("Producer cancelled after {} chunks.", chunksProduced.get());
        } else {
            log.info("Producer complete: {} chunks, {} bytes enqueued in {}ms.",
                    chunksProduced.get(),
                    bytesProduced.get(),
                    getElapsedMs());
        }
    }

    /**
     * Injects Poison Pills into the queue to signal all Consumer
     * threads to shut down. Called in the finally block, ensuring
     * it runs even if production was cancelled or errored.
     *
     * <p>Without Poison Pills, Consumer threads would block forever
     * on queue.take() after the Producer finishes.
     */
    private void injectPoisonPills() {
        try {
            log.debug("Injecting {} POISON_PILL(s) for {} consumer(s).",
                    consumerCount, consumerCount);
            queueManager.signalConsumersToStop(consumerCount);
        } catch (InterruptedException e) {
            log.warn("Interrupted while injecting Poison Pills. " +
                    "Some consumers may block indefinitely.");
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Returns the short file name for logging context.
     */
    private String getFileName() {
        FileMetadata metadata = fileReader.getFileMetadata();
        return metadata != null ? metadata.getFileName() : "unknown";
    }

    /**
     * Returns a FileMetadata reference.
     * Added private helper to avoid direct import coupling.
     */
    private com.omnilog.model.FileMetadata getFileMetadata() {
        return fileReader.getFileMetadata();
    }

    // =========================================================
    // CONTROL
    // =========================================================

    /**
     * Requests cancellation of chunk production.
     * The Producer will stop after the current enqueue() returns.
     * Poison Pills are always injected to unblock consumers.
     */
    public void cancel() {
        log.info("Production cancellation requested.");
        cancelled.set(true);
    }

    // =========================================================
    // RESULT ACCESSORS (called after production completes)
    // =========================================================

    /**
     * Returns true if production completed without errors and was not cancelled.
     *
     * @return true if successful
     */
    public boolean isSuccessful() {
        return !hasError.get() && !cancelled.get();
    }

    /**
     * Returns true if an error occurred during production.
     *
     * @return true if errored
     */
    public boolean hasError() {
        return hasError.get();
    }

    /**
     * Returns the exception that caused production to fail, if any.
     * Returns null if no error occurred.
     *
     * @return the production error, or null
     */
    public Exception getProductionError() {
        return productionError;
    }

    /**
     * Returns the total number of chunks produced and enqueued.
     *
     * @return chunk count
     */
    public long getChunksProduced() {
        return chunksProduced.get();
    }

    /**
     * Returns the total bytes produced (sum of all chunk sizes).
     *
     * @return bytes produced
     */
    public long getBytesProduced() {
        return bytesProduced.get();
    }

    /**
     * Returns the elapsed production time in milliseconds.
     * Returns -1 if production has not started.
     *
     * @return elapsed time in ms, or -1
     */
    public long getElapsedMs() {
        if (startNanos == 0L) return -1L;
        long end = endNanos > 0L ? endNanos : System.nanoTime();
        return (end - startNanos) / 1_000_000L;
    }

    /**
     * Returns the production throughput in bytes per second.
     * Returns 0.0 if not yet available.
     *
     * @return bytes/second
     */
    public double getThroughputBytesPerSecond() {
        long elapsedMs = getElapsedMs();
        if (elapsedMs <= 0) return 0.0;
        return (bytesProduced.get() * 1000.0) / elapsedMs;
    }
}
