package com.omnilog.engine.parser;

import com.omnilog.model.LogEntry;
import com.omnilog.model.LogLevel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================
 * FILE         : LogParserTest.java
 * PACKAGE      : com.omnilog.engine.parser
 * AUTHOR       : Principal Java Architect
 *
 * PURPOSE:
 *   Unit tests for various LogParser implementations.
 *   Validates accuracy of parsing log strings into LogEntry objects.
 * ============================================================
 */
public class LogParserTest {

    @Test
    void testGenericLogParser() {
        GenericLogParser parser = new GenericLogParser();
        String line = "2024-01-15T10:23:45.123 ERROR [main] com.omnilog.app.Service - Connection refused";

        LogEntry entry = parser.parseLine(line, 1, 0);

        assertNotNull(entry, "Parser should successfully parse the standard format");
        assertEquals(LogLevel.ERROR, entry.getLevel());
        assertEquals(1, entry.getLineNumber());
        assertTrue(entry.getMessage().contains("Connection refused"));
        assertTrue(entry.getTimestamp().isPresent());
        assertEquals(2024, entry.getTimestamp().get().getYear());
    }

    @Test
    void testGenericLogParser_UnparseableLine() {
        GenericLogParser parser = new GenericLogParser();
        String line = "This is just some random text without a standard log format.";

        LogEntry entry = parser.parseLine(line, 2, 100);
        assertNull(entry, "Parser should return null for unparseable lines");
    }

    @Test
    void testLog4jParser() {
        Log4jLogParser parser = new Log4jLogParser();
        String line = "2024-01-15 10:23:45,123 [worker-1] WARN  com.omnilog.engine.Producer - Buffer nearly full";

        LogEntry entry = parser.parseLine(line, 3, 200);

        assertNotNull(entry, "Parser should parse Log4j format");
        assertEquals(LogLevel.WARN, entry.getLevel());
        assertEquals("worker-1", entry.getThreadName().orElse(null));
        assertEquals("com.omnilog.engine.Producer", entry.getLoggerName().orElse(null));
        assertEquals("Buffer nearly full", entry.getMessage());
    }

    @Test
    void testApacheLogParser() {
        ApacheLogParser parser = new ApacheLogParser();
        String line = "127.0.0.1 - - [15/Jan/2024:10:23:45 +0000] \"GET /index.html HTTP/1.1\" 200 1024";

        LogEntry entry = parser.parseLine(line, 4, 300);

        assertNotNull(entry, "Parser should parse Apache combined format");
        assertEquals(LogLevel.INFO, entry.getLevel()); // Apache OK status treated as INFO
        assertEquals("127.0.0.1", entry.getLoggerName().orElse(null)); // We mapped IP to loggerName
        assertTrue(entry.getMessage().contains("GET /index.html HTTP/1.1"));
        assertTrue(entry.getMessage().contains("200 (1024 bytes)"));
    }
}
