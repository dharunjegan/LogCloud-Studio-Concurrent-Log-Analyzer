package com.omnilog.engine.concurrency;

import com.omnilog.config.AppConfig;
import com.omnilog.engine.memory.ChunkReader;
import com.omnilog.engine.memory.MemoryMappedFileReader;
import com.omnilog.engine.parser.GenericLogParser;
import com.omnilog.engine.statistics.StatisticsCollector;
import com.omnilog.model.StatisticsReport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================
 * FILE         : ProducerConsumerTest.java
 * PACKAGE      : com.omnilog.engine.concurrency
 * AUTHOR       : Principal Java Architect
 *
 * PURPOSE:
 *   Integration test for the core multithreading pipeline.
 *   Validates that the ExecutorManager successfully spins up
 *   Producer and Consumer threads, processes a file concurrently
 *   without dropping lines or deadlocking, and produces a valid
 *   StatisticsReport.
 * ============================================================
 */
public class ProducerConsumerTest {

    @Test
    void testEndToEndConcurrencyPipeline(@TempDir Path tempDir) throws Exception {
        // 1. Create a mock log file
        Path testFile = tempDir.resolve("concurrent.log");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            sb.append("2024-01-15T10:00:00 INFO [thread-").append(i).append("] com.test.Logger - Test message\n");
        }
        Files.writeString(testFile, sb.toString());

        // 2. Setup dependencies
        AppConfig config = new AppConfig();
        StatisticsCollector collector = new StatisticsCollector();
        GenericLogParser parser = new GenericLogParser();

        try (MemoryMappedFileReader fileReader = new MemoryMappedFileReader(testFile, config)) {
            fileReader.open();

            // 3. Create ExecutorManager
            ExecutorManager executorManager = new ExecutorManager(config, fileReader, parser, collector);

            // 4. Run pipeline
            StatisticsReport report = executorManager.runAsync().get(); // blocks until done

            // 5. Verify results
            assertNotNull(report, "StatisticsReport should be returned");
            assertEquals(1000, report.getTotalLines(), "Should process exactly 1000 lines");
            assertEquals(1000, report.getParsedLines(), "Should parse exactly 1000 lines");
            assertEquals(1000, report.getInfoCount(), "Should count 1000 INFO lines");
            assertEquals(0, report.getUnparseableLines(), "Should have no parsing errors");
        }
    }
}
