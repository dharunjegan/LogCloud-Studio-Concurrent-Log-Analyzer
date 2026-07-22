package com.omnilog.engine.export;

import com.omnilog.config.Constants;
import com.omnilog.model.LogLevel;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.FileUtils;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.function.Consumer;

/**
 * ============================================================
 * FILE         : CsvExporter.java
 * PACKAGE      : com.omnilog.engine.export
 * LOCATION     : src/main/java/com/omnilog/engine/export/
 * LAYER        : Export Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Exports the analysis StatisticsReport to a UTF-8 CSV file.
 *
 *   CSV OUTPUT STRUCTURE:
 *   Section 1: FILE METADATA
 *     File Name, File Size, Analysis Duration, Format, Charset, Chunks
 *
 *   Section 2: LEVEL DISTRIBUTION SUMMARY
 *     Level, Count, Percentage
 *     TRACE, 1234, 0.1%
 *     DEBUG, 56789, ...
 *
 *   Section 3: TOP ERROR MODULES
 *     Module, Error Count
 *     com.example.Service, 456
 *
 *   Section 4: HOURLY DISTRIBUTION
 *     Hour, Count
 *     "2024-01-15 10", 12345
 *
 *   Section 5: IP ACCESS COUNTS (if Apache log)
 *     IP Address, Count
 *     192.168.1.1, 789
 *
 *   STREAMING WRITE:
 *   Uses BufferedWriter (8 KB buffer) — writes row by row.
 *   Only the StatisticsReport is in memory — no LogEntry list.
 *   The report itself is small (counts, maps — < 1 MB).
 *
 * THREAD SAFETY:
 *   export() is NOT synchronized — each call creates its own
 *   BufferedWriter. Safe to call from different threads on
 *   different file paths.
 * ============================================================
 */
public class CsvExporter implements ExportEngine {

    private static final Logger log = LoggerUtil.getLogger(CsvExporter.class);

    private Consumer<Double> progressCallback;

    @Override
    public void setProgressCallback(Consumer<Double> callback) {
        this.progressCallback = callback;
    }

    @Override
    public String getFormatName() { return "CSV"; }

    @Override
    public String getFileExtension() { return "csv"; }

    @Override
    public ExportResult export(StatisticsReport report, Path outputPath) throws IOException {
        ValidationUtils.requireNonNull(report, "report");
        ValidationUtils.requireNonNull(outputPath, "outputPath");

        // Ensure parent directory exists
        FileUtils.ensureDirectoryExists(outputPath.getParent());

        log.info("Exporting CSV to: {}", outputPath);
        long startMs = System.currentTimeMillis();
        long rowsWritten = 0L;

        try (BufferedWriter writer = Files.newBufferedWriter(
                outputPath, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {

            // =====================================================
            // SECTION 1: FILE METADATA
            // =====================================================
            writer.write("=== FILE METADATA ===");
            writer.newLine();
            writeCsvRow(writer, "File Name",
                    report.getFileMetadata().getFileName());
            writeCsvRow(writer, "File Path",
                    report.getFileMetadata().getFilePath().toString());
            writeCsvRow(writer, "File Size",
                    report.getFileMetadata().getFormattedSize());
            writeCsvRow(writer, "Analysis Duration",
                    FileUtils.formatElapsedTime(report.getElapsedMs()));
            writeCsvRow(writer, "Log Format",
                    report.getFileMetadata().getDetectedFormat());
            writeCsvRow(writer, "Charset",
                    report.getFileMetadata().getCharset().displayName());
            writeCsvRow(writer, "Total Chunks",
                    String.valueOf(report.getFileMetadata().getTotalChunks()));
            writeCsvRow(writer, "Total Lines",
                    FormatUtils.formatCount(report.getTotalLines()));
            writeCsvRow(writer, "Parsed Lines",
                    FormatUtils.formatCount(report.getParsedLines()));
            writeCsvRow(writer, "Blank Lines",
                    FormatUtils.formatCount(report.getBlankLines()));
            writeCsvRow(writer, "Unparseable Lines",
                    FormatUtils.formatCount(report.getUnparseableLines()));
            writeCsvRow(writer, "Throughput (lines/sec)",
                    FormatUtils.formatThroughputLines(report.getThroughputLinesPerSecond()));
            writer.newLine();
            rowsWritten += 12;
            reportProgress(0.15);

            // =====================================================
            // SECTION 2: LEVEL DISTRIBUTION
            // =====================================================
            writer.write("=== LEVEL DISTRIBUTION ===");
            writer.newLine();
            writeCsvHeader(writer, "Level", "Count", "Percentage");
            rowsWritten++;

            long total = report.getParsedLines();
            for (LogLevel level : LogLevel.values()) {
                long count = report.getCountForLevel(level);
                if (count > 0) {
                    double pct = total > 0 ? (count * 100.0) / total : 0.0;
                    writeCsvRow(writer,
                            level.getDisplayName(),
                            FormatUtils.formatCount(count),
                            FormatUtils.formatPercent(pct));
                    rowsWritten++;
                }
            }
            writer.newLine();
            reportProgress(0.35);

            // =====================================================
            // SECTION 3: TOP ERROR MODULES
            // =====================================================
            if (!report.getTopErrorModules().isEmpty()) {
                writer.write("=== TOP ERROR MODULES (TOP " +
                        Constants.Statistics.TOP_N_RESULTS + ") ===");
                writer.newLine();
                writeCsvHeader(writer, "Module", "Error Count");
                rowsWritten++;

                report.getTopErrorModules().entrySet().stream()
                        .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                        .limit(Constants.Statistics.TOP_N_RESULTS)
                        .forEach(e -> {
                            try {
                                writeCsvRow(writer, e.getKey(),
                                        FormatUtils.formatCount(e.getValue()));
                            } catch (IOException ignored) {}
                        });
                rowsWritten += Math.min(report.getTopErrorModules().size(),
                        Constants.Statistics.TOP_N_RESULTS);
                writer.newLine();
            }
            reportProgress(0.55);

            // =====================================================
            // SECTION 4: HOURLY DISTRIBUTION
            // =====================================================
            if (!report.getHourlyDistribution().isEmpty()) {
                writer.write("=== HOURLY DISTRIBUTION ===");
                writer.newLine();
                writeCsvHeader(writer, "Hour", "Count");
                rowsWritten++;

                report.getHourlyDistribution().entrySet().stream()
                        .sorted(Map.Entry.comparingByKey())
                        .forEach(e -> {
                            try {
                                writeCsvRow(writer, e.getKey(),
                                        FormatUtils.formatCount(e.getValue()));
                            } catch (IOException ignored) {}
                        });
                rowsWritten += report.getHourlyDistribution().size();
                writer.newLine();
            }
            reportProgress(0.80);

            // =====================================================
            // SECTION 5: IP ACCESS COUNTS
            // =====================================================
            if (!report.getTopIpAddresses().isEmpty()) {
                writer.write("=== IP ACCESS COUNTS (TOP " +
                        Constants.Statistics.TOP_N_RESULTS + ") ===");
                writer.newLine();
                writeCsvHeader(writer, "IP Address", "Count");
                rowsWritten++;

                report.getTopIpAddresses().entrySet().stream()
                        .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                        .limit(Constants.Statistics.TOP_N_RESULTS)
                        .forEach(e -> {
                            try {
                                writeCsvRow(writer, e.getKey(),
                                        FormatUtils.formatCount(e.getValue()));
                            } catch (IOException ignored) {}
                        });
            }
            reportProgress(1.0);
        }

        long elapsedMs  = System.currentTimeMillis() - startMs;
        long fileSizeBytes = Files.size(outputPath);

        log.info("CSV export complete: {} rows, {} in {}ms",
                rowsWritten, FileUtils.formatBytes(fileSizeBytes), elapsedMs);

        return new ExportResult(outputPath, rowsWritten, fileSizeBytes, elapsedMs, getFormatName());
    }

    // =========================================================
    // CSV HELPERS
    // =========================================================

    /**
     * Writes a CSV header row with the given column names.
     */
    private static void writeCsvHeader(BufferedWriter writer,
                                        String... columns) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < columns.length; i++) {
            if (i > 0) sb.append(Constants.Export.CSV_DELIMITER);
            sb.append(escapeCsv(columns[i]));
        }
        writer.write(sb.toString());
        writer.newLine();
    }

    /**
     * Writes a CSV data row with the given values.
     */
    private static void writeCsvRow(BufferedWriter writer,
                                     String... values) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) sb.append(Constants.Export.CSV_DELIMITER);
            sb.append(escapeCsv(values[i] != null ? values[i] : ""));
        }
        writer.write(sb.toString());
        writer.newLine();
    }

    /**
     * Escapes a CSV value by wrapping in double quotes if it contains
     * commas, double quotes, or newlines. Doubles any embedded double quotes.
     */
    private static String escapeCsv(String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private void reportProgress(double progress) {
        if (progressCallback != null) {
            try { progressCallback.accept(progress); } catch (Exception ignored) {}
        }
    }
}
