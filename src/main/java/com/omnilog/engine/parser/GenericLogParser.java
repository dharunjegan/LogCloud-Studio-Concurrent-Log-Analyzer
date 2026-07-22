package com.omnilog.engine.parser;

import com.omnilog.config.Constants;
import com.omnilog.model.LogEntry;
import com.omnilog.model.LogLevel;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import org.slf4j.Logger;

import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ============================================================
 * FILE         : GenericLogParser.java
 * PACKAGE      : com.omnilog.engine.parser
 * LOCATION     : src/main/java/com/omnilog/engine/parser/
 * LAYER        : Parser Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   A flexible, fallback log parser that handles common log
 *   formats which don't match the specific Apache or Log4j
 *   parsers exactly. Uses a two-pass approach:
 *
 *   PASS 1: Extract timestamp (if present)
 *     - Tries the generic timestamp pattern first
 *     - Falls back gracefully if no timestamp found
 *
 *   PASS 2: Extract log level (if present)
 *     - Scans for any known level keyword in the line
 *     - Case-insensitive, handles all LogLevel aliases
 *
 *   EXTRACTION STRATEGY:
 *   Rather than requiring a strict full-line regex match (which would
 *   fail on any format variation), the GenericLogParser uses:
 *     - FIND (Matcher.find()) rather than MATCH (Matcher.matches())
 *     - Level detection first (fast, always succeeds for standard logs)
 *     - Timestamp detection second (more expensive, skipped if no match)
 *     - Message: everything after the last detected prefix
 *
 *   THIS IS THE FALLBACK — optimized for maximum flexibility, not
 *   maximum speed. For high-volume files with known formats, use
 *   ApacheLogParser or Log4jLogParser.
 *
 * THREAD SAFETY:
 *   ✅ Stateless — all state is in local variables (Matcher, String).
 *   ✅ All Pattern fields are static final (pre-compiled, immutable).
 *   ✅ Safe to share one instance across N Consumer threads.
 *
 * PERFORMANCE:
 *   - Two Matcher.find() calls per line (fast for short patterns)
 *   - One FormatUtils.parseTimestamp() attempt per line (tries 8 formats)
 *   - No allocation beyond the LogEntry.Builder and String operations
 *   - Returns null immediately for blank/null lines — no regex overhead
 * ============================================================
 */
public class GenericLogParser implements LogParser {

    private static final Logger log = LoggerUtil.getLogger(GenericLogParser.class);

    // =========================================================
    // PRE-COMPILED PATTERNS (static final — compiled once)
    // =========================================================

    /** Generic timestamp finder — detects ISO-style timestamps. */
    private static final Pattern TIMESTAMP = PatternCompiler.PATTERN_GENERIC_TIMESTAMP;

    /** Generic level finder — detects any known level keyword. */
    private static final Pattern LEVEL = PatternCompiler.PATTERN_GENERIC_LEVEL;

    /** Detection pattern used by canParse() — at least timestamp OR level present. */
    private static final Pattern DETECT_TIMESTAMP =
            PatternCompiler.genericTimestampPattern();

    private static final Pattern DETECT_LEVEL =
            PatternCompiler.genericLevelPattern();

    // =========================================================
    // LOGPARSER INTERFACE IMPLEMENTATION
    // =========================================================

    /**
     * {@inheritDoc}
     *
     * <p>Parses a generic log line by:
     * <ol>
     *   <li>Returning null for null, empty, or blank lines</li>
     *   <li>Attempting to match a timestamp anywhere in the line</li>
     *   <li>Attempting to find a log level keyword anywhere in the line</li>
     *   <li>Constructing a LogEntry with all found fields + raw line</li>
     * </ol>
     *
     * <p>Never throws — returns null for unparseable lines.
     */
    @Override
    public LogEntry parseLine(String rawLine, long lineNumber, long byteOffset) {
        // Guard: blank or null lines → return null (Consumer counts these)
        if (rawLine == null || rawLine.isBlank()) {
            return null;
        }

        try {
            LocalDateTime timestamp = null;
            LogLevel level = LogLevel.UNKNOWN;
            String message = rawLine; // default: entire line is the message

            // =====================================================
            // STEP 1: Extract timestamp
            // Uses Matcher.find() — finds first match anywhere in line
            // =====================================================
            Matcher tsMatcher = TIMESTAMP.matcher(rawLine);
            String timestampStr = null;
            int afterTimestamp = 0;

            if (tsMatcher.find()) {
                timestampStr = tsMatcher.group("timestamp");
                afterTimestamp = tsMatcher.end();
                // Attempt to parse the timestamp string into LocalDateTime
                timestamp = FormatUtils.parseTimestamp(timestampStr).orElse(null);
            }

            // =====================================================
            // STEP 2: Extract log level
            // =====================================================
            Matcher levelMatcher = LEVEL.matcher(rawLine);
            int afterLevel = afterTimestamp;

            if (levelMatcher.find(afterTimestamp)) {
                String levelStr = levelMatcher.group("level");
                level = LogLevel.fromString(levelStr);
                afterLevel = levelMatcher.end();
            }

            // Guard: If both timestamp and level are missing, treat as unparseable
            if (timestamp == null && level == LogLevel.UNKNOWN) {
                return null;
            }

            // =====================================================
            // STEP 3: Extract message
            // Everything after the level keyword (and any separator)
            // =====================================================
            if (afterLevel > 0 && afterLevel < rawLine.length()) {
                // Skip common separators: " - ", " | ", " : ", spaces
                String remainder = rawLine.substring(afterLevel).trim();
                if (remainder.startsWith("-") || remainder.startsWith("|")
                        || remainder.startsWith(":")) {
                    remainder = remainder.substring(1).trim();
                }
                message = remainder.isEmpty() ? rawLine : remainder;
            }

            // =====================================================
            // STEP 4: Build the LogEntry
            // =====================================================
            return new LogEntry.Builder()
                    .lineNumber(lineNumber)
                    .byteOffset(byteOffset)
                    .timestamp(timestamp)
                    .level(level)
                    .message(message)
                    .rawLine(rawLine)
                    .build();

        } catch (Exception e) {
            // Defensive — parseLine() must never propagate exceptions
            LoggerUtil.debugLazy(log, () ->
                    "GenericLogParser failed on line " + lineNumber + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * {@inheritDoc}
     *
     * @return "Generic"
     */
    @Override
    public String getFormatName() {
        return Constants.Parser.FORMAT_GENERIC;
    }

    /**
     * {@inheritDoc}
     *
     * <p>GenericLogParser can parse any line that contains either
     * a detectable timestamp or a detectable log level keyword.
     * Returns true for most structured log lines.
     */
    @Override
    public boolean canParse(String sampleLine) {
        if (sampleLine == null || sampleLine.isBlank()) return false;
        return DETECT_TIMESTAMP.matcher(sampleLine).find()
                || DETECT_LEVEL.matcher(sampleLine).find();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Confidence is intentionally capped at 0.5 so that more
     * specific parsers (Apache, Log4j) always win when they have
     * higher confidence. GenericLogParser is the last resort.
     */
    @Override
    public double computeConfidence(java.util.List<String> sampleLines) {
        // Call the default implementation and cap at 0.5
        double raw = LogParser.super.computeConfidence(sampleLines);
        return Math.min(raw, 0.50);
    }
}
