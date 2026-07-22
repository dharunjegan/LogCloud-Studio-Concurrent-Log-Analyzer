package com.omnilog.engine.parser;

import com.omnilog.util.LoggerUtil;
import com.omnilog.util.RegexUtils;
import org.slf4j.Logger;

import java.util.regex.Pattern;

/**
 * ============================================================
 * FILE         : PatternCompiler.java
 * PACKAGE      : com.omnilog.engine.parser
 * LOCATION     : src/main/java/com/omnilog/engine/parser/
 * LAYER        : Parser Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Pre-compiles and provides all Pattern objects used by the
 *   parser engine, delegating to RegexUtils for thread-safe caching.
 *
 *   Separating pattern access from RegexUtils (which is general-
 *   purpose) allows the parser layer to have strongly-typed,
 *   named accessors for each pattern, rather than requiring
 *   callers to remember raw pattern strings.
 *
 *   PARSERS GET PATTERNS LIKE THIS:
 *   <pre>
 *     private static final Pattern LOG4J   = PatternCompiler.log4jPattern();
 *     private static final Pattern APACHE  = PatternCompiler.apachePattern();
 *   </pre>
 *   Static fields: compiled ONCE when the class is loaded,
 *   then reused on every parseLine() call — zero compile overhead.
 *
 * DESIGN PATTERN:
 *   Flyweight + Factory Method — patterns are compiled once and
 *   shared. Factory methods provide named access.
 *
 * THREAD SAFETY:
 *   ✅ Pattern is immutable after compilation.
 *   ✅ RegexUtils.compile() uses ConcurrentHashMap — safe for
 *      concurrent first-access from multiple parser instances.
 *
 * PERFORMANCE:
 *   All patterns in this class are pre-compiled at class load time
 *   via the static PATTERN_* constants. This means parseLine()
 *   NEVER calls Pattern.compile() — it only calls pattern.matcher().
 * ============================================================
 */
public final class PatternCompiler {

    private static final Logger log = LoggerUtil.getLogger(PatternCompiler.class);

    // =========================================================
    // PRE-COMPILED PATTERN CONSTANTS
    //
    // These static final fields are initialized ONCE at class
    // loading time. All parser classes use these directly.
    //
    // Naming convention: PATTERN_<FORMAT>_<PURPOSE>
    // =========================================================

    /**
     * Full Log4j/Logback line pattern.
     * Named groups: timestamp, thread, level, logger, message
     * Example: 2024-01-15 10:30:00.123 [main] INFO  com.Service - Started
     */
    public static final Pattern PATTERN_LOG4J =
            RegexUtils.compile(RegexUtils.PATTERN_LOG4J, Pattern.DOTALL);

    /**
     * Apache Combined Log Format pattern.
     * Named groups: ip, ident, user, timestamp, method, uri, protocol,
     *               status, size, referer, agent
     */
    public static final Pattern PATTERN_APACHE_COMBINED =
            RegexUtils.compile(RegexUtils.PATTERN_APACHE_COMBINED);

    /**
     * Apache Common Log Format (no referer/agent).
     * Named groups: ip, ident, user, timestamp, method, uri, protocol, status, size
     */
    public static final Pattern PATTERN_APACHE_COMMON =
            RegexUtils.compile(RegexUtils.PATTERN_APACHE_COMMON);

    /**
     * Generic timestamp prefix pattern.
     * Named group: timestamp
     */
    public static final Pattern PATTERN_GENERIC_TIMESTAMP =
            RegexUtils.compile(RegexUtils.PATTERN_GENERIC_TIMESTAMP);

    /**
     * Generic log level pattern (case-insensitive).
     * Named group: level
     */
    public static final Pattern PATTERN_GENERIC_LEVEL =
            RegexUtils.compile(RegexUtils.PATTERN_GENERIC_LEVEL,
                    Pattern.CASE_INSENSITIVE);

    /**
     * IPv4 address pattern with word boundaries.
     * Named group: ip
     */
    public static final Pattern PATTERN_IPV4 =
            RegexUtils.compile(RegexUtils.PATTERN_IPV4);

    /**
     * Java class/logger name pattern.
     * Named group: className
     */
    public static final Pattern PATTERN_CLASS_NAME =
            RegexUtils.compile(RegexUtils.PATTERN_CLASS_NAME);

    /**
     * Apache timestamp format parser pattern.
     * Used to parse strings like: "10/Oct/2000:13:55:36 -0700"
     */
    public static final Pattern PATTERN_APACHE_TIMESTAMP =
            RegexUtils.compile("(\\d{2})/(\\w{3})/(\\d{4}):(\\d{2}):(\\d{2}):(\\d{2})\\s([+-]\\d{4})");

    /**
     * Log4j timestamp pattern (with optional milliseconds).
     * Used to parse strings like: "2024-01-15 10:30:00.123"
     *   or "2024-01-15T10:30:00,456"
     */
    public static final Pattern PATTERN_LOG4J_TIMESTAMP =
            RegexUtils.compile("(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:[.,](\\d{1,9}))?");

    /**
     * Pattern to detect if a line looks like an exception stack trace continuation.
     * Stack trace lines start with whitespace + "at" or "Caused by:".
     * These are handled as multi-line log continuations in some formats.
     */
    public static final Pattern PATTERN_STACK_TRACE =
            RegexUtils.compile("^\\s+(?:at |Caused by:|\\.\\.\\. \\d+ more)");

    /**
     * Pattern for HTTP status codes (3 digits).
     * Used by ApacheLogParser and StatisticsCollector.
     */
    public static final Pattern PATTERN_HTTP_STATUS =
            RegexUtils.compile("\\b([1-5]\\d{2})\\b");

    // =========================================================
    // PRIVATE CONSTRUCTOR
    // =========================================================

    private PatternCompiler() {
        throw new UnsupportedOperationException("PatternCompiler is a utility class.");
    }

    // =========================================================
    // FACTORY METHODS (for named access)
    // =========================================================

    /**
     * Returns the compiled Log4j/Logback pattern.
     * Provided as a method for callers who need a descriptor.
     *
     * @return pre-compiled Log4j pattern
     */
    public static Pattern log4jPattern() {
        return PATTERN_LOG4J;
    }

    /**
     * Returns the compiled Apache Combined Log Format pattern.
     *
     * @return pre-compiled Apache Combined pattern
     */
    public static Pattern apacheCombinedPattern() {
        return PATTERN_APACHE_COMBINED;
    }

    /**
     * Returns the compiled Apache Common Log Format pattern.
     *
     * @return pre-compiled Apache Common pattern
     */
    public static Pattern apacheCommonPattern() {
        return PATTERN_APACHE_COMMON;
    }

    /**
     * Returns the compiled generic timestamp pattern.
     *
     * @return pre-compiled generic timestamp pattern
     */
    public static Pattern genericTimestampPattern() {
        return PATTERN_GENERIC_TIMESTAMP;
    }

    /**
     * Returns the compiled generic log level pattern.
     *
     * @return pre-compiled generic level pattern (case-insensitive)
     */
    public static Pattern genericLevelPattern() {
        return PATTERN_GENERIC_LEVEL;
    }

    /**
     * Returns the compiled IPv4 address pattern.
     *
     * @return pre-compiled IPv4 pattern
     */
    public static Pattern ipv4Pattern() {
        return PATTERN_IPV4;
    }

    /**
     * Returns the compiled stack trace detection pattern.
     *
     * @return pre-compiled stack trace continuation pattern
     */
    public static Pattern stackTracePattern() {
        return PATTERN_STACK_TRACE;
    }

    /**
     * Compiles a user-provided custom pattern string and returns it.
     * Uses the RegexUtils cache — repeated calls with the same pattern
     * return the same compiled Pattern instance.
     *
     * @param pattern the user-defined regex pattern string
     * @param flags   compilation flags (e.g., Pattern.CASE_INSENSITIVE)
     * @return compiled Pattern
     * @throws java.util.regex.PatternSyntaxException if pattern is invalid
     */
    public static Pattern compileCustom(String pattern, int flags) {
        log.debug("Compiling custom pattern: {}", pattern);
        return RegexUtils.compile(pattern, flags);
    }

    /**
     * Compiles a user-provided custom pattern string (no flags).
     *
     * @param pattern the regex pattern string
     * @return compiled Pattern
     */
    public static Pattern compileCustom(String pattern) {
        return RegexUtils.compile(pattern);
    }
}
