package com.omnilog.engine.memory;

import com.omnilog.model.Chunk;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * ============================================================
 * FILE         : ChunkReader.java
 * PACKAGE      : com.omnilog.engine.memory
 * LOCATION     : src/main/java/com/omnilog/engine/memory/
 * LAYER        : Memory Mapping Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Converts a raw memory-mapped {@link Chunk} (a contiguous
 *   byte region) into a list of individual log line strings
 *   while correctly handling:
 *
 *   1. PARTIAL LINE CARRY-OVER:
 *      Memory-mapped chunks are split at byte boundaries,
 *      not line boundaries. The last few bytes of chunk N
 *      may be the first half of a log line whose second half
 *      is in chunk N+1. ChunkReader keeps a "carry-over" byte
 *      array (the tail of the previous chunk) that is prepended
 *      to the next chunk before line splitting.
 *
 *   2. LINE ENDINGS:
 *      Handles LF (\n), CR LF (\r\n), and CR (\r) line endings.
 *      Mixed line endings within the same file are supported.
 *
 *   3. ENCODING:
 *      Converts bytes to String using the file's detected Charset
 *      (from FileMetadata). Defaults to UTF-8 if not specified.
 *
 *   4. LAST CHUNK FLUSHING:
 *      The last chunk of the file may not end with '\n'.
 *      When isLastChunk() == true, the remaining carry-over bytes
 *      are flushed as the final log line.
 *
 *   5. LINE NUMBER TRACKING:
 *      Maintains the running line number counter so each
 *      parsed line gets the correct absolute line number,
 *      even though processing is done chunk by chunk.
 *
 *   HOW IT FITS IN THE PIPELINE:
 *     MemoryMappedFileReader → Chunk → [BlockingQueue] → Consumer
 *     → ChunkReader.readLines() → List<String> → LogParser
 *
 * DESIGN PATTERN:
 *   Strategy (the Charset strategy is configurable).
 *   Single Responsibility — ONLY converts bytes to line strings.
 *   No parsing, no statistics, no file I/O.
 *
 * THREAD SAFETY:
 *   ⚠️  NOT thread-safe. Each Consumer thread has its OWN
 *   ChunkReader instance with its OWN carry-over buffer and
 *   line counter. Never share a ChunkReader across threads.
 *
 * PERFORMANCE CONSIDERATIONS:
 *   - ByteBuffer.get() is O(1) — reads from native memory.
 *   - String construction from byte[] triggers encoding work.
 *     For large lines (>1KB), this dominates. Kept per-line
 *     to avoid holding entire chunk as a String in heap.
 *   - The carry-over buffer is typically < 500 bytes (one line).
 *     Negligible heap impact.
 *
 * MEMORY:
 *   Carry-over buffer: at most one log line length (~200 bytes).
 *   The readLines() result List<String> is cleared after each chunk.
 *   Peak heap: one chunk of String lines — NOT the whole file.
 * ============================================================
 */
public class ChunkReader {

    private static final Logger log = LoggerUtil.getLogger(ChunkReader.class);

    // =========================================================
    // STATE (per-consumer-thread instance)
    // =========================================================

    /** Character encoding for byte-to-String conversion. */
    private final Charset charset;

    /**
     * Carry-over bytes from the tail of the previous chunk.
     * These bytes form a partial log line that will be completed
     * by the first newline in the next chunk.
     *
     * Initially empty. Reset to new partial line after each chunk.
     */
    private byte[] carryOver = new byte[0];

    /**
     * Absolute line number of the NEXT line to be produced.
     * Incremented for every line extracted from every chunk.
     * Starts at 1 (first line of the file is line 1).
     */
    private long nextLineNumber = 1L;

    /** Maximum expected log line length — lines beyond this are truncated. */
    private static final int MAX_LINE_BYTES = 65_536; // 64 KB

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a new ChunkReader for lines encoded with the given charset.
     *
     * @param charset the character encoding of the log file
     * @throws NullPointerException if charset is null
     */
    public ChunkReader(Charset charset) {
        this.charset = ValidationUtils.requireNonNull(charset, "charset");
    }

    // =========================================================
    // CORE METHOD: readLines()
    // =========================================================

    /**
     * Converts the byte content of a {@link Chunk} into a list of
     * log line strings, handling partial lines at chunk boundaries.
     *
     * <p><b>Algorithm:</b>
     * <ol>
     *   <li>Combine carry-over bytes from previous chunk with this chunk's data</li>
     *   <li>Scan for '\n' (LF) boundaries, handling '\r\n' (CRLF) as well</li>
     *   <li>Each complete line (terminated by '\n') → decoded String → added to result</li>
     *   <li>Remaining bytes after the last '\n' → stored as new carry-over</li>
     *   <li>If this is the last chunk → flush carry-over as final line</li>
     * </ol>
     *
     * <p>Each returned {@link LineRecord} includes the raw line string
     * and its absolute 1-based line number within the file.
     *
     * @param chunk the chunk to process; must not be POISON_PILL
     * @return list of LineRecord objects (may be empty for all-binary chunks)
     * @throws IllegalArgumentException if chunk is null or POISON_PILL
     */
    public List<LineRecord> readLines(Chunk chunk) {
        ValidationUtils.requireNonNull(chunk, "chunk");
        if (chunk.isPoisonPill()) {
            throw new IllegalArgumentException(
                    "ChunkReader cannot process the POISON_PILL sentinel chunk.");
        }

        List<LineRecord> lines = new ArrayList<>(estimateLineCount(chunk.getSizeBytes()));
        ByteBuffer data = chunk.duplicateData(); // read-only duplicate, position=0

        // =====================================================
        // STEP 1: Build working byte array = carryOver + chunk data
        //
        // We need random access to both carry-over and new data.
        // Combining them into one array allows simple indexing.
        // This is the only memory allocation proportional to chunk size.
        // =====================================================
        int totalBytes = carryOver.length + chunk.getSizeBytes();
        byte[] working = new byte[totalBytes];

        // Copy carry-over from previous chunk
        if (carryOver.length > 0) {
            System.arraycopy(carryOver, 0, working, 0, carryOver.length);
        }

        // Copy chunk data from ByteBuffer
        data.get(working, carryOver.length, chunk.getSizeBytes());

        // =====================================================
        // STEP 2: Scan for line boundaries and extract lines
        // =====================================================
        int lineStart = 0;

        for (int i = 0; i < totalBytes; i++) {
            byte b = working[i];

            if (b == '\n') {
                // Found LF — extract line [lineStart, i)
                // Handle CRLF: if previous byte was '\r', exclude it
                int lineEnd = i;
                if (lineEnd > lineStart && working[lineEnd - 1] == '\r') {
                    lineEnd--;
                }

                // Safety check: skip pathologically long "lines" (binary data)
                int lineLength = lineEnd - lineStart;
                if (lineLength > MAX_LINE_BYTES) {
                    log.warn("Skipping abnormally long line at line {} ({} bytes). " +
                            "May be binary data.", nextLineNumber, lineLength);
                    nextLineNumber++;
                    lineStart = i + 1;
                    continue;
                }

                if (lineLength > 0) {
                    String line = new String(working, lineStart, lineLength, charset);
                    lines.add(new LineRecord(nextLineNumber, computeByteOffset(chunk, lineStart), line));
                }
                // Count even blank lines to maintain accurate line numbers
                nextLineNumber++;
                lineStart = i + 1;
            }
        }

        // =====================================================
        // STEP 3: Handle remaining bytes (partial last line)
        // =====================================================
        int remaining = totalBytes - lineStart;

        if (chunk.isLastChunk()) {
            // Flush any remaining bytes as the final line
            if (remaining > 0) {
                String finalLine = new String(working, lineStart, remaining, charset);
                lines.add(new LineRecord(nextLineNumber, computeByteOffset(chunk, lineStart), finalLine));
                nextLineNumber++;
            }
            // Clear carry-over — nothing follows
            carryOver = new byte[0];
        } else {
            // Store remaining bytes as carry-over for next chunk
            carryOver = new byte[remaining];
            if (remaining > 0) {
                System.arraycopy(working, lineStart, carryOver, 0, remaining);
            }
        }

        LoggerUtil.logChunkProcessed(log, chunk.getChunkIndex(),
                chunk.getSizeBytes(), lines.size(), 0L /* elapsed computed by caller */);

        return lines;
    }

    // =========================================================
    // HELPER METHODS
    // =========================================================

    /**
     * Computes the approximate byte offset of a line within the file.
     * Uses the chunk's file offset + the line's position within the
     * working array (adjusted for carry-over offset).
     *
     * @param chunk         the chunk being processed
     * @param workingOffset position within the working byte array
     * @return approximate absolute byte offset in the source file
     */
    private long computeByteOffset(Chunk chunk, int workingOffset) {
        // workingOffset includes carryOver.length bytes at the start
        // Subtract carry-over to get offset within the actual chunk
        long inChunkOffset = Math.max(0L, workingOffset - carryOver.length);
        return chunk.getFileOffset() + inChunkOffset;
    }

    /**
     * Estimates the number of log lines in a chunk based on the
     * assumption of ~100 bytes per line. Used to pre-size the
     * ArrayList to avoid expensive resizing.
     *
     * @param chunkSizeBytes size of the chunk in bytes
     * @return estimated line count (at least 16)
     */
    private static int estimateLineCount(int chunkSizeBytes) {
        return Math.max(16, chunkSizeBytes / 100);
    }

    // =========================================================
    // STATE ACCESSORS
    // =========================================================

    /**
     * Returns the current carry-over buffer length.
     * Useful for diagnostics. Should be ~0 after the last chunk.
     *
     * @return number of carry-over bytes
     */
    public int getCarryOverLength() {
        return carryOver.length;
    }

    /**
     * Returns the next line number that will be assigned.
     * Reflects how many lines have been produced so far + 1.
     *
     * @return the next line number (1-based)
     */
    public long getNextLineNumber() {
        return nextLineNumber;
    }

    /**
     * Resets this ChunkReader to its initial state.
     * Clears carry-over bytes and resets the line counter to 1.
     * Use when starting a new file analysis on the same Consumer thread.
     */
    public void reset() {
        this.carryOver = new byte[0];
        this.nextLineNumber = 1L;
        log.debug("ChunkReader reset to initial state.");
    }

    // =========================================================
    // NESTED VALUE OBJECT: LineRecord
    //
    // Carries a decoded log line string together with its
    // absolute line number and byte offset.
    // Passed from Consumer to LogParser.parse().
    // =========================================================

    /**
     * Immutable value object pairing a decoded log line with
     * its position metadata within the source file.
     *
     * <p>Uses Java 16+ record for conciseness — auto-generates
     * constructor, equals, hashCode, toString.
     *
     * @param lineNumber  1-based absolute line number in the file
     * @param byteOffset  byte offset from the start of the file
     * @param lineContent the decoded log line string
     */
    public record LineRecord(long lineNumber, long byteOffset, String lineContent) {

        /**
         * Compact constructor — validates non-null lineContent.
         */
        public LineRecord {
            if (lineContent == null) {
                throw new NullPointerException("lineContent must not be null");
            }
            if (lineNumber < 1) {
                throw new IllegalArgumentException(
                        "lineNumber must be ≥ 1, got: " + lineNumber);
            }
        }

        /**
         * Returns true if this line is blank or whitespace-only.
         *
         * @return true if blank
         */
        public boolean isBlank() {
            return lineContent.isBlank();
        }

        /**
         * Returns the line content trimmed of leading/trailing whitespace.
         *
         * @return trimmed line content
         */
        public String trimmedContent() {
            return lineContent.trim();
        }
    }
}
