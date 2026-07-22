package com.omnilog.model;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * ============================================================
 * FILE         : FileMetadata.java
 * PACKAGE      : com.omnilog.model
 * LOCATION     : src/main/java/com/omnilog/model/
 * LAYER        : Domain Model Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Immutable value object encapsulating all metadata about a
 *   log file before and after analysis. Collected by
 *   MemoryMappedFileReader during file open, and progressively
 *   enriched by the analysis pipeline (line count, chunk count,
 *   detected format, etc.).
 *
 *   Used by:
 *     - DashboardView to show file info panel (name, size, lines)
 *     - ChunkReader to calculate chunk boundaries
 *     - BenchmarkController to report throughput metrics
 *     - All Exporters to embed file info in report headers
 *
 * DESIGN PATTERN:
 *   Builder Pattern — same rationale as LogEntry: too many fields
 *   for a readable constructor, and several are optional (populated
 *   only after analysis completes).
 *
 * IMMUTABILITY:
 *   Once built, a FileMetadata instance is immutable.
 *   To update fields after analysis, create a new instance via
 *   the copy-builder pattern: FileMetadata.from(existing).lineCount(n).build()
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — pure data carrier for file attributes.
 *   No I/O, no parsing, no business logic.
 *
 * THREAD SAFETY:
 *   ✅ Fully thread-safe — immutable after construction.
 *   Can be shared freely across Producer/Consumer threads.
 *
 * MEMORY: ~200 bytes per instance. Only one instance exists
 *         per open file (not one per chunk or per log line).
 * ============================================================
 */
public final class FileMetadata {

    // =========================================================
    // FIELDS
    // =========================================================

    /** Absolute path to the log file. Never null. */
    private final Path filePath;

    /** File size in bytes, as reported by the OS. */
    private final long fileSizeBytes;

    /**
     * Last-modified timestamp of the file, converted from
     * the OS {@link java.nio.file.attribute.BasicFileAttributes}.
     */
    private final LocalDateTime lastModified;

    /**
     * Detected or user-specified character encoding.
     * Defaults to UTF-8. Detection logic lives in FileUtils.
     */
    private final Charset charset;

    /**
     * Total number of newline characters (\n) detected.
     * Populated by ChunkReader after a first-pass scan.
     * Value is -1 if not yet computed.
     */
    private final long estimatedLineCount;

    /**
     * Number of chunks the file was split into for processing.
     * Computed by ChunkReader based on file size and chunk size.
     * Value is 0 until ChunkReader initializes.
     */
    private final int totalChunks;

    /**
     * The chunk size used for memory mapping (bytes).
     * Comes from AppConfig.CHUNK_SIZE_BYTES (default: 64 MB).
     * Stored here so exports and benchmark reports can reference it.
     */
    private final int chunkSizeBytes;

    /**
     * Auto-detected or user-forced log format name.
     * Examples: "Apache Combined", "Log4j/Logback", "Generic"
     * Null until ParserFactory detects the format.
     */
    private final String detectedFormat;

    /**
     * Whether the file has a Byte Order Mark (BOM).
     * If true, the first 3 bytes (UTF-8 BOM) are skipped
     * during chunk reading to avoid corrupting the first line.
     */
    private final boolean hasBom;

    /**
     * Time (milliseconds since epoch) when analysis started.
     * Used by BenchmarkController to compute total elapsed time.
     * -1 if analysis has not started.
     */
    private final long analysisStartTimeMs;

    /**
     * Time (milliseconds since epoch) when analysis completed.
     * -1 if analysis has not completed.
     */
    private final long analysisEndTimeMs;

    // =========================================================
    // CONSTANTS
    // =========================================================

    private static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // =========================================================
    // PRIVATE CONSTRUCTOR (Builder only)
    // =========================================================

    private FileMetadata(Builder builder) {
        this.filePath             = Objects.requireNonNull(builder.filePath,
                "filePath must not be null");
        this.fileSizeBytes        = builder.fileSizeBytes;
        this.lastModified         = builder.lastModified;
        this.charset              = builder.charset != null
                ? builder.charset : StandardCharsets.UTF_8;
        this.estimatedLineCount   = builder.estimatedLineCount;
        this.totalChunks          = builder.totalChunks;
        this.chunkSizeBytes       = builder.chunkSizeBytes;
        this.detectedFormat       = builder.detectedFormat;
        this.hasBom               = builder.hasBom;
        this.analysisStartTimeMs  = builder.analysisStartTimeMs;
        this.analysisEndTimeMs    = builder.analysisEndTimeMs;
    }

    // =========================================================
    // ACCESSORS
    // =========================================================

    /** @return absolute path to the log file */
    public Path getFilePath() { return filePath; }

    /** @return file name only (no parent directories) */
    public String getFileName() { return filePath.getFileName().toString(); }

    /** @return file size in bytes */
    public long getFileSizeBytes() { return fileSizeBytes; }

    /** @return file size formatted as human-readable string (e.g., "64.0 MB") */
    public String getFormattedSize() { return formatBytes(fileSizeBytes); }

    /** @return last-modified time, may be null */
    public LocalDateTime getLastModified() { return lastModified; }

    /** @return detected character encoding, never null (defaults to UTF-8) */
    public Charset getCharset() { return charset; }

    /**
     * @return estimated line count, or -1 if not yet computed.
     *         This is an estimate based on newline character count.
     */
    public long getEstimatedLineCount() { return estimatedLineCount; }

    /** @return number of chunks this file was split into */
    public int getTotalChunks() { return totalChunks; }

    /** @return chunk size in bytes used for memory mapping */
    public int getChunkSizeBytes() { return chunkSizeBytes; }

    /**
     * @return name of the auto-detected log format,
     *         or null if detection hasn't run yet
     */
    public String getDetectedFormat() { return detectedFormat; }

    /** @return true if the file starts with a UTF-8 BOM */
    public boolean hasBom() { return hasBom; }

    /** @return analysis start time in ms since epoch, or -1 */
    public long getAnalysisStartTimeMs() { return analysisStartTimeMs; }

    /** @return analysis end time in ms since epoch, or -1 */
    public long getAnalysisEndTimeMs() { return analysisEndTimeMs; }

    /**
     * Returns the total elapsed analysis time in milliseconds.
     * Returns -1 if analysis has not started or not completed.
     *
     * @return elapsed time in ms, or -1
     */
    public long getElapsedTimeMs() {
        if (analysisStartTimeMs < 0 || analysisEndTimeMs < 0) return -1L;
        return analysisEndTimeMs - analysisStartTimeMs;
    }

    /**
     * Computes approximate throughput in lines per second.
     *
     * @return lines/sec or 0.0 if data not available
     */
    public double getThroughputLinesPerSecond() {
        long elapsed = getElapsedTimeMs();
        if (elapsed <= 0 || estimatedLineCount <= 0) return 0.0;
        return (estimatedLineCount * 1000.0) / elapsed;
    }

    /**
     * Computes approximate throughput in MB per second.
     *
     * @return MB/sec or 0.0 if data not available
     */
    public double getThroughputMbPerSecond() {
        long elapsed = getElapsedTimeMs();
        if (elapsed <= 0 || fileSizeBytes <= 0) return 0.0;
        double mb = fileSizeBytes / (1024.0 * 1024.0);
        return (mb * 1000.0) / elapsed;
    }

    // =========================================================
    // COPY BUILDER
    //
    // Creates a new Builder pre-populated with this instance's
    // values. Use this to create updated versions of FileMetadata
    // without mutating the original (immutable update pattern).
    //
    // Example:
    //   FileMetadata updated = existing.toBuilder()
    //       .lineCount(1_234_567)
    //       .analysisEndTimeMs(System.currentTimeMillis())
    //       .build();
    // =========================================================

    /**
     * Returns a new {@link Builder} pre-populated with all fields
     * from this {@code FileMetadata} instance.
     * Use this for the immutable-update pattern.
     *
     * @return a new Builder copying all current field values
     */
    public Builder toBuilder() {
        return new Builder()
                .filePath(this.filePath)
                .fileSizeBytes(this.fileSizeBytes)
                .lastModified(this.lastModified)
                .charset(this.charset)
                .estimatedLineCount(this.estimatedLineCount)
                .totalChunks(this.totalChunks)
                .chunkSizeBytes(this.chunkSizeBytes)
                .detectedFormat(this.detectedFormat)
                .hasBom(this.hasBom)
                .analysisStartTimeMs(this.analysisStartTimeMs)
                .analysisEndTimeMs(this.analysisEndTimeMs);
    }

    // =========================================================
    // Object overrides
    // =========================================================

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof FileMetadata other)) return false;
        return Objects.equals(filePath, other.filePath)
                && fileSizeBytes == other.fileSizeBytes;
    }

    @Override
    public int hashCode() {
        return Objects.hash(filePath, fileSizeBytes);
    }

    @Override
    public String toString() {
        return "FileMetadata{" +
                "name='" + getFileName() + '\'' +
                ", size=" + getFormattedSize() +
                ", lines=" + (estimatedLineCount >= 0 ? estimatedLineCount : "unknown") +
                ", chunks=" + totalChunks +
                ", format='" + (detectedFormat != null ? detectedFormat : "unknown") + '\'' +
                ", charset=" + charset.displayName() +
                ", elapsed=" + (getElapsedTimeMs() >= 0 ? getElapsedTimeMs() + "ms" : "N/A") +
                '}';
    }

    // =========================================================
    // UTILITY
    // =========================================================

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format("%.1f MB", mb);
        double gb = mb / 1024.0;
        if (gb < 1024) return String.format("%.2f GB", gb);
        return String.format("%.2f TB", gb / 1024.0);
    }

    // =========================================================
    // BUILDER
    // =========================================================

    /** Fluent builder for {@link FileMetadata}. */
    public static final class Builder {

        private Path           filePath;
        private long           fileSizeBytes        = 0L;
        private LocalDateTime  lastModified         = null;
        private Charset        charset              = StandardCharsets.UTF_8;
        private long           estimatedLineCount   = -1L;
        private int            totalChunks          = 0;
        private int            chunkSizeBytes       = 67_108_864; // 64 MB default
        private String         detectedFormat       = null;
        private boolean        hasBom               = false;
        private long           analysisStartTimeMs  = -1L;
        private long           analysisEndTimeMs    = -1L;

        public Builder() {}

        public Builder filePath(Path filePath) {
            this.filePath = filePath; return this;
        }

        public Builder fileSizeBytes(long fileSizeBytes) {
            this.fileSizeBytes = fileSizeBytes; return this;
        }

        public Builder lastModified(long epochMilli) {
            this.lastModified = LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(epochMilli), ZoneId.systemDefault());
            return this;
        }

        public Builder lastModified(LocalDateTime lastModified) {
            this.lastModified = lastModified; return this;
        }

        public Builder charset(Charset charset) {
            this.charset = charset; return this;
        }

        public Builder estimatedLineCount(long estimatedLineCount) {
            this.estimatedLineCount = estimatedLineCount; return this;
        }

        public Builder totalChunks(int totalChunks) {
            this.totalChunks = totalChunks; return this;
        }

        public Builder chunkSizeBytes(int chunkSizeBytes) {
            this.chunkSizeBytes = chunkSizeBytes; return this;
        }

        public Builder detectedFormat(String detectedFormat) {
            this.detectedFormat = detectedFormat; return this;
        }

        public Builder hasBom(boolean hasBom) {
            this.hasBom = hasBom; return this;
        }

        public Builder analysisStartTimeMs(long ms) {
            this.analysisStartTimeMs = ms; return this;
        }

        public Builder analysisEndTimeMs(long ms) {
            this.analysisEndTimeMs = ms; return this;
        }

        /**
         * Builds and returns an immutable {@link FileMetadata} instance.
         *
         * @return new FileMetadata
         * @throws NullPointerException if filePath was not set
         */
        public FileMetadata build() {
            return new FileMetadata(this);
        }
    }
}
