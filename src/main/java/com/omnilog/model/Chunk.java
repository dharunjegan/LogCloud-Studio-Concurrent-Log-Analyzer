package com.omnilog.model;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * ============================================================
 * FILE         : Chunk.java
 * PACKAGE      : com.omnilog.model
 * LAYER        : Domain Model Layer
 * LOCATION     : src/main/java/com/omnilog/model/
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Represents a contiguous byte region (a "chunk") of a large
 *   log file that has been memory-mapped by MemoryMappedFileReader.
 *
 *   A Chunk is the fundamental unit of work that flows through the
 *   Producer-Consumer pipeline:
 *
 *     MemoryMappedFileReader
 *         ↓ creates
 *     Chunk (byte region + metadata)
 *         ↓ enqueued by
 *     Producer → LinkedBlockingQueue<Chunk>
 *         ↓ dequeued by
 *     Consumer → LogParser → List<LogEntry>
 *         ↓ aggregated by
 *     StatisticsCollector
 *
 * DESIGN PATTERN:
 *   Value Object — Chunk is a lightweight, immutable descriptor.
 *   The ByteBuffer it wraps is a READ-ONLY view of the
 *   MappedByteBuffer, preventing accidental mutation by consumers.
 *
 *   Poison Pill Pattern — the static POISON_PILL sentinel constant
 *   is used to signal Consumer threads that no more chunks will
 *   be produced. When a Consumer dequeues POISON_PILL, it shuts
 *   down gracefully. For N consumers, the Producer enqueues N
 *   poison pills at shutdown.
 *
 * SOLID PRINCIPLES APPLIED:
 *   Single Responsibility — Chunk only carries byte data + metadata.
 *   It does not parse, does not log, does not hold statistics.
 *
 * IMMUTABILITY:
 *   The data ByteBuffer is created as a read-only duplicate of the
 *   MappedByteBuffer slice. This means:
 *     - The underlying native memory is shared (zero-copy)
 *     - Consumer threads cannot accidentally write to mapped memory
 *     - Multiple consumers could read the same buffer safely
 *       (though in our pipeline, each chunk goes to ONE consumer)
 *
 * THREAD SAFETY:
 *   ✅ Chunk itself is effectively immutable (all fields final).
 *   ⚠️  ByteBuffer has position/limit state — it is NOT thread-safe
 *      to share one ByteBuffer across multiple threads.
 *      Our design gives each Chunk to exactly ONE Consumer thread.
 *      No sharing occurs.
 *
 * MEMORY CONSIDERATIONS:
 *   Chunk does NOT copy bytes. The ByteBuffer is a VIEW of the
 *   OS-managed memory-mapped region. The native memory is managed
 *   by the OS page cache, not the JVM heap.
 *   Each Chunk object in the queue consumes only:
 *     ~48 bytes of Java heap (fields) + ByteBuffer object (~64B)
 *   The actual log data lives in OS page cache.
 *
 * TIME COMPLEXITY  : O(1) construction, O(1) isPoisonPill check
 * SPACE COMPLEXITY : O(1) heap (data is in native/mapped memory)
 *
 * COMMON MISTAKES AVOIDED:
 *   1. Copying chunk bytes into a byte[] — defeats memory mapping.
 *      We pass the ByteBuffer directly (zero-copy design).
 *   2. Sharing one ByteBuffer across threads — each Chunk is
 *      consumed by exactly one Consumer thread.
 *   3. Using null as the poison pill — null in a BlockingQueue
 *      causes NullPointerException. We use a typed sentinel.
 * ============================================================
 */
public final class Chunk {

    // =========================================================
    // POISON PILL SENTINEL
    //
    // Used to signal Consumer threads to shut down cleanly.
    // The Producer enqueues one POISON_PILL per Consumer thread
    // after all real chunks have been enqueued.
    //
    // Detection: consumer calls chunk.isPoisonPill()
    //
    // WHY THIS APPROACH:
    //   BlockingQueue.put(null) throws NullPointerException.
    //   An interrupt-based shutdown is harder to reason about
    //   and may interrupt mid-parse. The Poison Pill is the
    //   cleanest, most explicit shutdown signal available.
    // =========================================================

    /**
     * Shared, statically allocated Poison Pill sentinel.
     * This single instance is enqueued by the Producer once per
     * Consumer thread to signal graceful shutdown.
     *
     * <p>Detection:
     * <pre>
     *   Chunk chunk = queue.take();
     *   if (chunk.isPoisonPill()) {
     *       // re-enqueue for other consumers, then stop
     *       queue.put(chunk);
     *       return;
     *   }
     * </pre>
     */
    public static final Chunk POISON_PILL = new Chunk();

    // =========================================================
    // FIELDS
    // =========================================================

    /**
     * The chunk's sequential index (0-based).
     * Used for ordering results when multiple consumers produce
     * output concurrently. StatisticsCollector uses this to
     * ensure deterministic merge order.
     */
    private final int chunkIndex;

    /**
     * Byte offset in the source file where this chunk begins.
     * Used by LogParser to assign correct byteOffset values
     * to each LogEntry it produces from this chunk.
     */
    private final long fileOffset;

    /**
     * Number of bytes in this chunk.
     * Equals data.remaining() at construction time.
     * Stored separately so it can be queried without touching
     * the ByteBuffer (which has mutable position state).
     */
    private final int sizeBytes;

    /**
     * Read-only ByteBuffer view of the memory-mapped region.
     * Position is 0, limit = sizeBytes at construction.
     *
     * NULL only for the POISON_PILL sentinel.
     * All other Chunks have a non-null data buffer.
     */
    private final ByteBuffer data;

    /**
     * Whether this chunk is the last one in the file.
     * Used by Consumer to trigger "flush final partial line"
     * logic, since the last chunk may end mid-line.
     */
    private final boolean lastChunk;

    /**
     * Whether this is the Poison Pill sentinel.
     * True only for the static POISON_PILL constant.
     */
    private final boolean poisonPill;

    // =========================================================
    // CONSTRUCTORS
    // =========================================================

    /**
     * Private no-arg constructor — used ONLY to construct
     * the static POISON_PILL sentinel.
     */
    private Chunk() {
        this.chunkIndex = -1;
        this.fileOffset = -1L;
        this.sizeBytes  = 0;
        this.data       = null;
        this.lastChunk  = false;
        this.poisonPill = true;
    }

    /**
     * Constructs a real data chunk.
     *
     * <p><b>Zero-copy guarantee:</b> The provided {@code data} ByteBuffer
     * must already be a read-only slice of a MappedByteBuffer.
     * This constructor does NOT copy bytes.
     *
     * @param chunkIndex sequential 0-based index of this chunk
     * @param fileOffset byte offset in the source file where chunk starts
     * @param data       read-only ByteBuffer view; position=0, limit=size
     * @param lastChunk  true if this is the final chunk of the file
     * @throws NullPointerException     if data is null
     * @throws IllegalArgumentException if chunkIndex < 0 or fileOffset < 0
     */
    public Chunk(int chunkIndex, long fileOffset, ByteBuffer data, boolean lastChunk) {
        Objects.requireNonNull(data, "Chunk data ByteBuffer must not be null");
        if (chunkIndex < 0) {
            throw new IllegalArgumentException(
                    "chunkIndex must be ≥ 0, got: " + chunkIndex);
        }
        if (fileOffset < 0) {
            throw new IllegalArgumentException(
                    "fileOffset must be ≥ 0, got: " + fileOffset);
        }

        this.chunkIndex = chunkIndex;
        this.fileOffset = fileOffset;
        // Capture remaining bytes at construction time
        this.sizeBytes  = data.remaining();
        // Enforce read-only: prevents Consumer from writing to mapped memory
        this.data       = data.isReadOnly() ? data : data.asReadOnlyBuffer();
        this.lastChunk  = lastChunk;
        this.poisonPill = false;
    }

    // =========================================================
    // ACCESSORS
    // =========================================================

    /**
     * Returns {@code true} if this Chunk is the Poison Pill sentinel.
     * Consumer threads MUST call this before processing a dequeued chunk.
     *
     * @return true if this is the shutdown signal
     */
    public boolean isPoisonPill() {
        return poisonPill;
    }

    /**
     * Returns the sequential 0-based index of this chunk.
     * Used to order results produced by concurrent Consumer threads.
     *
     * @return chunk index ≥ 0
     */
    public int getChunkIndex() {
        return chunkIndex;
    }

    /**
     * Returns the byte offset in the source file where this chunk starts.
     * Parsers use this to set {@link LogEntry#getByteOffset()} accurately.
     *
     * @return file offset in bytes ≥ 0
     */
    public long getFileOffset() {
        return fileOffset;
    }

    /**
     * Returns the number of bytes in this chunk.
     * Equivalent to the ByteBuffer's remaining() at construction time.
     *
     * @return size in bytes ≥ 0
     */
    public int getSizeBytes() {
        return sizeBytes;
    }

    /**
     * Returns a read-only ByteBuffer containing this chunk's data.
     * The buffer's position is at 0 and limit = sizeBytes.
     *
     * <p><b>Thread safety:</b> Each ByteBuffer has mutable position state.
     * Do NOT share the returned buffer across threads. Each Consumer
     * thread receives its own Chunk and must operate on this buffer
     * from a single thread only.
     *
     * <p>Returns {@code null} for the POISON_PILL sentinel.
     * Always call {@link #isPoisonPill()} before calling this method.
     *
     * @return read-only ByteBuffer, or null if this is POISON_PILL
     */
    public ByteBuffer getData() {
        return data;
    }

    /**
     * Returns {@code true} if this is the final chunk of the file.
     * The Consumer uses this flag to handle partial last lines —
     * the last line of a file may not end with '\n', and must
     * be flushed explicitly rather than waiting for a newline.
     *
     * @return true if no more chunks will follow this one
     */
    public boolean isLastChunk() {
        return lastChunk;
    }

    /**
     * Returns a duplicate of this chunk's ByteBuffer.
     * The duplicate shares the same underlying memory-mapped region
     * but has an independent position/limit/mark, allowing the caller
     * to read from position 0 without affecting the original.
     *
     * <p>Use this when you need to scan the buffer multiple times
     * (e.g., first pass to count lines, second pass to parse them).
     *
     * @return a new read-only ByteBuffer duplicate
     * @throws IllegalStateException if called on POISON_PILL
     */
    public ByteBuffer duplicateData() {
        if (poisonPill) {
            throw new IllegalStateException(
                    "Cannot duplicate data of the POISON_PILL sentinel.");
        }
        return data.duplicate();
    }

    // =========================================================
    // toString
    // =========================================================

    @Override
    public String toString() {
        if (poisonPill) {
            return "Chunk{POISON_PILL}";
        }
        return "Chunk{" +
                "index=" + chunkIndex +
                ", offset=" + fileOffset +
                ", size=" + formatBytes(sizeBytes) +
                ", last=" + lastChunk +
                '}';
    }

    /**
     * Formats byte count into a human-readable string.
     * E.g., 67108864 → "64.0 MB"
     */
    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format("%.1f MB", mb);
        return String.format("%.1f GB", mb / 1024.0);
    }
}
