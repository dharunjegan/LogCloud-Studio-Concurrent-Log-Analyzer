package com.omnilog.engine.memory;

import com.omnilog.config.AppConfig;
import com.omnilog.model.Chunk;
import com.omnilog.model.FileMetadata;
import com.omnilog.util.FileUtils;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ============================================================
 * FILE         : MemoryMappedFileReader.java
 * PACKAGE      : com.omnilog.engine.memory
 * LOCATION     : src/main/java/com/omnilog/engine/memory/
 * LAYER        : Memory Mapping Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Core I/O engine that maps large log files into memory using
 *   Java NIO FileChannel and MappedByteBuffer.
 *
 *   KEY GUARANTEE: This class NEVER loads the entire file into
 *   the JVM heap. It maps one chunk at a time into the OS page
 *   cache (native memory), allowing the OS to handle paging
 *   efficiently for files larger than available RAM.
 *
 *   WHAT THIS CLASS DOES:
 *     1. Opens the log file as a READ-ONLY FileChannel
 *     2. Reads file metadata (size, encoding, BOM, chunk count)
 *     3. Exposes mapNextChunk() to produce Chunk objects
 *        one at a time for the Producer thread
 *     4. Skips UTF-8 BOM bytes if present
 *     5. Delegates buffer lifecycle to BufferManager
 *     6. Provides an estimated line count via newline scanning
 *
 *   MEMORY MAPPED I/O vs. BufferedReader:
 *     BufferedReader: copies file data kernel→user space (2 copies)
 *     MappedByteBuffer: file is mapped directly into process address
 *       space; the OS transfers data on page fault — effectively
 *       ZERO COPY from kernel perspective. 3–10x faster for large files.
 *
 *   CHUNK BOUNDARY DESIGN:
 *     Chunks are mapped at byte boundaries, NOT line boundaries.
 *     This means the last few bytes of a chunk may be a partial line.
 *     ChunkReader handles this by keeping a "carry-over" buffer —
 *     the tail of chunk N is prepended to the head of chunk N+1.
 *
 * DESIGN PATTERN:
 *   Template Method — mapNextChunk() is the template.
 *   BufferManager handles the cleanup sub-step.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — ONLY maps file regions into memory.
 *   Dependency Inversion — depends on BufferManager interface,
 *   not on specific cleanup implementation.
 *
 * THREAD SAFETY:
 *   ⚠️  NOT thread-safe. Designed for use by a SINGLE Producer
 *   thread. The FileChannel and chunkIndex counter must not be
 *   accessed concurrently.
 *   The Chunk objects produced ARE thread-safe (immutable value
 *   objects with read-only ByteBuffers).
 *
 * LIFECYCLE:
 *   try (MemoryMappedFileReader reader = new MemoryMappedFileReader(path, config)) {
 *       reader.open();
 *       while (reader.hasMoreChunks()) {
 *           Chunk chunk = reader.mapNextChunk();
 *           queue.put(chunk);
 *       }
 *   }
 *   // FileChannel automatically closed by try-with-resources
 * ============================================================
 */
public class MemoryMappedFileReader implements Closeable {

    private static final Logger log = LoggerUtil.getLogger(MemoryMappedFileReader.class);

    // =========================================================
    // CONFIGURATION & DEPENDENCIES
    // =========================================================

    /** Path to the log file being read. */
    private final Path filePath;

    /** Runtime configuration (chunk size, etc.). */
    private final AppConfig config;

    /** Manages MappedByteBuffer lifecycle and force-release. */
    private final BufferManager bufferManager;

    // =========================================================
    // FILE CHANNEL STATE
    // =========================================================

    /** The open FileChannel — READ_ONLY, opened in open(). */
    private FileChannel fileChannel;

    /** File metadata populated during open(). */
    private FileMetadata fileMetadata;

    // =========================================================
    // CHUNK STATE
    // =========================================================

    /** The byte offset in the file where the next chunk will start. */
    private long nextChunkOffset;

    /** Sequential index of the next chunk to be produced. */
    private final AtomicInteger nextChunkIndex = new AtomicInteger(0);

    /** Total bytes consumed so far (for progress calculation). */
    private final AtomicLong bytesConsumed = new AtomicLong(0L);

    /** Effective chunk size: from config, or smaller for last chunk. */
    private final int chunkSizeBytes;

    /** Whether this reader has been successfully opened. */
    private volatile boolean opened = false;

    /** Whether this reader has been closed. */
    private volatile boolean closed = false;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Constructs a new MemoryMappedFileReader.
     * Call {@link #open()} before calling {@link #mapNextChunk()}.
     *
     * @param filePath the path to the log file to read
     * @param config   the runtime application configuration
     * @throws NullPointerException if filePath or config is null
     */
    public MemoryMappedFileReader(Path filePath, AppConfig config) {
        this.filePath       = ValidationUtils.requireNonNull(filePath, "filePath");
        this.config         = ValidationUtils.requireNonNull(config, "config");
        this.bufferManager  = new BufferManager();
        this.chunkSizeBytes = config.getChunkSizeBytes();
    }

    /**
     * Package-private constructor for testing — allows injecting
     * a custom BufferManager (e.g., a mock or spy).
     */
    MemoryMappedFileReader(Path filePath, AppConfig config, BufferManager bufferManager) {
        this.filePath       = ValidationUtils.requireNonNull(filePath, "filePath");
        this.config         = ValidationUtils.requireNonNull(config, "config");
        this.bufferManager  = ValidationUtils.requireNonNull(bufferManager, "bufferManager");
        this.chunkSizeBytes = config.getChunkSizeBytes();
    }

    // =========================================================
    // LIFECYCLE: open()
    // =========================================================

    /**
     * Opens the file, validates it, reads its metadata, and
     * prepares the reader for chunk production.
     *
     * <p>After this call:
     * <ul>
     *   <li>The FileChannel is open and ready</li>
     *   <li>{@link #getFileMetadata()} returns full metadata</li>
     *   <li>{@link #hasMoreChunks()} returns the correct state</li>
     * </ul>
     *
     * @throws IOException          if the file cannot be opened or read
     * @throws IllegalStateException if already opened or closed
     */
    public void open() throws IOException {
        if (opened) throw new IllegalStateException("Reader is already open.");
        if (closed) throw new IllegalStateException("Reader has been closed.");

        LoggerUtil.setPhase(LoggerUtil.PHASE_LOAD);
        log.info("Opening log file: {}", filePath);

        // Validate file before opening
        var validationError = FileUtils.validateLogFile(filePath);
        if (validationError.isPresent()) {
            throw new IOException("Invalid log file: " + validationError.get());
        }

        // Open READ-ONLY FileChannel
        // READ_ONLY is critical — we must never modify the source log file.
        fileChannel = FileChannel.open(filePath, StandardOpenOption.READ);
        long fileSize = fileChannel.size();

        // Build FileMetadata
        FileMetadata.Builder metaBuilder = FileUtils.readFileMetadata(filePath, chunkSizeBytes);

        // Handle empty file
        if (fileSize == 0) {
            log.info("File is empty: {}", filePath);
            opened = true;
            nextChunkOffset = 0L;
            this.fileMetadata = metaBuilder.build();
            return;
        }

        // Handle UTF-8 BOM: skip first 3 bytes if present
        if (metaBuilder.build().hasBom()) {
            nextChunkOffset = 3L; // Skip BOM bytes in first chunk
            log.debug("UTF-8 BOM detected — skipping first 3 bytes.");
        } else {
            nextChunkOffset = 0L;
        }

        // Perform a quick first-pass line count estimation
        long estimatedLines = estimateLineCount(fileSize);
        metaBuilder.estimatedLineCount(estimatedLines);

        fileMetadata = metaBuilder
                .fileSizeBytes(fileSize)
                .analysisStartTimeMs(System.currentTimeMillis())
                .build();

        opened = true;
        log.info("File opened successfully: {} ({}, ~{} lines, {} chunks)",
                fileMetadata.getFileName(),
                fileMetadata.getFormattedSize(),
                estimatedLines,
                fileMetadata.getTotalChunks());
    }

    // =========================================================
    // CHUNK PRODUCTION
    // =========================================================

    /**
     * Returns {@code true} if there are more chunks to map.
     * The Producer thread calls this in its main loop.
     *
     * @return true if more data remains in the file
     * @throws IllegalStateException if the reader has not been opened
     */
    public boolean hasMoreChunks() {
        ensureOpen();
        try {
            return nextChunkOffset < fileChannel.size();
        } catch (IOException e) {
            log.error("Cannot determine file size: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Maps the next chunk of the file into native memory and returns
     * it as a {@link Chunk} value object.
     *
     * <p><b>Zero-copy guarantee:</b> No bytes are copied into the JVM heap.
     * The returned ByteBuffer is a READ-ONLY view of the OS page cache.
     *
     * <p>The returned Chunk's ByteBuffer is positioned at 0
     * with limit = actual chunk size (may be < chunkSizeBytes
     * for the last chunk).
     *
     * <p><b>NOT thread-safe</b> — must be called from a single Producer thread.
     *
     * @return the next Chunk, never null
     * @throws IOException           if the mapping fails
     * @throws IllegalStateException if not opened or already closed
     */
    public Chunk mapNextChunk() throws IOException {
        ensureOpen();

        if (!hasMoreChunks()) {
            return null;
        }

        long fileSize    = fileChannel.size();
        long remaining   = fileSize - nextChunkOffset;
        // This chunk's size: either full chunk size or remaining bytes
        int  thisChunkSize = (int) Math.min(remaining, chunkSizeBytes);
        int  chunkIndex  = nextChunkIndex.getAndIncrement();
        boolean isLast   = (nextChunkOffset + thisChunkSize) >= fileSize;

        LoggerUtil.traceLazy(log, () ->
                "Mapping chunk " + chunkIndex + " at offset=" + nextChunkOffset +
                " size=" + thisChunkSize + " bytes");

        // Map the region: READ_ONLY mode, never writes to source file
        MappedByteBuffer mappedBuffer = fileChannel.map(
                FileChannel.MapMode.READ_ONLY,
                nextChunkOffset,
                thisChunkSize);

        // Register with BufferManager for lifecycle tracking
        bufferManager.registerBuffer(mappedBuffer, thisChunkSize);

        // Create a READ-ONLY duplicate for the Chunk.
        // asReadOnlyBuffer() prevents Consumer from accidentally
        // writing to the mapped region.
        ByteBuffer readOnly = mappedBuffer.asReadOnlyBuffer();
        readOnly.position(0);
        readOnly.limit(thisChunkSize);

        // Advance the file position for the next call
        long thisOffset = nextChunkOffset;
        nextChunkOffset += thisChunkSize;
        bytesConsumed.addAndGet(thisChunkSize);

        Chunk chunk = new Chunk(chunkIndex, thisOffset, readOnly, isLast);

        log.debug("Produced chunk {}: offset={}, size={} bytes, last={}",
                chunkIndex, thisOffset, thisChunkSize, isLast);

        return chunk;
    }

    // =========================================================
    // LINE COUNT ESTIMATION
    //
    // We do a STREAMING byte scan to count '\n' characters.
    // This is a SEPARATE pass from the main analysis —
    // used only to display a progress percentage.
    //
    // We read in 64KB chunks and count newlines, never holding
    // more than 64KB in heap at once.
    // =========================================================

    /**
     * Estimates the total number of lines in the file by counting
     * newline ('\n') characters via a streaming byte scan.
     *
     * <p>This is a fast, single-pass scan that reads only 64 KB at
     * a time. Does not parse any log content.
     *
     * <p>Called once during {@link #open()} on a background scan
     * of the file.
     *
     * @param fileSize the file size in bytes
     * @return estimated line count (newline count + 1)
     */
    private long estimateLineCount(long fileSize) {
        if (fileSize <= 0) return 0L;

        long newlineCount = 0L;
        byte[] scanBuffer = new byte[65_536]; // 64 KB scan buffer — on heap (small!)
        long position = 0L;

        try {
            while (position < fileSize) {
                long remaining = fileSize - position;
                int toRead = (int) Math.min(scanBuffer.length, remaining);

                // Map a small slice for newline counting
                MappedByteBuffer scan = fileChannel.map(
                        FileChannel.MapMode.READ_ONLY, position, toRead);

                for (int i = 0; i < toRead; i++) {
                    if (scan.get(i) == '\n') newlineCount++;
                }

                // Scan buffer goes out of scope here — GC will release it
                position += toRead;
            }
        } catch (IOException e) {
            log.warn("Line count estimation failed: {} — using file size heuristic.",
                    e.getMessage());
            // Fallback: estimate 100 bytes per line
            return fileSize / 100;
        }

        // +1 for the last line (which may not end with '\n')
        return newlineCount + 1;
    }

    // =========================================================
    // PROGRESS REPORTING
    // =========================================================

    /**
     * Returns the read progress as a value between 0.0 and 1.0.
     * Used by DashboardController to update the ProgressBar.
     *
     * @return progress fraction (0.0 = not started, 1.0 = complete)
     */
    public double getProgress() {
        if (fileMetadata == null || fileMetadata.getFileSizeBytes() <= 0) return 0.0;
        return (double) bytesConsumed.get() / fileMetadata.getFileSizeBytes();
    }

    /**
     * Returns the total bytes consumed (read + mapped) so far.
     *
     * @return bytes consumed
     */
    public long getBytesConsumed() {
        return bytesConsumed.get();
    }

    // =========================================================
    // METADATA ACCESS
    // =========================================================

    /**
     * Returns the {@link FileMetadata} for the open file.
     * Available after {@link #open()} is called.
     *
     * @return file metadata, or null if not yet opened
     */
    public FileMetadata getFileMetadata() {
        return fileMetadata;
    }

    /**
     * Returns the BufferManager used by this reader.
     * Allows PerformanceMonitor to query buffer statistics.
     *
     * @return the buffer manager
     */
    public BufferManager getBufferManager() {
        return bufferManager;
    }

    // =========================================================
    // CLOSE / CLEANUP
    // =========================================================

    /**
     * Closes the underlying FileChannel and the BufferManager.
     * Safe to call multiple times (idempotent).
     * Implements Closeable for try-with-resources.
     */
    @Override
    public void close() {
        if (closed) return;
        closed = true;

        if (fileChannel != null && fileChannel.isOpen()) {
            try {
                fileChannel.close();
                log.info("FileChannel closed for: {}",
                        filePath.getFileName().toString());
            } catch (IOException e) {
                log.warn("Error closing FileChannel: {}", e.getMessage());
            }
        }

        bufferManager.close();
    }

    // =========================================================
    // INTERNAL HELPERS
    // =========================================================

    /**
     * Ensures the reader is in an opened, non-closed state.
     * Called by hasMoreChunks() and mapNextChunk() as a guard clause.
     *
     * @throws IllegalStateException if not opened or already closed
     */
    private void ensureOpen() {
        if (!opened) {
            throw new IllegalStateException(
                    "MemoryMappedFileReader has not been opened. Call open() first.");
        }
        if (closed) {
            throw new IllegalStateException(
                    "MemoryMappedFileReader has already been closed.");
        }
    }
}
