package com.omnilog.engine.concurrency;

import com.omnilog.config.AppConfig;
import com.omnilog.config.Constants;
import com.omnilog.model.Chunk;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ============================================================
 * FILE         : BlockingQueueManager.java
 * PACKAGE      : com.omnilog.engine.concurrency
 * LOCATION     : src/main/java/com/omnilog/engine/concurrency/
 * LAYER        : Concurrency Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Manages the bounded {@link LinkedBlockingQueue}<{@link Chunk}>
 *   that forms the communication channel between Producer and
 *   Consumer threads in the pipeline.
 *
 *   This class wraps the raw BlockingQueue with:
 *     1. Backpressure instrumentation (tracks producer block events)
 *     2. Saturation metrics (peak queue size, total enqueued/dequeued)
 *     3. Poison Pill injection for graceful consumer shutdown
 *     4. Timeout-based enqueue to detect slow consumers
 *
 *   THE ROLE OF THIS QUEUE IN THE PIPELINE:
 *
 *     [Producer Thread(s)]           [Consumer Thread(s)]
 *           │                                │
 *           │  enqueue(chunk) ─────────►  dequeue()
 *           │                                │
 *     ◄─── blocks if queue full        processes chunk
 *           │                                │
 *      (backpressure)               updates statistics
 *
 *   WHY BOUNDED?
 *   The queue capacity is bounded at 200 chunks (default).
 *   With 64MB chunks, 200 queued chunks = 12.8 GB of native memory
 *   potentially mapped (though most will be in OS page cache,
 *   not JVM heap). The bound provides NATURAL BACKPRESSURE:
 *   if consumers fall behind, producers BLOCK at enqueue() rather
 *   than consuming unbounded memory. This is the fundamental
 *   memory-safety guarantee of the Producer-Consumer design.
 *
 * DESIGN PATTERN:
 *   Decorator — wraps LinkedBlockingQueue with metrics.
 *   Facade — hides BlockingQueue complexity from Producer/Consumer.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only manages queue operations + metrics.
 *   Open/Closed — new queue metrics added without changing Producer.
 *
 * THREAD SAFETY:
 *   ✅ LinkedBlockingQueue is fully thread-safe (uses internal lock).
 *   ✅ All metrics use AtomicLong/AtomicInteger.
 *   ✅ enqueue() / dequeue() can be called concurrently from multiple
 *      producer and consumer threads with no additional locking.
 * ============================================================
 */
public class BlockingQueueManager {

    private static final Logger log = LoggerUtil.getLogger(BlockingQueueManager.class);

    // =========================================================
    // THE QUEUE
    // =========================================================

    /**
     * The bounded blocking queue linking producers and consumers.
     * LinkedBlockingQueue uses two internal locks (head lock and
     * tail lock) for higher throughput than ArrayBlockingQueue
     * (which uses a single lock).
     */
    private final LinkedBlockingQueue<Chunk> queue;

    /** The configured maximum capacity. */
    private final int capacity;

    // =========================================================
    // METRICS (all thread-safe via Atomic)
    // =========================================================

    /** Total number of chunks successfully enqueued. */
    private final AtomicLong totalEnqueued = new AtomicLong(0L);

    /** Total number of chunks successfully dequeued. */
    private final AtomicLong totalDequeued = new AtomicLong(0L);

    /**
     * Number of times a producer blocked waiting for queue space.
     * High value → consumers are slower than producers → tune consumer count.
     */
    private final AtomicLong producerBlockCount = new AtomicLong(0L);

    /**
     * Peak queue size observed during the analysis run.
     * High value → producers frequently outpace consumers.
     */
    private final AtomicInteger peakQueueSize = new AtomicInteger(0);

    /** Total number of poison pill tokens enqueued. */
    private final AtomicInteger poisonPillsEnqueued = new AtomicInteger(0);

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a BlockingQueueManager with the capacity from AppConfig.
     *
     * @param config application runtime configuration
     * @throws NullPointerException if config is null
     */
    public BlockingQueueManager(AppConfig config) {
        ValidationUtils.requireNonNull(config, "config");
        this.capacity = config.getBlockingQueueCapacity();
        this.queue    = new LinkedBlockingQueue<>(this.capacity);
        log.info("BlockingQueueManager initialized: capacity={}", this.capacity);
    }

    /**
     * Package-private constructor for testing — allows specifying capacity directly.
     *
     * @param capacity the queue capacity to use in tests
     */
    BlockingQueueManager(int capacity) {
        ValidationUtils.requirePositive(capacity, "capacity");
        this.capacity = capacity;
        this.queue    = new LinkedBlockingQueue<>(capacity);
    }

    // =========================================================
    // PRODUCER OPERATIONS
    // =========================================================

    /**
     * Enqueues a chunk, blocking if the queue is full (backpressure).
     *
     * <p>This is the primary enqueue method used by the Producer thread.
     * If the queue is full, this method BLOCKS the producer until a
     * consumer dequeues a chunk — providing natural memory backpressure.
     *
     * <p>The block duration is instrumented: if blocking exceeds 1 second,
     * a debug log is emitted. {@link #producerBlockCount} is incremented
     * on every call regardless of block duration.
     *
     * @param chunk the chunk to enqueue; must not be null
     * @throws InterruptedException  if the producer thread is interrupted while waiting
     * @throws NullPointerException  if chunk is null (BlockingQueue contract)
     */
    public void enqueue(Chunk chunk) throws InterruptedException {
        ValidationUtils.requireNonNull(chunk, "chunk");

        // Try non-blocking put first — fast path when queue has space
        boolean enqueued = queue.offer(chunk);

        if (!enqueued) {
            // Queue is full — producer must block (backpressure triggered)
            producerBlockCount.incrementAndGet();
            long blockStart = System.currentTimeMillis();

            LoggerUtil.debugLazy(log, () ->
                    "Producer blocking: queue is full (" + queue.size() + "/" + capacity +
                    "). Consumers may be slow.");

            // Blocking put — waits until a consumer makes space
            queue.put(chunk);

            long blockMs = System.currentTimeMillis() - blockStart;
            if (blockMs > 1000) {
                LoggerUtil.logSlowOperation(log, "Producer queue enqueue", blockMs, 1000L);
            }
        }

        long enqueueCount = totalEnqueued.incrementAndGet();

        // Track peak queue size (update only if new size > current peak)
        int currentSize = queue.size();
        peakQueueSize.updateAndGet(prev -> Math.max(prev, currentSize));

        LoggerUtil.traceLazy(log, () ->
                "Enqueued chunk " + (chunk.isPoisonPill() ? "POISON_PILL" : chunk.getChunkIndex()) +
                ". Queue: " + queue.size() + "/" + capacity);
    }

    /**
     * Attempts to enqueue a chunk within the given timeout.
     * Returns false if the queue did not have space within the timeout.
     * Use this in cases where blocking indefinitely is not acceptable.
     *
     * @param chunk         the chunk to enqueue
     * @param timeout       maximum wait time
     * @param unit          time unit for timeout
     * @return true if successfully enqueued within timeout
     * @throws InterruptedException if interrupted while waiting
     */
    public boolean offerWithTimeout(Chunk chunk, long timeout, TimeUnit unit)
            throws InterruptedException {
        ValidationUtils.requireNonNull(chunk, "chunk");
        boolean offered = queue.offer(chunk, timeout, unit);
        if (offered) {
            totalEnqueued.incrementAndGet();
        } else {
            log.warn("Chunk could not be enqueued within {}{}. Queue size: {}/{}",
                    timeout, unit, queue.size(), capacity);
        }
        return offered;
    }

    // =========================================================
    // CONSUMER OPERATIONS
    // =========================================================

    /**
     * Dequeues the next chunk, blocking until one is available.
     *
     * <p>This is the primary dequeue method used by Consumer threads
     * in their main processing loop:
     * <pre>
     *   while (true) {
     *       Chunk chunk = queueManager.dequeue();
     *       if (chunk.isPoisonPill()) {
     *           queueManager.enqueue(chunk); // re-enqueue for other consumers
     *           break;
     *       }
     *       process(chunk);
     *   }
     * </pre>
     *
     * @return the next available chunk (may be POISON_PILL)
     * @throws InterruptedException if the consumer thread is interrupted
     */
    public Chunk dequeue() throws InterruptedException {
        Chunk chunk = queue.take();
        totalDequeued.incrementAndGet();

        LoggerUtil.traceLazy(log, () ->
                "Dequeued chunk: " + (chunk.isPoisonPill() ? "POISON_PILL" :
                        "index=" + chunk.getChunkIndex()) +
                ". Queue remaining: " + queue.size());

        return chunk;
    }

    // =========================================================
    // POISON PILL INJECTION
    // =========================================================

    /**
     * Enqueues one Poison Pill per consumer thread to signal graceful shutdown.
     * The Producer calls this after all real chunks have been enqueued.
     *
     * <p>Each Consumer thread will:
     * <ol>
     *   <li>Dequeue a POISON_PILL</li>
     *   <li>Re-enqueue it for other consumers</li>
     *   <li>Exit its processing loop</li>
     * </ol>
     *
     * <p>This guarantees EVERY consumer thread receives exactly one
     * shutdown signal, even under concurrent dequeue.
     *
     * @param consumerCount the number of Consumer threads that need to be signaled
     * @throws InterruptedException if interrupted while enqueueing
     */
    public void signalConsumersToStop(int consumerCount) throws InterruptedException {
        ValidationUtils.requirePositive(consumerCount, "consumerCount");
        log.info("Injecting {} POISON_PILL tokens to signal {} consumer(s) to stop.",
                consumerCount, consumerCount);

        for (int i = 0; i < consumerCount; i++) {
            queue.put(Chunk.POISON_PILL);
            poisonPillsEnqueued.incrementAndGet();
        }
    }

    // =========================================================
    // STATE & METRICS
    // =========================================================

    /**
     * Returns the current number of chunks in the queue.
     * Represents the "backlog" — chunks waiting to be consumed.
     *
     * @return current queue size
     */
    public int getCurrentSize() { return queue.size(); }

    /** @return configured maximum queue capacity */
    public int getCapacity() { return capacity; }

    /** @return number of chunks remaining until queue is full */
    public int getRemainingCapacity() { return queue.remainingCapacity(); }

    /** @return total chunks enqueued since initialization */
    public long getTotalEnqueued() { return totalEnqueued.get(); }

    /** @return total chunks dequeued since initialization */
    public long getTotalDequeued() { return totalDequeued.get(); }

    /**
     * Returns the number of times a producer blocked waiting for
     * queue space. Indicates backpressure activation frequency.
     *
     * @return producer block count
     */
    public long getProducerBlockCount() { return producerBlockCount.get(); }

    /**
     * Returns the peak queue size observed during the analysis run.
     * A high value relative to capacity indicates producers frequently
     * outpace consumers.
     *
     * @return peak queue size
     */
    public int getPeakQueueSize() { return peakQueueSize.get(); }

    /** @return number of poison pill tokens injected */
    public int getPoisonPillsEnqueued() { return poisonPillsEnqueued.get(); }

    /**
     * Returns true if all enqueued chunks have been consumed.
     * Used by ExecutorManager to detect clean pipeline completion.
     *
     * @return true if totalDequeued == totalEnqueued (excluding poison pills)
     */
    public boolean isDrained() {
        return queue.isEmpty() && totalDequeued.get() >= totalEnqueued.get();
    }

    /**
     * Clears the queue and resets all metrics.
     * Called between analysis runs to ensure clean state.
     */
    public void reset() {
        queue.clear();
        totalEnqueued.set(0L);
        totalDequeued.set(0L);
        producerBlockCount.set(0L);
        peakQueueSize.set(0);
        poisonPillsEnqueued.set(0);
        log.info("BlockingQueueManager reset to initial state.");
    }

    /**
     * Logs a summary of queue metrics at INFO level.
     * Called by ExecutorManager at the end of analysis.
     */
    public void logSummary() {
        log.info("Queue summary: capacity={}, totalEnqueued={}, totalDequeued={}, " +
                "peakSize={}, producerBlocks={}, poisonPills={}",
                capacity, totalEnqueued.get(), totalDequeued.get(),
                peakQueueSize.get(), producerBlockCount.get(), poisonPillsEnqueued.get());
    }

    @Override
    public String toString() {
        return "BlockingQueueManager{size=" + queue.size() +
                "/" + capacity + ", enqueued=" + totalEnqueued.get() +
                ", dequeued=" + totalDequeued.get() + "}";
    }
}
