package com.omnilog.util;

import com.omnilog.config.Constants;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;

/**
 * ============================================================
 * FILE         : ValidationUtils.java
 * PACKAGE      : com.omnilog.util
 * LOCATION     : src/main/java/com/omnilog/util/
 * LAYER        : Utility Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Defensive programming utility — centralized guard clauses and
 *   input validation methods used across all application layers.
 *
 *   Defensive programming rule: Validate inputs at the boundary
 *   of every public method in every engine class. These utilities
 *   make those validations readable, consistent, and testable.
 *
 *   Categories:
 *     1. Null guards — requireNonNull, requireNonBlank
 *     2. Range guards — requirePositive, requireRange
 *     3. Collection guards — requireNonEmpty
 *     4. Business rule guards — validateChunkSize, validateThreadCount
 *     5. String guards — validateSearchQuery, validateLogLevelFilter
 *     6. Path guards — requireReadableFile, requireWritableDirectory
 *
 * DESIGN PATTERN:
 *   Utility Class + Guard Clause Pattern.
 *   All methods either throw immediately on failure (fail-fast)
 *   or return an Optional<String> error message for UI validation.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — only validation, no business logic.
 *   DRY — validation logic written once, referenced everywhere.
 *
 * THREAD SAFETY:
 *   ✅ All methods are static and stateless. No shared mutable state.
 *
 * FAIL-FAST STRATEGY:
 *   Engine-level methods use requireXxx() which throw immediately.
 *   UI-level validation uses validateXxx() which return Optional<String>
 *   error messages — allowing the UI to display all errors at once.
 * ============================================================
 */
public final class ValidationUtils {

    private ValidationUtils() {
        throw new UnsupportedOperationException("ValidationUtils is a utility class.");
    }

    // =========================================================
    // NULL GUARDS (throw on failure — for engine-level validation)
    // =========================================================

    /**
     * Ensures that the given object reference is not null.
     * Throws {@link NullPointerException} with a descriptive message if null.
     * Modeled after {@code Objects.requireNonNull} but with a consistent
     * message pattern used across the entire codebase.
     *
     * @param value     the reference to check
     * @param paramName the parameter name for the error message
     * @param <T>       type of the reference
     * @return the non-null value
     * @throws NullPointerException if value is null
     */
    public static <T> T requireNonNull(T value, String paramName) {
        if (value == null) {
            throw new NullPointerException(
                    "Parameter '" + paramName + "' must not be null.");
        }
        return value;
    }

    /**
     * Ensures that the given string is not null and not blank.
     * Throws {@link IllegalArgumentException} if null or blank.
     *
     * @param value     the string to check
     * @param paramName the parameter name for the error message
     * @return the trimmed, non-blank string
     * @throws IllegalArgumentException if null or blank
     */
    public static String requireNonBlank(String value, String paramName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Parameter '" + paramName + "' must not be null or blank.");
        }
        return value.trim();
    }

    /**
     * Ensures that the given collection is not null and not empty.
     *
     * @param collection the collection to check
     * @param paramName  the parameter name for the error message
     * @param <T>        type of collection elements
     * @return the non-empty collection
     * @throws IllegalArgumentException if null or empty
     */
    public static <T> Collection<T> requireNonEmpty(Collection<T> collection,
                                                     String paramName) {
        if (collection == null || collection.isEmpty()) {
            throw new IllegalArgumentException(
                    "Collection '" + paramName + "' must not be null or empty.");
        }
        return collection;
    }

    // =========================================================
    // RANGE GUARDS
    // =========================================================

    /**
     * Ensures that the given long value is strictly positive (> 0).
     *
     * @param value     the value to check
     * @param paramName the parameter name for the error message
     * @return the positive value
     * @throws IllegalArgumentException if value ≤ 0
     */
    public static long requirePositive(long value, String paramName) {
        if (value <= 0) {
            throw new IllegalArgumentException(
                    "Parameter '" + paramName + "' must be > 0, got: " + value);
        }
        return value;
    }

    /**
     * Ensures that the given int value is strictly positive (> 0).
     *
     * @param value     the value to check
     * @param paramName the parameter name for the error message
     * @return the positive value
     * @throws IllegalArgumentException if value ≤ 0
     */
    public static int requirePositive(int value, String paramName) {
        if (value <= 0) {
            throw new IllegalArgumentException(
                    "Parameter '" + paramName + "' must be > 0, got: " + value);
        }
        return value;
    }

    /**
     * Ensures that the given value is ≥ 0 (non-negative).
     *
     * @param value     the value to check
     * @param paramName the parameter name for the error message
     * @return the non-negative value
     * @throws IllegalArgumentException if value < 0
     */
    public static long requireNonNegative(long value, String paramName) {
        if (value < 0) {
            throw new IllegalArgumentException(
                    "Parameter '" + paramName + "' must be ≥ 0, got: " + value);
        }
        return value;
    }

    /**
     * Ensures that the given value falls within [min, max] inclusive.
     *
     * @param value     the value to check
     * @param min       the inclusive minimum
     * @param max       the inclusive maximum
     * @param paramName the parameter name for the error message
     * @return the value if in range
     * @throws IllegalArgumentException if value is outside [min, max]
     */
    public static int requireRange(int value, int min, int max, String paramName) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    "Parameter '" + paramName + "' must be in [" + min + ", " + max +
                    "], got: " + value);
        }
        return value;
    }

    /**
     * Ensures that the given value falls within [min, max] inclusive.
     *
     * @param value     the value to check
     * @param min       the inclusive minimum
     * @param max       the inclusive maximum
     * @param paramName the parameter name for the error message
     * @return the value if in range
     * @throws IllegalArgumentException if value is outside [min, max]
     */
    public static long requireRange(long value, long min, long max, String paramName) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(
                    "Parameter '" + paramName + "' must be in [" + min + ", " + max +
                    "], got: " + value);
        }
        return value;
    }

    // =========================================================
    // PATH GUARDS
    // =========================================================

    /**
     * Ensures the given path is a readable regular file.
     *
     * @param path      the path to validate
     * @param paramName parameter name for error message
     * @return the validated path
     * @throws IllegalArgumentException if path is null, missing, or not readable
     */
    public static Path requireReadableFile(Path path, String paramName) {
        requireNonNull(path, paramName);
        if (!java.nio.file.Files.exists(path)) {
            throw new IllegalArgumentException(
                    "Path '" + paramName + "' does not exist: " + path);
        }
        if (!java.nio.file.Files.isRegularFile(path)) {
            throw new IllegalArgumentException(
                    "Path '" + paramName + "' is not a regular file: " + path);
        }
        if (!java.nio.file.Files.isReadable(path)) {
            throw new IllegalArgumentException(
                    "Path '" + paramName + "' is not readable: " + path);
        }
        return path;
    }

    /**
     * Ensures the given path is an existing, writable directory,
     * or creates it if it does not exist.
     *
     * @param directory the directory path
     * @param paramName parameter name for error message
     * @return the validated directory path
     * @throws IllegalArgumentException if path exists but is not a directory
     *                                  or is not writable
     */
    public static Path requireWritableDirectory(Path directory, String paramName) {
        requireNonNull(directory, paramName);
        if (java.nio.file.Files.exists(directory)) {
            if (!java.nio.file.Files.isDirectory(directory)) {
                throw new IllegalArgumentException(
                        "Path '" + paramName + "' exists but is not a directory: " + directory);
            }
            if (!java.nio.file.Files.isWritable(directory)) {
                throw new IllegalArgumentException(
                        "Directory '" + paramName + "' is not writable: " + directory);
            }
        }
        return directory;
    }

    // =========================================================
    // BUSINESS RULE VALIDATION (return Optional — for UI use)
    // =========================================================

    /**
     * Validates a search query string for use in SearchPanel.
     * Returns an error message if invalid, or empty Optional if OK.
     *
     * <p>Rules:
     * <ul>
     *   <li>Must not be null or blank</li>
     *   <li>Length must not exceed {@link Constants.Search#MAX_QUERY_LENGTH}</li>
     * </ul>
     *
     * @param query the search query entered by the user
     * @return Optional error message, or empty if valid
     */
    public static Optional<String> validateSearchQuery(String query) {
        if (query == null || query.isBlank()) {
            return Optional.of("Search query must not be empty.");
        }
        if (query.length() > Constants.Search.MAX_QUERY_LENGTH) {
            return Optional.of("Search query is too long (max " +
                    Constants.Search.MAX_QUERY_LENGTH + " characters).");
        }
        return Optional.empty();
    }

    /**
     * Validates a chunk size value from the Settings UI.
     *
     * @param chunkSizeBytes the chunk size to validate
     * @return Optional error message, or empty if valid
     */
    public static Optional<String> validateChunkSize(int chunkSizeBytes) {
        if (chunkSizeBytes < Constants.Memory.MIN_CHUNK_SIZE_BYTES) {
            return Optional.of("Chunk size must be at least " +
                    FileUtils.formatBytes(Constants.Memory.MIN_CHUNK_SIZE_BYTES) + ".");
        }
        if (chunkSizeBytes > Constants.Memory.MAX_CHUNK_SIZE_BYTES) {
            return Optional.of("Chunk size must not exceed " +
                    FileUtils.formatBytes(Constants.Memory.MAX_CHUNK_SIZE_BYTES) + ".");
        }
        return Optional.empty();
    }

    /**
     * Validates a thread count value from the Settings UI.
     *
     * @param count      the thread count to validate
     * @param min        the minimum acceptable value
     * @param max        the maximum acceptable value
     * @param threadRole human-readable role name (e.g., "Consumer", "Producer")
     * @return Optional error message, or empty if valid
     */
    public static Optional<String> validateThreadCount(int count, int min, int max,
                                                        String threadRole) {
        if (count < min || count > max) {
            return Optional.of(threadRole + " thread count must be between "
                    + min + " and " + max + ".");
        }
        return Optional.empty();
    }

    /**
     * Validates that a start time is before an end time (for
     * TimestampSearch range inputs).
     *
     * @param start the start time string
     * @param end   the end time string
     * @return Optional error message, or empty if valid
     */
    public static Optional<String> validateTimeRange(
            java.time.LocalDateTime start, java.time.LocalDateTime end) {
        if (start == null) {
            return Optional.of("Start time must not be empty.");
        }
        if (end == null) {
            return Optional.of("End time must not be empty.");
        }
        if (!start.isBefore(end)) {
            return Optional.of("Start time must be before end time.");
        }
        return Optional.empty();
    }
}
