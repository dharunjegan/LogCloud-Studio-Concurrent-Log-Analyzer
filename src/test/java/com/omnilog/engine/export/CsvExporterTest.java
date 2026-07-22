package com.omnilog.engine.export;

import com.omnilog.model.FileMetadata;
import com.omnilog.model.StatisticsReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================
 * FILE : CsvExporterTest.java
 * PACKAGE : com.omnilog.engine.export
 * AUTHOR : Principal Java Architect
 *
 * PURPOSE:
 * Unit tests for CsvExporter.
 * Validates that the export engine correctly formats a
 * StatisticsReport into a properly escaped CSV file structure.
 * ============================================================
 */
public class CsvExporterTest {

    @Test
    void testExportCsv(@TempDir Path tempDir) throws IOException {
        Path outputPath = tempDir.resolve("export.csv");

        // Use Builder pattern as required by FileMetadata
        FileMetadata metadata = new FileMetadata.Builder()
                .filePath(tempDir.resolve("sample.log"))
                .fileSizeBytes(1024)
                .charset(StandardCharsets.UTF_8)
                .detectedFormat("Generic")
                .totalChunks(1)
                .build();

        StatisticsReport report = new StatisticsReport.Builder()
                .fileMetadata(metadata)
                .totalLines(100)
                .parsedLines(98)
                .blankLines(1)
                .unparseableLines(1)
                .elapsedMs(1500)
                .throughputBytesPerSecond(1024.0 / 1.5)
                .traceCount(10)
                .debugCount(20)
                .infoCount(50)
                .warnCount(10)
                .errorCount(5)
                .fatalCount(3)
                .build();

        CsvExporter exporter = new CsvExporter();
        ExportEngine.ExportResult result = exporter.export(report, outputPath);

        assertNotNull(result, "Export result should not be null");
        assertTrue(Files.exists(outputPath), "CSV file should be created");
        assertEquals(outputPath, result.outputPath());

        List<String> lines = Files.readAllLines(outputPath, StandardCharsets.UTF_8);
        assertFalse(lines.isEmpty(), "CSV file should not be empty");

        // Check for section headers
        assertTrue(lines.stream().anyMatch(l -> l.contains("=== FILE METADATA ===")));
        assertTrue(lines.stream().anyMatch(l -> l.contains("=== LEVEL DISTRIBUTION ===")));

        // Check for escaped format validation (file path might have commas or
        // backslashes)
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("File Name,sample.log")));
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("INFO,50,"))); // Count for info
    }
}
