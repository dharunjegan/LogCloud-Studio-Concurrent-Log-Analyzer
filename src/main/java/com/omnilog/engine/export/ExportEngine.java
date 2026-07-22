package com.omnilog.engine.export;

import com.omnilog.model.StatisticsReport;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * ============================================================
 * FILE         : ExportEngine.java
 * PACKAGE      : com.omnilog.engine.export
 * LOCATION     : src/main/java/com/omnilog/engine/export/
 * LAYER        : Export Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Strategy interface for all export format implementations.
 *
 *   IMPLEMENTORS:
 *   - CsvExporter       → CSV (comma-separated) export
 *   - ExcelExporter     → XLSX with Apache POI SXSSF streaming
 *   - JsonExporter      → JSON with Jackson ObjectMapper
 *   - PdfExporter       → PDF report with Apache PDFBox
 *   - PlainTextExporter → raw text / filtered log file
 *
 *   EXPORT FLOW:
 *   ExportController → ExportEngine.export(report, outputPath)
 *   → rows streamed to file → progress reported via callback
 *   → ExportResult returned
 *
 *   MEMORY GUARANTEE:
 *   All exporters MUST write in streaming fashion — not loading
 *   all LogEntry objects into memory at once. The Apache POI
 *   SXSSF API (SXSSFWorkbook) flushes rows to a temp file after
 *   every EXCEL_STREAMING_WINDOW_ROWS rows, for example.
 *
 * DESIGN PATTERN: Strategy (pluggable export format).
 * ============================================================
 */
public interface ExportEngine {

    /**
     * Exports the given StatisticsReport to the specified output path.
     *
     * @param report     the complete analysis report to export
     * @param outputPath the file path where the export should be written
     * @return ExportResult describing what was written
     * @throws IOException if the export file cannot be written
     */
    ExportResult export(StatisticsReport report, Path outputPath) throws IOException;

    /**
     * Returns the human-readable name of this export format.
     *
     * @return format name (e.g., "CSV", "Excel (XLSX)", "JSON", "PDF")
     */
    String getFormatName();

    /**
     * Returns the default file extension for this format (without dot).
     *
     * @return file extension (e.g., "csv", "xlsx", "json", "pdf")
     */
    String getFileExtension();

    /**
     * Returns a description suitable for use in JavaFX FileChooser filter.
     * E.g., "CSV Files (*.csv)"
     *
     * @return file chooser filter description
     */
    default String getFileChooserDescription() {
        return getFormatName() + " Files (*." + getFileExtension() + ")";
    }

    /**
     * Sets an optional progress callback for export progress updates.
     * The callback receives the fraction [0.0, 1.0] of rows exported.
     * Use Platform.runLater() inside the callback for JavaFX updates.
     *
     * @param callback the progress consumer; null disables callbacks
     */
    void setProgressCallback(java.util.function.Consumer<Double> callback);

    // =========================================================
    // NESTED VALUE OBJECT: ExportResult
    // =========================================================

    /**
     * Immutable result object returned by export().
     * Describes the outcome of an export operation.
     *
     * @param outputPath     the file that was written
     * @param rowsExported   total rows written (excluding header)
     * @param fileSizeBytes  size of the exported file in bytes
     * @param elapsedMs      time taken to export
     * @param formatName     name of the format exported
     */
    record ExportResult(
            Path outputPath,
            long rowsExported,
            long fileSizeBytes,
            long elapsedMs,
            String formatName
    ) {
        /** @return human-readable summary string */
        public String summary() {
            return String.format("Exported %,d rows to %s (%s) in %dms",
                    rowsExported,
                    outputPath.getFileName(),
                    formatName,
                    elapsedMs);
        }
    }
}
