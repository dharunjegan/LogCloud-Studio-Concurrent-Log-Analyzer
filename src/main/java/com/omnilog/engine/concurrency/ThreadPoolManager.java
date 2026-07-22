package com.omnilog.engine.concurrency;

import com.omnilog.config.AppConfig;
import com.omnilog.config.Constants;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ============================================================
 * FILE         : ThreadPoolManager.java
 * PACKAGE      : com.omnilog.engine.concurrency
 * LOCATION     : src/main/java/com/omnilog/engine/concurrency/
 * LAYER        : Concurrency Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Factory and lifecycle manager for the application's
 *   ThreadPoolExecutor instances.
 *
 *   Creates two distinct thread pools with carefully chosen
 *   configurations:
 *
 *   1. PRODUCER POOL (I/O-bound):
 *      - Fixed size: 2 threads (configurable)
 *      - Task queue: SynchronousQueue (no buffering — one producer
 *        runs at a time per available slot)
 *      - Rejection policy: CallerRunsPolicy (blocks the submitter
 *        if pool is full — acts as natural backpressure)
 *      - Thread names: "omnilog-producer-N"
 *      - Daemon: false (must complete before JVM exit)
 *
 *   2. CONSUMER POOL (CPU-bound):
 *      - Fixed size: N-2 CPU cores (configurable)
 *      - Task queue: Shared BlockingQueue<Chunk> from
 *        BlockingQueueManager (NOT an internal queue)
 *      - Thread names: "omnilog-consumer-N"
 *      - Daemon: false
 *
 * WHY SEPARATE POOLS?
 *   - I/O threads and CPU threads have different resource profiles.
 *     Mixing them causes CPU threads to stall waiting for I/O.
 *   - Allows independent scaling: more CPU cores → more consumers,
 *     without changing producer count (I/O is the bottleneck).
 *   - Simplifies shutdown: drain producers first, then consumers.
 *
 * DESIGN PATTERN:
 *   Factory Method — createProducerPool() and createConsumerPool()
 *   produce correctly configured ThreadPoolExecutor instances.
 *
 *   Named Thread Factory — custom ThreadFactory assigns readable
 *   names visible in thread dumps, profilers, and monitoring tools.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only creates/configures thread pools.
 *   Open/Closed — new pool types added as new factory methods.
 *
 * THREAD SAFETY:
 *   ✅ ThreadPoolExecutor is fully thread-safe after construction.
 *   ✅ AtomicInteger thread counters are thread-safe.
 *   Each pool instance created here is independent.
 * ============================================================
 */
public class ThreadPoolManager {

    private static final Logger log = LoggerUtil.getLogger(ThreadPoolManager.class);

    /** Runtime configuration source. */
    private final AppConfig config;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Constructs a ThreadPoolManager with the given configuration.
     *
     * @param config application runtime configuration
     * @throws NullPointerException if config is null
     */
    public ThreadPoolManager(AppConfig config) {
        this.config = ValidationUtils.requireNonNull(config, "config");
    }

    // =========================================================
    // PRODUCER POOL FACTORY
    // =========================================================

    /**
     * Creates and returns a thread pool for Producer threads.
     *
     * <p>Configuration rationale:
     * <ul>
     *   <li>core = max = producerThreadCount (fixed pool — no idle thread overhead)</li>
     *   <li>SynchronousQueue: no internal buffering. If all producer slots are busy,
     *       the submitter blocks. This is fine — the Producer loop is sequential.</li>
     *   <li>CallerRunsPolicy: if pool saturated (shouldn't happen with fixed pool
     *       and sequential submission), the caller runs the task directly.</li>
     *   <li>keepAliveTime=0: irrelevant for fixed pools (core threads never time out)</li>
     * </ul>
     *
     * @return a configured {@link ThreadPoolExecutor} for producer threads
     */
    public ThreadPoolExecutor createProducerPool() {
        int threadCount = config.getProducerThreadCount();
        log.info("Creating Producer thread pool: {} threads", threadCount);

        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                threadCount,                          // corePoolSize
                threadCount,                          // maximumPoolSize (fixed)
                0L,                                   // keepAliveTime
                TimeUnit.MILLISECONDS,
                new java.util.concurrent.SynchronousQueue<>(), // no buffering
                new NamedThreadFactory(Constants.Concurrency.PRODUCER_THREAD_PREFIX, false),
                new LoggingCallerRunsPolicy("Producer")
        );

        // Allow core threads to time out (good practice even for fixed pools)
        pool.allowCoreThreadTimeOut(false);
        log.debug("Producer pool created: {}", pool);
        return pool;
    }

    // =========================================================
    // CONSUMER POOL FACTORY
    // =========================================================

    /**
     * Creates and returns a thread pool for Consumer threads.
     *
     * <p>Configuration rationale:
     * <ul>
     *   <li>core = max = consumerThreadCount (fixed, CPU-bound)</li>
     *   <li>workQueue: The external BlockingQueue<Chunk> provided by
     *       BlockingQueueManager is NOT used as the executor's internal queue
     *       here. Instead, each consumer thread is submitted as a long-running
     *       Runnable that loops on queue.take(). This is the correct pattern
     *       for long-running consumer threads in a Producer-Consumer design.</li>
     *   <li>LinkedBlockingQueue(1): Internal executor queue holds at most 1 task,
     *       preventing unbounded task accumulation. In practice, we submit exactly
     *       N tasks (one per consumer thread) and never submit more.</li>
     * </ul>
     *
     * @return a configured {@link ThreadPoolExecutor} for consumer threads
     */
    public ThreadPoolExecutor createConsumerPool() {
        int threadCount = config.getConsumerThreadCount();
        log.info("Creating Consumer thread pool: {} threads", threadCount);

        ThreadPoolExecutor pool = new ThreadPoolExecutor(
                threadCount,
                threadCount,
                0L,
                TimeUnit.MILLISECONDS,
                // Small bounded queue — we submit exactly N Consumer tasks
                new java.util.concurrent.LinkedBlockingQueue<>(threadCount + 1),
                new NamedThreadFactory(Constants.Concurrency.CONSUMER_THREAD_PREFIX, false),
                new LoggingCallerRunsPolicy("Consumer")
        );

        log.debug("Consumer pool created: {}", pool);
        return pool;
    }

    // =========================================================
    // MONITOR POOL FACTORY
    // =========================================================

    /**
     * Creates a single-thread daemon executor for the performance
     * monitor thread. Daemon thread: does not prevent JVM shutdown.
     *
     * @return a single-thread scheduled executor for monitoring
     */
    public java.util.concurrent.ScheduledExecutorService createMonitorPool() {
        log.debug("Creating monitor thread pool (1 daemon thread).");
        return java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
                new NamedThreadFactory(Constants.Concurrency.MONITOR_THREAD_NAME + "-", true));
    }

    // =========================================================
    // GRACEFUL SHUTDOWN
    // =========================================================

    /**
     * Attempts a graceful shutdown of the given executor.
     * Waits up to {@code timeoutSeconds} for active tasks to complete,
     * then forces shutdown if the timeout is exceeded.
     *
     * <p>Pattern:
     * <ol>
     *   <li>Call shutdown() — no new tasks accepted</li>
     *   <li>Wait up to timeoutSeconds for completion</li>
     *   <li>If still running, call shutdownNow() — interrupt active tasks</li>
     *   <li>Wait 5 more seconds for interruption to take effect</li>
     *   <li>Log warning if still running (thread leaked)</li>
     * </ol>
     *
     * @param executor       the pool to shut down
     * @param poolName       human-readable name for logging
     * @param timeoutSeconds seconds to wait for graceful completion
     */
    public void shutdownGracefully(ThreadPoolExecutor executor, String poolName,
                                    long timeoutSeconds) {
        if (executor == null || executor.isShutdown()) return;

        log.info("Initiating graceful shutdown of {} pool...", poolName);
        executor.shutdown();

        try {
            if (!executor.awaitTermination(timeoutSeconds, TimeUnit.SECONDS)) {
                log.warn("{} pool did not terminate in {}s — forcing shutdown.",
                        poolName, timeoutSeconds);
                executor.shutdownNow();

                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    log.error("{} pool did not terminate after forced shutdown. " +
                            "Thread leak possible!", poolName);
                }
            } else {
                log.info("{} pool shutdown complete.", poolName);
            }
        } catch (InterruptedException e) {
            log.warn("{} pool shutdown interrupted — forcing shutdown.", poolName);
            executor.shutdownNow();
            Thread.currentThread().interrupt(); // Restore interrupt status
        }
    }

    // =========================================================
    // NESTED CLASS: NamedThreadFactory
    //
    // Creates threads with human-readable names and configurable
    // daemon status. Readable names are CRITICAL for debugging:
    //   - Thread dumps show "omnilog-consumer-3" instead of "Thread-42"
    //   - JVM profilers (VisualVM, JFlight) can filter by name
    //   - Logback MDC can include thread name in log lines
    // =========================================================

    /**
     * Custom {@link ThreadFactory} that produces threads with
     * sequential, human-readable names.
     */
    private static final class NamedThreadFactory implements ThreadFactory {

        private final String namePrefix;
        private final boolean daemon;
        private final AtomicInteger threadNumber = new AtomicInteger(1);
        private final ThreadGroup threadGroup;

        NamedThreadFactory(String namePrefix, boolean daemon) {
            this.namePrefix  = namePrefix;
            this.daemon      = daemon;
            this.threadGroup = Thread.currentThread().getThreadGroup();
        }

        @Override
        public Thread newThread(Runnable task) {
            String name = namePrefix + threadNumber.getAndIncrement();
            Thread thread = new Thread(threadGroup, task, name);
            thread.setDaemon(daemon);
            thread.setPriority(Thread.NORM_PRIORITY);

            // Default uncaught exception handler — logs instead of silently swallowing
            thread.setUncaughtExceptionHandler((t, ex) ->
                    log.error("Uncaught exception in thread [{}]: {}",
                            t.getName(), ex.getMessage(), ex));

            log.debug("Created thread: {} (daemon={})", name, daemon);
            return thread;
        }
    }

    // =========================================================
    // NESTED CLASS: LoggingCallerRunsPolicy
    //
    // When the executor is saturated (all threads busy and queue full),
    // this policy runs the submitted task on the calling (submitting)
    // thread. This naturally provides backpressure — the producer
    // thread is forced to consume work instead of producing more.
    //
    // The policy ALSO logs a warning so operators can tune thread
    // pool sizes if CallerRuns is triggered frequently.
    // =========================================================

    /**
     * Rejection handler that logs a warning and runs the rejected
     * task on the calling thread (CallerRunsPolicy with logging).
     */
    private static final class LoggingCallerRunsPolicy
            implements RejectedExecutionHandler {

        private final String poolName;
        private final AtomicInteger rejectionCount = new AtomicInteger(0);

        LoggingCallerRunsPolicy(String poolName) {
            this.poolName = poolName;
        }

        @Override
        public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
            if (!executor.isShutdown()) {
                int count = rejectionCount.incrementAndGet();
                log.warn("[{}] Task rejected by pool (rejection #{}). " +
                        "Running on caller thread — consider increasing thread count.",
                        poolName, count);
                task.run();
            }
        }
    }
}
