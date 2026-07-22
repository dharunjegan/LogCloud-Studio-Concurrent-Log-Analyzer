package com.omnilog.engine.parser;

import com.omnilog.config.Constants;
import com.omnilog.model.LogEntry;
import com.omnilog.model.LogLevel;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import org.slf4j.Logger;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ============================================================
 * FILE         : ApacheLogParser.java
 * PACKAGE      : com.omnilog.engine.parser
 * LOCATION     : src/main/java/com/omnilog/engine/parser/
 * LAYER        : Parser Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Parser for Apache HTTP Server access log formats:
 *   - Combined Log Format (with Referer + User-Agent)
 *   - Common Log Format (without Referer/User-Agent)
 *
 *   SAMPLE Apache Combined Log Line:
 *   <pre>
 *   192.168.1.10 - frank [10/Oct/2000:13:55:36 -0700] "GET /index.html HTTP/1.1" 200 2326 "http://example.com" "Mozilla/5.0"
 *   </pre>
 *
 *   SAMPLE Apache Common Log Line:
 *   <pre>
 *   192.168.1.10 - frank [10/Oct/2000:13:55:36 -0700] "GET /index.html HTTP/1.1" 200 2326
 *   </pre>
 *
 *   MAPPING TO LogEntry:
 *   - ip       → loggerName (closest semantic match — source of the request)
 *   - method   → extracted from request field
 *   - uri      → part of message
 *   - status   → used to derive LogLevel (2xx=INFO, 3xx=DEBUG, 4xx=WARN, 5xx=ERROR)
 *   - timestamp → parsed from Apache format [dd/MMM/yyyy:HH:mm:ss Z]
 *   - user      → threadName (closest field available)
 *
 *   HTTP STATUS → LOG LEVEL MAPPING:
 *   Apache access logs don't have log levels — they have HTTP status codes.
 *   We derive a meaningful LogLevel from the status code:
 *     1xx/2xx → INFO
 *     3xx     → DEBUG (redirects are normal, low importance)
 *     4xx     → WARN  (client errors warrant attention)
 *     5xx     → ERROR (server errors are high priority)
 *     unknown → UNKNOWN
 *
 * PERFORMANCE:
 *   Combined pattern is tried first (most common). If it fails,
 *   Common pattern is tried. Two Matcher.matches() calls maximum.
 *
 * THREAD SAFETY:
 *   ✅ Stateless — all state is local. Pattern is static final.
 * ============================================================
 */
public class ApacheLogParser implements LogParser {

    private static final Logger log = LoggerUtil.getLogger(ApacheLogParser.class);

    // =========================================================
    // PRE-COMPILED PATTERNS
    // =========================================================

    /** Apache Combined Log Format (with referer/agent). */
    private static final Pattern COMBINED = PatternCompiler.PATTERN_APACHE_COMBINED;

    /** Apache Common Log Format (without referer/agent). */
    private static final Pattern COMMON   = PatternCompiler.PATTERN_APACHE_COMMON;

    /**
     * Apache timestamp formatter.
     * Format: "10/Oct/2000:13:55:36 -0700"
     * Uses US locale for English month abbreviations (Jan, Feb, etc.)
     */
    private static final DateTimeFormatter APACHE_TIMESTAMP_FMT =
            DateTimeFormatter.ofPattern("dd/MMM/yyyy:HH:mm:ss Z", Locale.US);

    /** Quick detection pattern — Apache lines start with an IP or hostname. */
    private static final Pattern DETECT_PATTERN =
            PatternCompiler.compileCustom(
                    "^[\\d.]+\\s+\\S+\\s+\\S+\\s+\\[\\d{2}/\\w{3}/\\d{4}:");

    // =========================================================
    // LOGPARSER INTERFACE IMPLEMENTATION
    // =========================================================

    @Override
    public LogEntry parseLine(String rawLine, long lineNumber, long byteOffset) {
        if (rawLine == null || rawLine.isBlank()) {
            return null;
        }

        try {
            // Try Combined format first (superset of Common format)
            Matcher m = COMBINED.matcher(rawLine);
            if (m.matches()) {
                return buildFromMatcher(m, rawLine, lineNumber, byteOffset, true);
            }

            // Try Common format
            m = COMMON.matcher(rawLine);
            if (m.matches()) {
                return buildFromMatcher(m, rawLine, lineNumber, byteOffset, false);
            }

            // Neither format matches
            return null;

        } catch (Exception e) {
            LoggerUtil.debugLazy(log, () ->
                    "ApacheLogParser failed on line " + lineNumber + ": " + e.getMessage());
            return null;
        }
    }

    @Override
    public String getFormatName() {
        return Constants.Parser.FORMAT_APACHE;
    }

    @Override
    public boolean canParse(String sampleLine) {
        if (sampleLine == null || sampleLine.isBlank()) return false;
        return DETECT_PATTERN.matcher(sampleLine).find();
    }

    // =========================================================
    // PRIVATE HELPERS
    // =========================================================

    /**
     * Builds a {@link LogEntry} from a matched Apache log Matcher.
     *
     * @param m          the Matcher that successfully matched
     * @param rawLine    the original raw line
     * @param lineNumber 1-based line number
     * @param byteOffset byte offset in file
     * @param combined   true if matched against Combined format (has referer/agent)
     * @return populated LogEntry
     */
    private LogEntry buildFromMatcher(Matcher m, String rawLine, long lineNumber,
                                       long byteOffset, boolean combined) {
        // Extract fields
        String ip         = safeGroup(m, "ip");
        String user       = safeGroup(m, "user");
        String timestampStr = safeGroup(m, "timestamp");
        String method     = safeGroup(m, "method");
        String uri        = safeGroup(m, "uri");
        String protocol   = safeGroup(m, "protocol");
        String statusStr  = safeGroup(m, "status");
        String sizeStr    = safeGroup(m, "size");
        String referer    = combined ? safeGroup(m, "referer") : null;
        String agent      = combined ? safeGroup(m, "agent") : null;

        // Parse HTTP status code
        int statusCode = 0;
        try {
            if (statusStr != null) statusCode = Integer.parseInt(statusStr);
        } catch (NumberFormatException ignored) {}

        // Map HTTP status to LogLevel
        LogLevel level = deriveLogLevel(statusCode);

        // Parse Apache timestamp: "10/Oct/2000:13:55:36 -0700"
        LocalDateTime timestamp = parseApacheTimestamp(timestampStr);

        // Build message: "GET /index.html HTTP/1.1 → 200 (2326 bytes)"
        long responseBytes = 0L;
        try {
            if (sizeStr != null && !"-".equals(sizeStr)) {
                responseBytes = Long.parseLong(sizeStr);
            }
        } catch (NumberFormatException ignored) {}

        String message = buildMessage(method, uri, protocol, statusCode, responseBytes, referer);

        return new LogEntry.Builder()
                .lineNumber(lineNumber)
                .byteOffset(byteOffset)
                .timestamp(timestamp)
                .level(level)
                .loggerName(ip != null ? ip : "unknown")  // IP as logger name
                .threadName(user != null ? user : "-")     // user as thread name
                .message(message)
                .rawLine(rawLine)
                .build();
    }

    /**
     * Maps an HTTP status code to a LogLevel.
     *
     * @param statusCode the HTTP response code
     * @return mapped LogLevel
     */
    static LogLevel deriveLogLevel(int statusCode) {
        if (statusCode >= 100 && statusCode < 300) return LogLevel.INFO;
        if (statusCode >= 300 && statusCode < 400) return LogLevel.DEBUG;
        if (statusCode >= 400 && statusCode < 500) return LogLevel.WARN;
        if (statusCode >= 500 && statusCode < 600) return LogLevel.ERROR;
        return LogLevel.UNKNOWN;
    }

    /**
     * Parses an Apache timestamp string to LocalDateTime.
     * Format: "10/Oct/2000:13:55:36 -0700"
     *
     * @param timestampStr the raw timestamp string
     * @return parsed LocalDateTime, or null if parsing fails
     */
    private static LocalDateTime parseApacheTimestamp(String timestampStr) {
        if (timestampStr == null || timestampStr.isBlank()) return null;
        try {
            // OffsetDateTime → LocalDateTime (we drop the timezone offset)
            return java.time.OffsetDateTime
                    .parse(timestampStr.trim(), APACHE_TIMESTAMP_FMT)
                    .toLocalDateTime();
        } catch (Exception e) {
            // Fall back to generic timestamp parser
            return FormatUtils.parseTimestamp(timestampStr).orElse(null);
        }
    }

    /**
     * Builds a human-readable message string from Apache request fields.
     *
     * @param method        HTTP method (GET, POST, etc.)
     * @param uri           the requested URI
     * @param protocol      HTTP protocol (HTTP/1.1)
     * @param statusCode    HTTP response code
     * @param responseBytes response body size in bytes
     * @param referer       optional referer URL
     * @return formatted message string
     */
    private static String buildMessage(String method, String uri, String protocol,
                                        int statusCode, long responseBytes, String referer) {
        StringBuilder sb = new StringBuilder();
        if (method != null)   sb.append(method).append(' ');
        if (uri != null)      sb.append(uri).append(' ');
        if (protocol != null) sb.append(protocol).append(" → ");
        sb.append(statusCode);
        if (responseBytes > 0) sb.append(" (").append(responseBytes).append(" bytes)");
        if (referer != null && !referer.equals("-") && !referer.isBlank()) {
            sb.append(" from ").append(referer);
        }
        return sb.toString();
    }

    /**
     * Safely extracts a named capture group, returning null on failure.
     */
    private static String safeGroup(Matcher m, String groupName) {
        try {
            return m.group(groupName);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
