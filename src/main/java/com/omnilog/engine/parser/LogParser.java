package com.omnilog.engine.parser;

import com.omnilog.model.LogEntry;

import java.util.List;
import java.util.Optional;

/**
 * ============================================================
 * FILE         : LogParser.java
 * PACKAGE      : com.omnilog.engine.parser
 * LOCATION     : src/main/java/com/omnilog/engine/parser/
 * LAYER        : Parser Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Core parser interface that all log format parsers must implement.
 *   Defines the contract for converting raw log line strings into
 *   structured {@link LogEntry} domain objects.
 *
 *   IMPLEMENTORS:
 *     - GenericLogParser  → flexible pattern for most formats
 *     - ApacheLogParser   → Apache Combined/Common log format
 *     - Log4jLogParser    → Log4j/Logback pattern format
 *
 *   THE STRATEGY PATTERN:
 *   LogParser is the Strategy interface. The concrete parsers are
 *   the Strategy implementations. ParserFactory is the Context
 *   that selects the appropriate strategy at runtime based on
 *   file content analysis.
 *
 *   Consumer threads hold a reference to LogParser (the interface),
 *   not to a specific implementation. This means:
 *   - A new log format is supported by adding a new class
 *   - No existing Consumer, ExecutorManager, or DashboardController
 *     code needs to change (Open/Closed Principle)
 *
 * THREAD SAFETY CONTRACT:
 *   All implementations MUST be stateless and thread-safe.
 *   The SAME LogParser instance is shared across ALL Consumer
 *   threads simultaneously. Any state must be on the stack
 *   (local variables) — never in instance fields.
 *
 *   WHY STATELESS?
 *   With N=16 Consumer threads, having 16 separate parser instances
 *   would work but wastes memory and initialization time.
 *   A single stateless parser instance costs nothing to share.
 *
 * SOLID PRINCIPLES APPLIED:
 *   Interface Segregation — this interface is minimal (2 methods).
 *     Parsers implement ONLY what Consumers need to call.
 *   Liskov Substitution — any implementor can replace any other
 *     in the Consumer without behavioral change.
 *   Dependency Inversion — Consumer depends on LogParser (abstraction),
 *     not on ApacheLogParser (concrete).
 *
 * PERFORMANCE NOTES:
 *   parseLine() is called ONCE PER LOG LINE — potentially billions
 *   of times on a 100 GB file. Implementations must:
 *     1. Use pre-compiled patterns (from RegexUtils cache)
 *     2. Avoid String.split() — use Matcher for pattern matching
 *     3. Avoid allocating objects unnecessarily in the hot path
 *     4. Return null (not Optional) for failed parses — null check
 *        is cheaper than Optional.isPresent() in a tight loop
 *
 * DESIGN PATTERN: Strategy
 * ============================================================
 */
public interface LogParser {

    /**
     * Parses a single raw log line into a structured {@link LogEntry}.
     *
     * <p>This is the HOT PATH method — called once per log line,
     * potentially billions of times. Implementation must be:
     * <ul>
     *   <li>Stateless — no writes to instance fields</li>
     *   <li>Thread-safe — multiple threads call this simultaneously</li>
     *   <li>Fast — pre-compiled regex, minimal allocation</li>
     *   <li>Defensive — never throw; return null on failure</li>
     * </ul>
     *
     * <p><b>Return null vs. throw:</b> Return null for unparseable lines
     * (blank lines, binary data, malformed entries). The Consumer is
     * responsible for counting null returns in StatisticsCollector.
     * Never throw an exception from this method.
     *
     * @param rawLine    the raw log line string (already decoded from bytes)
     * @param lineNumber the 1-based absolute line number in the source file
     * @param byteOffset the byte offset of this line in the source file
     * @return a populated {@link LogEntry}, or null if the line cannot be parsed
     */
    LogEntry parseLine(String rawLine, long lineNumber, long byteOffset);

    /**
     * Returns the human-readable name of this parser's log format.
     * Used in:
     *   - DashboardView file info panel ("Format: Apache Combined")
     *   - Export headers
     *   - Logging
     *
     * <p>Examples: "Apache Combined", "Log4j/Logback", "Generic"
     *
     * @return the format name, never null or blank
     */
    String getFormatName();

    /**
     * Tests whether this parser can handle the given sample line.
     * Called by {@link ParserFactory} during auto-detection to determine
     * which parser should be used for the file.
     *
     * <p>This method should be fast — it is called on sample lines only,
     * not in the main parse loop. A simple regex match is sufficient.
     *
     * @param sampleLine a sample line from near the beginning of the file
     * @return true if this parser is likely to parse the line correctly
     */
    boolean canParse(String sampleLine);

    /**
     * Returns a confidence score [0.0, 1.0] indicating how confident
     * this parser is that it can handle the given sample lines.
     *
     * <p>Default implementation: counts lines where {@link #canParse(String)}
     * returns true and divides by sample size.
     *
     * <p>Override for more sophisticated confidence scoring.
     *
     * @param sampleLines a list of sample lines from the file
     * @return confidence score: 0.0 = cannot parse, 1.0 = perfect match
     */
    default double computeConfidence(List<String> sampleLines) {
        if (sampleLines == null || sampleLines.isEmpty()) return 0.0;
        long matches = sampleLines.stream()
                .filter(line -> line != null && !line.isBlank())
                .filter(this::canParse)
                .count();
        long nonBlank = sampleLines.stream()
                .filter(line -> line != null && !line.isBlank())
                .count();
        return nonBlank == 0 ? 0.0 : (double) matches / nonBlank;
    }

    /**
     * Attempts to parse a line and returns an Optional.
     * Convenience wrapper for code that prefers Optional over null.
     *
     * <p>Default implementation delegates to {@link #parseLine(String, long, long)}.
     *
     * @param rawLine    the raw log line
     * @param lineNumber 1-based line number
     * @param byteOffset byte offset in the file
     * @return Optional containing the LogEntry, or empty if unparseable
     */
    default Optional<LogEntry> tryParseLine(String rawLine, long lineNumber, long byteOffset) {
        return Optional.ofNullable(parseLine(rawLine, lineNumber, byteOffset));
    }
}
