package com.omnilog.engine.statistics;

import com.omnilog.model.LogEntry;
import com.omnilog.model.LogLevel;
import com.omnilog.model.StatisticsReport;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================
 * FILE         : StatisticsCollectorTest.java
 * PACKAGE      : com.omnilog.engine.statistics
 * AUTHOR       : Principal Java Architect
 *
 * PURPOSE:
 *   Unit tests for StatisticsCollector.
 *   Validates that atomic aggregations (LongAdders and ConcurrentHashMaps)
 *   correctly tally log entries and generate an accurate StatisticsReport.
 * ============================================================
 */
public class StatisticsCollectorTest {

    @Test
    void testCollectorAggregations() {
        StatisticsCollector collector = new StatisticsCollector();

        // Add an ERROR entry — accept() internally increments totalLines + parsedLines
        LogEntry errorEntry = new LogEntry.Builder()
                .level(LogLevel.ERROR)
                .loggerName("com.module.Auth")
                .message("Auth failed")
                .lineNumber(1)
                .timestamp(LocalDateTime.of(2024, 1, 15, 10, 0))
                .build();
        collector.accept(errorEntry);

        // Add an INFO entry
        LogEntry infoEntry = new LogEntry.Builder()
                .level(LogLevel.INFO)
                .loggerName("com.module.Service")
                .message("Started successfully")
                .lineNumber(2)
                .timestamp(LocalDateTime.of(2024, 1, 15, 11, 0))
                .build();
        collector.accept(infoEntry);

        // Record an unparseable line (rawLine is the raw text that could not be parsed)
        collector.countUnparseable("some raw unparseable line");

        // Finalize and build report
        long elapsedMs = 1500;
        long totalBytes = 5000;
        StatisticsReport report = collector.buildReport(null, elapsedMs, totalBytes);

        // accept() calls both totalLines++ and parsedLines++ per entry (2 entries).
        // countUnparseable() calls totalLines++ (1 call). Total = 3 lines, 2 parsed, 1 unparseable.
        assertEquals(3, report.getTotalLines());
        assertEquals(2, report.getParsedLines());
        assertEquals(1, report.getUnparseableLines());

        // Validate level distribution
        assertEquals(1, report.getErrorCount());
        assertEquals(1, report.getInfoCount());
        assertEquals(0, report.getWarnCount());

        // Validate map aggregations — use getTopErrorModules() (the actual method name)
        assertEquals(1, report.getTopErrorModules().getOrDefault("com.module.Auth", 0L));
        assertFalse(report.getTopErrorModules().containsKey("com.module.Service"));

        // Validate throughput
        assertTrue(report.getThroughputLinesPerSecond() > 0);
        assertTrue(report.getThroughputBytesPerSecond() > 0);
    }
}
