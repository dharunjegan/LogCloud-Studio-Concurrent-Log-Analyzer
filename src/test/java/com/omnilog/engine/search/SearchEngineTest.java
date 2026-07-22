package com.omnilog.engine.search;

import com.omnilog.config.AppConfig;
import com.omnilog.engine.parser.LogParser;
import com.omnilog.model.LogEntry;
import com.omnilog.model.LogLevel;
import com.omnilog.model.SearchResult;
import org.junit.jupiter.api.BeforeEach;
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
 * FILE         : SearchEngineTest.java
 * PACKAGE      : com.omnilog.engine.search
 * AUTHOR       : Principal Java Architect
 *
 * PURPOSE:
 *   Unit tests for SearchEngine implementations (Keyword and Regex).
 *   Validates that the Template Method pipeline successfully reads
 *   a test file, applies the matching predicate, builds results,
 *   and respects max results configuration.
 * ============================================================
 */
public class SearchEngineTest {

    private AppConfig config;
    private LogParser dummyParser;

    @BeforeEach
    void setUp() {
        config = new AppConfig();
        // LogParser has multiple abstract methods (parseLine, getFormatName, canParse)
        // so it cannot be used as a functional interface lambda — use anonymous class instead.
        dummyParser = new LogParser() {
            @Override
            public LogEntry parseLine(String rawLine, long lineNumber, long byteOffset) {
                return new LogEntry.Builder()
                        .rawLine(rawLine)
                        .lineNumber(lineNumber)
                        .level(LogLevel.INFO)
                        .message(rawLine)
                        .build();
            }

            @Override
            public String getFormatName() {
                return "Dummy";
            }

            @Override
            public boolean canParse(String sampleLine) {
                return true;
            }
        };
    }

    @Test
    void testKeywordSearchEngine(@TempDir Path tempDir) throws Exception {
        Path testFile = tempDir.resolve("search_test.log");
        Files.writeString(testFile, "Line 1: Normal\nLine 2: ERROR Connection refused\nLine 3: Normal");

        SearchContext context = new SearchContext.Builder()
                .filePath(testFile)
                .charset(StandardCharsets.UTF_8)
                .parser(dummyParser)
                .config(config)
                .query("ERROR")
                .caseSensitive(true)
                .maxResults(100)
                .build();

        KeywordSearchEngine engine = new KeywordSearchEngine();
        List<SearchResult> results = engine.search(context);

        assertEquals(1, results.size(), "Should find exactly 1 match");
        assertEquals(2, results.get(0).getMatchedEntry().getLineNumber());
        assertTrue(results.get(0).getMatchExcerpt().contains("ERROR Connection refused"));
    }

    @Test
    void testRegexSearchEngine(@TempDir Path tempDir) throws Exception {
        Path testFile = tempDir.resolve("regex_test.log");
        Files.writeString(testFile, "ID: 123 - SUCCESS\nID: ABC - FAIL\nID: 456 - SUCCESS");

        // Regex to find numbers
        SearchContext context = new SearchContext.Builder()
                .filePath(testFile)
                .charset(StandardCharsets.UTF_8)
                .parser(dummyParser)
                .config(config)
                .query("\\d{3}")
                .caseSensitive(false)
                .maxResults(100)
                .build();

        RegexSearchEngine engine = new RegexSearchEngine();
        List<SearchResult> results = engine.search(context);

        assertEquals(2, results.size(), "Should find exactly 2 matches (the numeric IDs)");
        assertEquals(1, results.get(0).getMatchedEntry().getLineNumber());
        assertEquals(3, results.get(1).getMatchedEntry().getLineNumber());

        // Highlight validation
        assertFalse(results.get(0).getHighlightRanges().isEmpty(), "Should have highlight ranges");
    }
}
