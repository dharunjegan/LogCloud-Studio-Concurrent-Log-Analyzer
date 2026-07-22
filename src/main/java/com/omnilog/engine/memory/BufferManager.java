package com.omnilog.engine.memory;

import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.Closeable;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ============================================================
 * FILE         : BufferManager.java
 * PACKAGE      : com.omnilog.engine.memory
 * LOCATION     : src/main/java/com/omnilog/engine/memory/
 * LAYER        : Memory Mapping Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Manages the lifecycle of MappedByteBuffer instances created
 *   during memory-mapped file reading. Specifically:
 *
 *   1. BUFFER TRACKING — maintains a count of active mapped
 *      buffers to detect leaks.
 *
 *   2. FORCE UNMAP (CLEANUP) — on JVM versions that support it,
 *      attempts to forcibly unmap (cleanse) MappedByteBuffer
 *      instances to release native memory immediately, rather
 *      than waiting for the next GC cycle.
 *
 *   3. METRICS — tracks total bytes mapped and unmapped for
 *      the PerformanceMonitor to report.
 *
 *   THE CRITICAL MAPPED BUFFER PROBLEM:
 *   When you call FileChannel.map(), the JVM maps a region of
 *   the file into native (off-heap) memory. This native memory
 *   is NOT managed by the Java GC. The MappedByteBuffer is only
 *   released when:
 *     a) The MappedByteBuffer object is GC'd (non-deterministic)
 *     b) You explicitly invoke the internal Cleaner (Java 9+)
 *   If the JVM holds onto mapped regions too long, you may
 *   exhaust the OS virtual address space on 32-bit JVMs (not an
 *   issue on 64-bit, but still causes resource waste).
 *
 *   FORCE UNMAP APPROACH (Java 9+):
 *   We use the Unsafe.invokeCleaner() method via reflection to
 *   force-release the native mapping immediately after we're done
 *   with a chunk. This is an internal JVM API and may need to be
 *   adjusted for future Java versions.
 *
 *   DESIGN DECISION:
 *   The force-unmap is attempted but failures are LOGGED, not
 *   thrown. The JVM will still release the buffer eventually
 *   via GC — force-unmapping is an optimization, not a requirement.
 *
 * DESIGN PATTERN:
 *   Utility class with lifecycle tracking.
 *   ✅ Closeable-compatible: implements AutoCloseable pattern
 *      for use in try-with-resources.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — ONLY manages buffer lifecycle.
 *   No parsing, no queue management, no statistics.
 *
 * THREAD SAFETY:
 *   ✅ AtomicInteger/AtomicLong for all counters.
 *   ✅ Force-unmap is not synchronized — each Consumer thread
 *      calls releaseBuffer() on its own chunk's buffer.
 *      Different threads never share the same MappedByteBuffer.
 *
 * MEMORY CONSIDERATIONS:
 *   This class helps PREVENT native memory leaks, not cause them.
 *   Each releaseBuffer() call attempts to reclaim OS memory
 *   immediately rather than waiting for GC finalization.
 * ============================================================
 */
public class BufferManager implements Closeable {

    private static final Logger log = LoggerUtil.getLogger(BufferManager.class);

    // =========================================================
    // METRICS (all atomic for thread-safety)
    // =========================================================

    /** Number of MappedByteBuffer instances currently active (not yet released). */
    private final AtomicInteger activeBufferCount = new AtomicInteger(0);

    /** Total number of bytes mapped since this manager was created. */
    private final AtomicLong totalBytesMapped = new AtomicLong(0L);

    /** Total number of bytes released (force-unmapped) so far. */
    private final AtomicLong totalBytesReleased = new AtomicLong(0L);

    /** Count of successful force-unmap operations. */
    private final AtomicInteger successfulUnmaps = new AtomicInteger(0);

    /** Count of failed force-unmap attempts (buffer will be GC-released). */
    private final AtomicInteger failedUnmaps = new AtomicInteger(0);

    // =========================================================
    // JAVA 9+ UNSAFE CLEANER REFLECTION
    //
    // We use reflection to call jdk.internal.misc.Unsafe.invokeCleaner()
    // which is the supported Java 9+ way to force-release a MappedByteBuffer.
    //
    // ALTERNATIVE: In Java 17+ with --add-opens, we could also use
    // sun.misc.Cleaner directly, but invokeCleaner is preferred.
    //
    // We detect at construction time whether force-unmap is possible
    // and set FORCE_UNMAP_AVAILABLE accordingly.
    // =========================================================

    /** Whether force-unmap via Unsafe.invokeCleaner() is available. */
    private static final boolean FORCE_UNMAP_AVAILABLE;

    /** The Unsafe instance, if available. */
    private static final Object UNSAFE_INSTANCE;

    /** The invokeCleaner method, if available. */
    private static final Method INVOKE_CLEANER_METHOD;

    static {
        Object unsafeInstance = null;
        Method invokeCleanerMethod = null;
        boolean available = false;

        try {
            // Attempt to obtain jdk.internal.misc.Unsafe instance
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            java.lang.reflect.Field f = unsafeClass.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            unsafeInstance = f.get(null);

            // Locate invokeCleaner(ByteBuffer) method
            invokeCleanerMethod = unsafeClass.getMethod("invokeCleaner", ByteBuffer.class);
            invokeCleanerMethod.setAccessible(true);

            available = true;
            log.debug("Force-unmap via sun.misc.Unsafe.invokeCleaner() is available.");
        } catch (Exception e) {
            log.info("Force-unmap not available ({}). " +
                    "Buffers will be released via GC — no functional impact.", e.getMessage());
        }

        FORCE_UNMAP_AVAILABLE = available;
        UNSAFE_INSTANCE        = unsafeInstance;
        INVOKE_CLEANER_METHOD  = invokeCleanerMethod;
    }

    // =========================================================
    // PUBLIC API
    // =========================================================

    /**
     * Registers a newly created MappedByteBuffer with this manager.
     * Called by MemoryMappedFileReader after each successful map() call.
     *
     * @param buffer    the newly created mapped buffer
     * @param sizeBytes the size of the mapping in bytes
     */
    public void registerBuffer(MappedByteBuffer buffer, long sizeBytes) {
        ValidationUtils.requireNonNull(buffer, "buffer");
        ValidationUtils.requirePositive(sizeBytes, "sizeBytes");

        activeBufferCount.incrementAndGet();
        totalBytesMapped.addAndGet(sizeBytes);

        LoggerUtil.traceLazy(log, () ->
                "Registered MappedByteBuffer: " + sizeBytes + " bytes. " +
                "Active: " + activeBufferCount.get());
    }

    /**
     * Attempts to force-release the native memory held by the given
     * MappedByteBuffer immediately, without waiting for GC.
     *
     * <p>This method is called by Consumer threads after they have
     * finished processing a Chunk. It decrements the active buffer
     * count regardless of whether force-release succeeded.
     *
     * <p>If force-release fails (e.g., reflection is blocked by
     * the security manager), the buffer will be released when the
     * JVM GC collects the buffer object — no data loss, but the
     * native memory remains consumed until then.
     *
     * @param buffer    the buffer to release
     * @param sizeBytes the size of this buffer's mapping in bytes
     */
    public void releaseBuffer(MappedByteBuffer buffer, long sizeBytes) {
        if (buffer == null) return;

        activeBufferCount.decrementAndGet();

        if (FORCE_UNMAP_AVAILABLE) {
            try {
                INVOKE_CLEANER_METHOD.invoke(UNSAFE_INSTANCE, buffer);
                successfulUnmaps.incrementAndGet();
                totalBytesReleased.addAndGet(sizeBytes);
                LoggerUtil.traceLazy(log, () ->
                        "Force-unmapped " + sizeBytes + " bytes of native memory.");
            } catch (Exception e) {
                failedUnmaps.incrementAndGet();
                log.debug("Force-unmap failed for buffer: {} — GC will release it.",
                        e.getMessage());
            }
        } else {
            // No force-unmap available — hint GC to collect the buffer sooner
            // by nulling the reference and requesting GC. This is a hint only.
            System.gc(); // GC hint — not guaranteed to run immediately
        }
    }

    // =========================================================
    // METRICS ACCESSORS
    // =========================================================

    /**
     * Returns the number of MappedByteBuffer instances that have
     * been registered but not yet released.
     *
     * @return count of active (unreleased) mapped buffers
     */
    public int getActiveBufferCount() {
        return activeBufferCount.get();
    }

    /**
     * Returns the total number of bytes mapped since this manager
     * was created (across all registered buffers).
     *
     * @return total bytes mapped
     */
    public long getTotalBytesMapped() {
        return totalBytesMapped.get();
    }

    /**
     * Returns the total number of bytes successfully force-released.
     *
     * @return total bytes released via force-unmap
     */
    public long getTotalBytesReleased() {
        return totalBytesReleased.get();
    }

    /**
     * Returns the count of successful force-unmap operations.
     *
     * @return successful unmap count
     */
    public int getSuccessfulUnmaps() {
        return successfulUnmaps.get();
    }

    /**
     * Returns the count of failed force-unmap attempts.
     * Failed unmaps mean the buffer will be released by GC.
     *
     * @return failed unmap count
     */
    public int getFailedUnmaps() {
        return failedUnmaps.get();
    }

    /**
     * Returns true if there are no active (unreleased) buffers.
     * Used by MemoryMappedFileReader to confirm clean shutdown.
     *
     * @return true if activeBufferCount == 0
     */
    public boolean allBuffersReleased() {
        return activeBufferCount.get() == 0;
    }

    /**
     * Logs a summary of buffer statistics at INFO level.
     * Called by MemoryMappedFileReader at the end of analysis.
     */
    public void logSummary() {
        log.info("BufferManager summary: " +
                        "active={}, totalMapped={} MB, released={} MB, " +
                        "successfulUnmaps={}, failedUnmaps={}",
                activeBufferCount.get(),
                totalBytesMapped.get() / (1024 * 1024),
                totalBytesReleased.get() / (1024 * 1024),
                successfulUnmaps.get(),
                failedUnmaps.get());
    }

    /**
     * Closes this manager and logs a warning if any buffers
     * are still active (potential native memory leak).
     * Implements Closeable for try-with-resources compatibility.
     */
    @Override
    public void close() {
        if (!allBuffersReleased()) {
            log.warn("BufferManager closed with {} active buffers still mapped. " +
                    "They will be released by GC.", activeBufferCount.get());
        }
        logSummary();
    }
}
