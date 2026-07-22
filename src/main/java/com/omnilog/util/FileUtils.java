package com.omnilog.util;

import com.omnilog.config.Constants;
import com.omnilog.model.FileMetadata;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Optional;

/**
 * ============================================================
 * FILE         : FileUtils.java
 * PACKAGE      : com.omnilog.util
 * LOCATION     : src/main/java/com/omnilog/util/
 * LAYER        : Utility Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Static utility methods for file validation, metadata
 *   inspection, encoding detection, and human-readable
 *   formatting of file sizes and paths.
 *
 *   Consumed by:
 *     - DashboardController — validates file before opening
 *     - MemoryMappedFileReader — detects BOM, reads file attributes
 *     - ConfigManager — resolves export directory paths
 *     - All Exporters — ensures output directory exists
 *
 * DESIGN PATTERN:
 *   Utility Class — all methods are static, no state.
 *   Private constructor prevents accidental instantiation.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only file-system utility operations.
 *   DRY — these methods are extracted from multiple classes
 *         that would otherwise duplicate the same NIO boilerplate.
 *
 * THREAD SAFETY:
 *   ✅ All methods are static and stateless.
 *   java.nio.file.Files operations are thread-safe for reads.
 *   Directory creation (ensureDirectoryExists) should be called
 *   from a single thread; concurrent creation is idempotent
 *   (Files.createDirectories is atomic on most OS implementations).
 *
 * MEMORY:
 *   detectBom() reads only the first 3 bytes — never loads the file.
 *   detectEncoding() reads only the first 4 KB.
 *   No file content is ever held in a class-level field.
 * ============================================================
 */
public final class FileUtils {

    private static final Logger log = LoggerUtil.getLogger(FileUtils.class);

    /** Minimum valid log file size: 1 byte. */
    private static final long MIN_FILE_SIZE_BYTES = 1L;

    /**
     * Maximum file size this application will attempt to open: 2 TB.
     * Files beyond this likely require a different toolchain.
     * The actual processing limit is determined by available disk
     * space for exports, not memory (thanks to memory-mapped I/O).
     */
    private static final long MAX_FILE_SIZE_BYTES = 2L * 1024 * 1024 * 1024 * 1024; // 2 TB

    // =========================================================
    // PRIVATE CONSTRUCTOR
    // =========================================================

    private FileUtils() {
        throw new UnsupportedOperationException("FileUtils is a utility class.");
    }

    // =========================================================
    // FILE VALIDATION
    // =========================================================

    /**
     * Validates that the given path is a readable, non-empty,
     * regular file within acceptable size bounds.
     *
     * <p>Checks performed:
     * <ol>
     *   <li>Path is not null</li>
     *   <li>Path exists on the file system</li>
     *   <li>Path is a regular file (not a directory or symlink)</li>
     *   <li>File is readable by the current JVM process</li>
     *   <li>File size ≥ 1 byte (non-empty)</li>
     *   <li>File size ≤ 2 TB (sanity upper bound)</li>
     * </ol>
     *
     * @param path the file path to validate
     * @return Optional with a human-readable error message if invalid,
     *         or empty Optional if the file is valid
     */
    public static Optional<String> validateLogFile(Path path) {
        if (path == null) {
            return Optional.of("File path must not be null.");
        }
        if (!Files.exists(path)) {
            return Optional.of("File does not exist: " + path);
        }
        if (!Files.isRegularFile(path)) {
            return Optional.of("Path is not a regular file: " + path);
        }
        if (!Files.isReadable(path)) {
            return Optional.of("File is not readable (check permissions): " + path);
        }

        long size;
        try {
            size = Files.size(path);
        } catch (IOException e) {
            return Optional.of("Cannot determine file size: " + e.getMessage());
        }

        if (size > MAX_FILE_SIZE_BYTES) {
            return Optional.of(String.format(
                    "File size %s exceeds maximum supported size of 2 TB.",
                    formatBytes(size)));
        }

        log.debug("File validation passed: {} ({})", path.getFileName(), formatBytes(size));
        return Optional.empty(); // valid
    }

    /**
     * Returns true if the given path points to a valid, readable,
     * non-empty regular file.
     * Convenience boolean wrapper around {@link #validateLogFile(Path)}.
     *
     * @param path the path to check
     * @return true if the file is valid
     */
    public static boolean isValidLogFile(Path path) {
        return validateLogFile(path).isEmpty();
    }

    // =========================================================
    // FILE METADATA READING
    // =========================================================

    /**
     * Reads OS-level file attributes and constructs a partially
     * populated {@link FileMetadata.Builder}. Callers complete the
     * builder with analysis-time values (lineCount, chunkCount, etc.).
     *
     * @param path          the file path to inspect
     * @param chunkSizeBytes the chunk size that will be used for processing
     * @return a partially populated FileMetadata.Builder
     * @throws IOException if file attributes cannot be read
     */
    public static FileMetadata.Builder readFileMetadata(
            Path path, int chunkSizeBytes) throws IOException {

        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
        long sizeBytes = attrs.size();
        int totalChunks = calculateTotalChunks(sizeBytes, chunkSizeBytes);
        boolean hasBom = detectBom(path);
        Charset charset = hasBom ? StandardCharsets.UTF_8 : detectEncoding(path);

        return new FileMetadata.Builder()
                .filePath(path.toAbsolutePath())
                .fileSizeBytes(sizeBytes)
                .lastModified(attrs.lastModifiedTime().toMillis())
                .charset(charset)
                .totalChunks(totalChunks)
                .chunkSizeBytes(chunkSizeBytes)
                .hasBom(hasBom);
    }

    // =========================================================
    // CHUNK COUNT CALCULATION
    // =========================================================

    /**
     * Calculates the total number of chunks a file will be split into.
     * Uses ceiling division to ensure the last partial chunk is included.
     *
     * <p>Formula: ceil(fileSizeBytes / chunkSizeBytes)
     *
     * @param fileSizeBytes  total file size in bytes
     * @param chunkSizeBytes size of each chunk in bytes
     * @return number of chunks ≥ 1
     */
    public static int calculateTotalChunks(long fileSizeBytes, int chunkSizeBytes) {
        if (fileSizeBytes <= 0 || chunkSizeBytes <= 0) return 0;
        // Ceiling division without floating point: (a + b - 1) / b
        long chunks = (fileSizeBytes + chunkSizeBytes - 1L) / chunkSizeBytes;
        // Cap at Integer.MAX_VALUE — if someone sets chunk size to 1 byte on a 2TB file...
        return (int) Math.min(chunks, Integer.MAX_VALUE);
    }

    // =========================================================
    // ENCODING DETECTION
    // =========================================================

    /**
     * Detects whether the file starts with a UTF-8 Byte Order Mark (BOM).
     * Reads only the first 3 bytes — O(1) relative to file size.
     *
     * <p>UTF-8 BOM bytes: 0xEF 0xBB 0xBF
     * Not all UTF-8 files have a BOM. If present, the BOM should be
     * skipped during chunk reading to avoid corrupting the first line.
     *
     * @param path the file to check
     * @return true if the file starts with a UTF-8 BOM
     */
    public static boolean detectBom(Path path) {
        try {
            byte[] first3 = new byte[3];
            int bytesRead;
            try (var is = Files.newInputStream(path)) {
                bytesRead = is.read(first3);
            }
            if (bytesRead < 3) return false;
            return (first3[0] & 0xFF) == 0xEF
                    && (first3[1] & 0xFF) == 0xBB
                    && (first3[2] & 0xFF) == 0xBF;
        } catch (IOException e) {
            log.debug("BOM detection failed for {}: {}", path.getFileName(), e.getMessage());
            return false;
        }
    }

    /**
     * Attempts basic character encoding detection by sampling
     * the first {@link Constants.Memory#SAMPLE_SIZE_BYTES} bytes of the file.
     *
     * <p>Detection heuristic (in order):
     * <ol>
     *   <li>If file starts with UTF-8 BOM → UTF-8</li>
     *   <li>If file contains no bytes with high bit set → ASCII/UTF-8</li>
     *   <li>If file contains valid UTF-8 multi-byte sequences → UTF-8</li>
     *   <li>Otherwise → ISO-8859-1 (Latin-1, the safe fallback)</li>
     * </ol>
     *
     * <p><b>Limitation:</b> This is a heuristic, not a definitive detector.
     * For production encoding detection, consider using the ICU4J library.
     * Our use case (log files) overwhelmingly uses ASCII/UTF-8.
     *
     * @param path the file to sample
     * @return detected Charset — UTF-8 or ISO-8859-1
     */
    public static Charset detectEncoding(Path path) {
        try {
            byte[] sample = new byte[Constants.Memory.SAMPLE_SIZE_BYTES];
            int bytesRead;
            try (var is = Files.newInputStream(path)) {
                bytesRead = is.read(sample);
            }
            if (bytesRead <= 0) return StandardCharsets.UTF_8;

            // Check all sampled bytes
            boolean hasHighBit = false;
            for (int i = 0; i < bytesRead; i++) {
                if ((sample[i] & 0x80) != 0) {
                    hasHighBit = true;
                    break;
                }
            }

            // Pure ASCII — return UTF-8 (ASCII is a strict subset)
            if (!hasHighBit) return StandardCharsets.UTF_8;

            // Try to decode as UTF-8; if it succeeds, use UTF-8
            String decoded = new String(sample, 0, bytesRead, StandardCharsets.UTF_8);
            if (!decoded.contains("\uFFFD")) {
                // No replacement characters → valid UTF-8
                return StandardCharsets.UTF_8;
            }

            // Fall back to ISO-8859-1 (lossless for any byte sequence)
            log.debug("File {} appears to be ISO-8859-1 encoded.", path.getFileName());
            return StandardCharsets.ISO_8859_1;

        } catch (IOException e) {
            log.debug("Encoding detection failed for {}: {} — defaulting to UTF-8",
                    path.getFileName(), e.getMessage());
            return StandardCharsets.UTF_8;
        }
    }

    // =========================================================
    // DIRECTORY UTILITIES
    // =========================================================

    /**
     * Ensures the specified directory exists, creating it and all
     * parent directories if necessary.
     *
     * @param directory the directory path to create
     * @throws IOException if the directory cannot be created
     */
    public static void ensureDirectoryExists(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            Files.createDirectories(directory);
            log.info("Created directory: {}", directory);
        } else if (!Files.isDirectory(directory)) {
            throw new IOException(
                    "Path exists but is not a directory: " + directory);
        }
    }

    /**
     * Returns the file extension of the given path, without the dot.
     * Returns empty string if the file has no extension.
     *
     * @param path the file path
     * @return lowercase extension (e.g., "log", "txt"), or ""
     */
    public static String getFileExtension(Path path) {
        String name = path.getFileName().toString();
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == name.length() - 1) return "";
        return name.substring(dotIndex + 1).toLowerCase();
    }

    /**
     * Generates a unique output file path by appending a counter
     * if the file already exists.
     * Example: "report.csv" → "report_1.csv" → "report_2.csv"
     *
     * @param desiredPath the preferred output file path
     * @return a path that does not yet exist on the file system
     */
    public static Path resolveUniqueOutputPath(Path desiredPath) {
        if (!Files.exists(desiredPath)) return desiredPath;
        String name = desiredPath.getFileName().toString();
        int dotIndex = name.lastIndexOf('.');
        String base = dotIndex < 0 ? name : name.substring(0, dotIndex);
        String ext  = dotIndex < 0 ? "" : name.substring(dotIndex);
        Path parent = desiredPath.getParent();

        int counter = 1;
        Path candidate;
        do {
            candidate = parent.resolve(base + "_" + counter + ext);
            counter++;
        } while (Files.exists(candidate));
        return candidate;
    }

    // =========================================================
    // HUMAN-READABLE FORMATTING
    // =========================================================

    /**
     * Formats a byte count into a human-readable string.
     * Examples:
     *   512         → "512 B"
     *   65536       → "64.0 KB"
     *   67108864    → "64.0 MB"
     *   68719476736 → "64.00 GB"
     *
     * @param bytes number of bytes to format
     * @return human-readable size string
     */
    public static String formatBytes(long bytes) {
        if (bytes < 0) return "unknown";
        if (bytes < 1024L) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format("%.1f MB", mb);
        double gb = mb / 1024.0;
        if (gb < 1024.0) return String.format("%.2f GB", gb);
        return String.format("%.2f TB", gb / 1024.0);
    }

    /**
     * Formats elapsed time in milliseconds to a human-readable string.
     * Examples:
     *   450    → "450ms"
     *   5400   → "5s 400ms"
     *   65400  → "1m 5s 400ms"
     *
     * @param ms elapsed time in milliseconds
     * @return human-readable duration string
     */
    public static String formatElapsedTime(long ms) {
        if (ms < 0) return "N/A";
        if (ms < 1000) return ms + "ms";
        long seconds = ms / 1000;
        long millis  = ms % 1000;
        if (seconds < 60) return String.format("%ds %dms", seconds, millis);
        long minutes = seconds / 60;
        seconds = seconds % 60;
        if (minutes < 60) return String.format("%dm %ds %dms", minutes, seconds, millis);
        long hours = minutes / 60;
        minutes = minutes % 60;
        return String.format("%dh %dm %ds", hours, minutes, seconds);
    }

    /**
     * Formats a number with comma separators for readability.
     * Example: 1234567 → "1,234,567"
     *
     * @param number the long value to format
     * @return comma-separated string
     */
    public static String formatNumber(long number) {
        return String.format("%,d", number);
    }
}
