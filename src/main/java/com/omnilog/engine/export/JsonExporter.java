package com.omnilog.engine.export;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.FileUtils;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * ============================================================
 * FILE         : JsonExporter.java
 * PACKAGE      : com.omnilog.engine.export
 * LOCATION     : src/main/java/com/omnilog/engine/export/
 * LAYER        : Export Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Exports the analysis StatisticsReport to a pretty-printed
 *   UTF-8 JSON file using Jackson ObjectMapper.
 *
 *   OUTPUT STRUCTURE:
 *   {
 *     "fileMetadata": { ... },
 *     "summary": {
 *       "totalLines": 123456789,
 *       "parsedLines": 123400000,
 *       ...
 *     },
 *     "levelDistribution": { "INFO": 50000000, "ERROR": 1234, ... },
 *     "errorsByModule": { "com.example.Svc": 456, ... },
 *     "hourlyDistribution": { "2024-01-15 10": 12345, ... },
 *     "ipAccessCounts": { ... },
 *     "timestamps": {
 *       "first": "2024-01-15T10:00:00",
 *       "last":  "2024-01-16T23:59:59"
 *     },
 *     "performance": {
 *       "elapsedMs": 12500,
 *       "throughputLinesPerSecond": 9876543.21,
 *       "throughputBytesPerSecond": 1234567890.0
 *     }
 *   }
 *
 *   JACKSON CONFIGURATION:
 *   - JavaTimeModule: handles LocalDateTime serialization as ISO strings
 *   - INDENT_OUTPUT: pretty-printed for human readability
 *   - WRITE_DATES_AS_TIMESTAMPS=false: ISO-8601 strings, not epoch longs
 *
 * MEMORY:
 *   Jackson writes to an OutputStream (not a String) — no full JSON
 *   string is ever held in memory. The StatisticsReport is < 10 MB.
 * ============================================================
 */
public class JsonExporter implements ExportEngine {

    private static final Logger log = LoggerUtil.getLogger(JsonExporter.class);

    /** Shared, thread-safe ObjectMapper (Jackson ObjectMapper IS thread-safe). */
    private static final ObjectMapper MAPPER = createMapper();

    private Consumer<Double> progressCallback;

    @Override
    public void setProgressCallback(Consumer<Double> callback) {
        this.progressCallback = callback;
    }

    @Override
    public String getFormatName() { return "JSON"; }

    @Override
    public String getFileExtension() { return "json"; }

    @Override
    public ExportResult export(StatisticsReport report, Path outputPath) throws IOException {
        ValidationUtils.requireNonNull(report, "report");
        ValidationUtils.requireNonNull(outputPath, "outputPath");

        FileUtils.ensureDirectoryExists(outputPath.getParent());
        log.info("Exporting JSON to: {}", outputPath);
        long startMs = System.currentTimeMillis();
        reportProgress(0.05);

        // Build the export map (LinkedHashMap preserves insertion order)
        Map<String, Object> exportMap = buildExportMap(report);
        reportProgress(0.50);

        // Write to file via OutputStream (streaming — no full JSON string in heap)
        try (OutputStream os = Files.newOutputStream(outputPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            MAPPER.writeValue(os, exportMap);
        }

        reportProgress(1.0);
        long elapsedMs     = System.currentTimeMillis() - startMs;
        long fileSizeBytes = Files.size(outputPath);

        log.info("JSON export complete: {} in {}ms",
                FileUtils.formatBytes(fileSizeBytes), elapsedMs);

        return new ExportResult(outputPath, 1L, fileSizeBytes, elapsedMs, getFormatName());
    }

    // =========================================================
    // PRIVATE HELPERS
    // =========================================================

    private static Map<String, Object> buildExportMap(StatisticsReport report) {
        Map<String, Object> root = new LinkedHashMap<>();

        // File metadata
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("fileName", report.getFileMetadata().getFileName());
        meta.put("filePath", report.getFileMetadata().getFilePath().toString());
        meta.put("fileSizeBytes", report.getFileMetadata().getFileSizeBytes());
        meta.put("fileSizeFormatted", report.getFileMetadata().getFormattedSize());
        meta.put("detectedFormat", report.getFileMetadata().getDetectedFormat());
        meta.put("charset", report.getFileMetadata().getCharset().displayName());
        meta.put("totalChunks", report.getFileMetadata().getTotalChunks());
        root.put("fileMetadata", meta);

        // Summary
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalLines", report.getTotalLines());
        summary.put("parsedLines", report.getParsedLines());
        summary.put("blankLines", report.getBlankLines());
        summary.put("unparseableLines", report.getUnparseableLines());
        summary.put("errorRate", report.getErrorRatePercent());
        root.put("summary", summary);

        // Level distribution
        Map<String, Long> levels = new LinkedHashMap<>();
        levels.put("TRACE", report.getTraceCount());
        levels.put("DEBUG", report.getDebugCount());
        levels.put("INFO",  report.getInfoCount());
        levels.put("WARN",  report.getWarnCount());
        levels.put("ERROR", report.getErrorCount());
        levels.put("FATAL", report.getFatalCount());
        levels.put("UNKNOWN", report.getUnknownLevelCount());
        root.put("levelDistribution", levels);

        // Error modules
        root.put("errorsByModule", report.getTopErrorModules());

        // Hourly distribution
        root.put("hourlyDistribution", report.getHourlyDistribution());

        // IP access
        if (!report.getTopIpAddresses().isEmpty()) {
            root.put("ipAccessCounts", report.getTopIpAddresses());
        }

        // Timestamps
        Map<String, Object> timestamps = new LinkedHashMap<>();
        timestamps.put("first", report.getAnalysisStartTime());
        timestamps.put("last", report.getAnalysisEndTime());
        root.put("timestamps", timestamps);

        // Performance
        Map<String, Object> perf = new LinkedHashMap<>();
        perf.put("elapsedMs", report.getElapsedMs());
        perf.put("bytesProcessed", report.getFileMetadata().getFileSizeBytes());
        perf.put("throughputLinesPerSecond", report.getThroughputLinesPerSecond());
        perf.put("throughputBytesPerSecond", report.getThroughputBytesPerSecond());
        root.put("performance", perf);

        return root;
    }

    private static ObjectMapper createMapper() {
        ObjectMapper mapper = new ObjectMapper();
        // Register Java 8 time types (LocalDateTime → ISO string)
        mapper.registerModule(new JavaTimeModule());
        // Enable pretty-printing
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        // Write LocalDateTime as ISO-8601 strings, not epoch timestamps
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return mapper;
    }

    private void reportProgress(double progress) {
        if (progressCallback != null) {
            try { progressCallback.accept(progress); } catch (Exception ignored) {}
        }
    }
}
