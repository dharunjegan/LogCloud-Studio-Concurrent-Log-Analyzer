package com.omnilog.util;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;

/**
 * ============================================================
 * FILE         : FormatUtils.java
 * PACKAGE      : com.omnilog.util
 * LOCATION     : src/main/java/com/omnilog/util/
 * LAYER        : Utility Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Stateless utility methods for formatting numbers, timestamps,
 *   throughput values, and percentages for display in the JavaFX
 *   UI and export reports.
 *
 *   Centralizes all formatting logic to ensure:
 *     - Consistent number formatting (locale, decimal places)
 *     - Consistent timestamp display across table, chart, export
 *     - Consistent throughput units (lines/sec vs K lines/sec vs M lines/sec)
 *
 *   Used by:
 *     - DashboardView — stats cards formatting
 *     - BenchmarkWindow — throughput display
 *     - ChartsView — chart axis labels
 *     - All Exporters — CSV/PDF/Excel cell formatting
 *     - SearchPanel — result count display
 *
 * DESIGN PATTERN:
 *   Utility Class — static methods, private constructor.
 *
 * THREAD SAFETY:
 *   ✅ All methods are stateless. DateTimeFormatter and
 *   DecimalFormat instances are created locally per call
 *   (DateTimeFormatter is immutable; DecimalFormat is NOT
 *   thread-safe so we never share instances).
 *   The thread-local approach is used where performance matters.
 *
 * PERFORMANCE:
 *   NumberFormat/DecimalFormat are thread-local to avoid
 *   the overhead of creating new instances on every call
 *   while also avoiding thread-contention on shared instances.
 * ============================================================
 */
public final class FormatUtils {

    // =========================================================
    // SHARED DATE FORMATTERS (immutable — thread-safe)
    // =========================================================

    /** UI display format: "2024-01-15 10:30:00.123" */
    public static final DateTimeFormatter FMT_DISPLAY =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /** Short UI format: "2024-01-15 10:30:00" */
    public static final DateTimeFormatter FMT_DISPLAY_SHORT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** ISO 8601: "2024-01-15T10:30:00" */
    public static final DateTimeFormatter FMT_ISO =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    /** Hourly bucket key: "2024-01-15 10" */
    public static final DateTimeFormatter FMT_HOURLY_BUCKET =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH");

    /** Chart axis label: "Jan 15 10:00" */
    public static final DateTimeFormatter FMT_CHART_AXIS =
            DateTimeFormatter.ofPattern("MMM dd HH:mm");

    /** File name safe timestamp: "2024-01-15_10-30-00" */
    public static final DateTimeFormatter FMT_FILENAME_SAFE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    // =========================================================
    // THREAD-LOCAL NUMBER FORMATTERS
    // DecimalFormat is NOT thread-safe — we use ThreadLocal.
    // ThreadLocal ensures each thread gets its own instance.
    // =========================================================

    /** Thread-local decimal formatter: 2 decimal places */
    private static final ThreadLocal<DecimalFormat> DECIMAL_2 =
            ThreadLocal.withInitial(() -> new DecimalFormat("#,##0.00"));

    /** Thread-local decimal formatter: 1 decimal place */
    private static final ThreadLocal<DecimalFormat> DECIMAL_1 =
            ThreadLocal.withInitial(() -> new DecimalFormat("#,##0.0"));

    /** Thread-local integer formatter: comma-separated */
    private static final ThreadLocal<NumberFormat> INTEGER_FMT =
            ThreadLocal.withInitial(() -> NumberFormat.getIntegerInstance(Locale.US));

    // =========================================================
    // PRIVATE CONSTRUCTOR
    // =========================================================

    private FormatUtils() {
        throw new UnsupportedOperationException("FormatUtils is a utility class.");
    }

    // =========================================================
    // NUMBER FORMATTING
    // =========================================================

    /**
     * Formats a long integer with comma separators.
     * Example: 1234567 → "1,234,567"
     *
     * @param value the value to format
     * @return comma-separated integer string
     */
    public static String formatCount(long value) {
        return INTEGER_FMT.get().format(value);
    }

    /**
     * Formats a double with 2 decimal places and comma separators.
     * Example: 1234567.891 → "1,234,567.89"
     *
     * @param value the value to format
     * @return formatted decimal string
     */
    public static String formatDecimal2(double value) {
        return DECIMAL_2.get().format(value);
    }

    /**
     * Formats a double with 1 decimal place.
     * Example: 64.123 → "64.1"
     *
     * @param value the value to format
     * @return formatted decimal string
     */
    public static String formatDecimal1(double value) {
        return DECIMAL_1.get().format(value);
    }

    /**
     * Formats a percentage value (0.0–100.0) with 1 decimal place and "%" suffix.
     * Example: 98.6 → "98.6%"
     *
     * @param percent the percentage value
     * @return formatted percentage string
     */
    public static String formatPercent(double percent) {
        return DECIMAL_1.get().format(percent) + "%";
    }

    // =========================================================
    // THROUGHPUT FORMATTING
    //
    // Throughput values span a very wide range:
    //   - Small files: hundreds of lines/sec
    //   - Large files with fast hardware: millions of lines/sec
    // Auto-scaling formatting improves readability across this range.
    // =========================================================

    /**
     * Formats a lines-per-second throughput value with auto-scaling.
     * Scales automatically from lines/sec to K lines/sec to M lines/sec.
     *
     * <p>Examples:
     * <pre>
     *   450.0     → "450 lines/sec"
     *   12500.0   → "12.5K lines/sec"
     *   1234567.0 → "1.23M lines/sec"
     * </pre>
     *
     * @param linesPerSecond raw throughput in lines/second
     * @return auto-scaled human-readable string
     */
    public static String formatThroughputLines(double linesPerSecond) {
        if (linesPerSecond < 0) return "N/A";
        if (linesPerSecond < 1_000) {
            return String.format("%.0f lines/sec", linesPerSecond);
        }
        if (linesPerSecond < 1_000_000) {
            return String.format("%.1fK lines/sec", linesPerSecond / 1_000.0);
        }
        return String.format("%.2fM lines/sec", linesPerSecond / 1_000_000.0);
    }

    /**
     * Formats a bytes-per-second throughput value with auto-scaling.
     * Scales from B/sec to KB/sec to MB/sec to GB/sec.
     *
     * <p>Examples:
     * <pre>
     *   512.0         → "512.0 B/sec"
     *   65536.0       → "64.0 KB/sec"
     *   67108864.0    → "64.00 MB/sec"
     *   10737418240.0 → "10.00 GB/sec"
     * </pre>
     *
     * @param bytesPerSecond raw throughput in bytes/second
     * @return auto-scaled human-readable string
     */
    public static String formatThroughputBytes(double bytesPerSecond) {
        if (bytesPerSecond < 0) return "N/A";
        if (bytesPerSecond < 1_024) {
            return String.format("%.1f B/sec", bytesPerSecond);
        }
        double kb = bytesPerSecond / 1_024.0;
        if (kb < 1_024) {
            return String.format("%.1f KB/sec", kb);
        }
        double mb = kb / 1_024.0;
        if (mb < 1_024) {
            return String.format("%.2f MB/sec", mb);
        }
        return String.format("%.2f GB/sec", mb / 1_024.0);
    }

    // =========================================================
    // TIMESTAMP FORMATTING
    // =========================================================

    /**
     * Formats a {@link LocalDateTime} for display in the UI table.
     * Format: "2024-01-15 10:30:00.123"
     *
     * @param dt the datetime to format; null returns "—"
     * @return formatted string
     */
    public static String formatForDisplay(LocalDateTime dt) {
        return dt != null ? dt.format(FMT_DISPLAY) : "—";
    }

    /**
     * Formats a {@link LocalDateTime} for export in ISO 8601.
     * Format: "2024-01-15T10:30:00"
     *
     * @param dt the datetime to format; null returns ""
     * @return ISO formatted string
     */
    public static String formatForExport(LocalDateTime dt) {
        return dt != null ? dt.format(FMT_ISO) : "";
    }

    /**
     * Formats a {@link LocalDateTime} as an hourly bucket key.
     * Used by StatisticsCollector to build the hourlyDistribution map.
     * Format: "2024-01-15 10"
     *
     * @param dt the datetime; null returns "unknown"
     * @return hourly bucket key string
     */
    public static String formatHourlyBucket(LocalDateTime dt) {
        return dt != null ? dt.format(FMT_HOURLY_BUCKET) : "unknown";
    }

    /**
     * Formats a {@link LocalDateTime} for chart axis labels.
     * Format: "Jan 15 10:00"
     *
     * @param dt the datetime; null returns ""
     * @return chart label string
     */
    public static String formatForChart(LocalDateTime dt) {
        return dt != null ? dt.format(FMT_CHART_AXIS) : "";
    }

    /**
     * Formats a {@link LocalDateTime} into a string safe for use
     * as a file name component (no colons or slashes).
     * Format: "2024-01-15_10-30-00"
     *
     * @param dt the datetime; null returns "unknown"
     * @return file-name-safe string
     */
    public static String formatForFileName(LocalDateTime dt) {
        return dt != null ? dt.format(FMT_FILENAME_SAFE) : "unknown";
    }

    // =========================================================
    // TIMESTAMP PARSING
    // =========================================================

    /**
     * Attempts to parse a timestamp string using multiple common formats.
     * Tries formats in order until one succeeds.
     *
     * <p>Supported formats:
     * <ul>
     *   <li>"yyyy-MM-dd HH:mm:ss.SSS" (Logback default)</li>
     *   <li>"yyyy-MM-dd HH:mm:ss,SSS" (Log4j with comma)</li>
     *   <li>"yyyy-MM-dd HH:mm:ss"</li>
     *   <li>"yyyy-MM-dd'T'HH:mm:ss.SSS" (ISO 8601 with millis)</li>
     *   <li>"yyyy-MM-dd'T'HH:mm:ss" (ISO 8601)</li>
     *   <li>"yyyy-MM-dd HH:mm:ss.SSSSSSSSS" (nanoseconds)</li>
     * </ul>
     *
     * @param timestampStr the raw timestamp string from a log line
     * @return Optional containing parsed LocalDateTime, or empty if unparseable
     */
    public static Optional<LocalDateTime> parseTimestamp(String timestampStr) {
        if (timestampStr == null || timestampStr.isBlank()) return Optional.empty();

        for (DateTimeFormatter fmt : TIMESTAMP_FORMATS) {
            try {
                return Optional.of(LocalDateTime.parse(timestampStr.trim(), fmt));
            } catch (DateTimeParseException ignored) {
                // Try next format
            }
        }
        return Optional.empty();
    }

    /** All timestamp formats tried by parseTimestamp(), in order of commonness. */
    private static final DateTimeFormatter[] TIMESTAMP_FORMATS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss,SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSSSSS"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSS"),
            DateTimeFormatter.ofPattern("dd/MMM/yyyy:HH:mm:ss Z", Locale.ENGLISH), // Apache
    };

    // =========================================================
    // MEMORY FORMATTING
    // =========================================================

    /**
     * Formats a byte count as MB with 1 decimal place.
     * Used in stats cards: "512.0 MB used"
     *
     * @param bytes byte count
     * @return e.g., "512.0 MB"
     */
    public static String formatMb(long bytes) {
        return DECIMAL_1.get().format(bytes / (1024.0 * 1024.0)) + " MB";
    }

    /**
     * Formats a nanosecond duration to a readable string.
     * Examples:
     *   450000      → "450 μs"
     *   5000000     → "5.00 ms"
     *   1500000000  → "1.50 sec"
     *
     * @param nanos duration in nanoseconds
     * @return human-readable duration
     */
    public static String formatNanos(long nanos) {
        if (nanos < 1_000) return nanos + " ns";
        if (nanos < 1_000_000) return String.format("%.1f μs", nanos / 1_000.0);
        if (nanos < 1_000_000_000) return String.format("%.2f ms", nanos / 1_000_000.0);
        return String.format("%.2f sec", nanos / 1_000_000_000.0);
    }
}
