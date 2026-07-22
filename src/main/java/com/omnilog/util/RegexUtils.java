package com.omnilog.util;

import org.slf4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * ============================================================
 * FILE         : RegexUtils.java
 * PACKAGE      : com.omnilog.util
 * LOCATION     : src/main/java/com/omnilog/util/
 * LAYER        : Utility Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Thread-safe pattern compilation cache and regex utility
 *   methods used across the parser and search engine layers.
 *
 *   PERFORMANCE PROBLEM SOLVED:
 *   Pattern.compile() is EXPENSIVE — it involves full regex
 *   compilation (tokenization, NFA construction, optimization).
 *   In a naive implementation, if Consumer.run() calls
 *   Pattern.compile(LOG4J_PATTERN) on every chunk, the cost
 *   accumulates to billions of compilations on a 100GB file.
 *
 *   Solution: ConcurrentHashMap<String, Pattern> cache.
 *   Each unique pattern string is compiled ONCE and reused.
 *   computeIfAbsent() guarantees thread-safe, lock-free reads
 *   (only locking on first insertion per key).
 *
 *   NAMED CAPTURE GROUPS:
 *   All pre-compiled patterns use named groups for readability.
 *   E.g., (?<timestamp>...) allows matcher.group("timestamp")
 *   instead of matcher.group(2) — which is fragile and
 *   breaks if pattern groups are reordered.
 *
 * DESIGN PATTERN:
 *   Flyweight — Pattern objects are shared; no duplication.
 *   Utility Class — all methods static, private constructor.
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — regex compilation and matching only.
 *   DRY — all pattern constants defined once, referenced everywhere.
 *
 * THREAD SAFETY:
 *   ✅ Pattern objects are immutable after compilation.
 *   ✅ ConcurrentHashMap handles concurrent access.
 *   ✅ Matcher is NOT thread-safe — each caller creates its own
 *      via pattern.matcher(input). This class never returns a Matcher.
 *
 * MEMORY:
 *   The cache is bounded by the number of unique pattern strings
 *   used in the application — typically < 20 patterns.
 *   Each Pattern object is ~2–50 KB depending on complexity.
 *   Total cache overhead: well under 1 MB.
 * ============================================================
 */
public final class RegexUtils {

    private static final Logger log = LoggerUtil.getLogger(RegexUtils.class);

    // =========================================================
    // PATTERN CACHE
    // =========================================================

    /**
     * Global compiled pattern cache.
     * Key: pattern string. Value: compiled Pattern.
     * ConcurrentHashMap ensures thread-safe reads without locking
     * after initial population. computeIfAbsent() is atomic.
     */
    private static final Map<String, Pattern> PATTERN_CACHE = new ConcurrentHashMap<>();

    // =========================================================
    // PRE-DEFINED PATTERN CONSTANTS
    // All canonical log format patterns are defined here.
    // Use these constants (never hard-code pattern strings elsewhere).
    // =========================================================

    /**
     * Log4j / Logback standard pattern.
     * Matches lines like:
     *   2024-01-15 10:30:00.123 [main] INFO  com.example.Service - Message here
     *   2024-01-15 10:30:00     [pool-1-thread-2] ERROR c.e.Repo - DB failed
     *
     * Named groups: timestamp, thread, level, logger, message
     */
    public static final String PATTERN_LOG4J =
            "^(?<timestamp>\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d{1,3})?)" +
            "\\s+\\[(?<thread>[^\\]]+)\\]" +
            "\\s+(?<level>TRACE|DEBUG|INFO|WARN(?:ING)?|ERROR|FATAL|SEVERE|CRITICAL)" +
            "\\s+(?<logger>[\\w.$]+)" +
            "\\s+-\\s+(?<message>.*)$";

    /**
     * Apache Combined Log Format.
     * Matches lines like:
     *   192.168.1.1 - frank [10/Oct/2000:13:55:36 -0700] "GET /apache_pb.gif HTTP/1.0" 200 2326 "http://www.example.com/start.html" "Mozilla/4.08"
     *
     * Named groups: ip, ident, user, timestamp, method, uri, protocol, status, size, referer, agent
     */
    public static final String PATTERN_APACHE_COMBINED =
            "^(?<ip>[\\d.]+|\\S+)" +
            "\\s+(?<ident>\\S+)" +
            "\\s+(?<user>\\S+)" +
            "\\s+\\[(?<timestamp>[^\\]]+)\\]" +
            "\\s+\"(?<method>\\S+)\\s+(?<uri>\\S+)\\s+(?<protocol>[^\"]+)\"" +
            "\\s+(?<status>\\d{3})" +
            "\\s+(?<size>\\d+|-)" +
            "(?:\\s+\"(?<referer>[^\"]*)\"" +
            "\\s+\"(?<agent>[^\"]*)\")?$";

    /**
     * Apache Common Log Format (without referer/agent).
     * Matches lines like:
     *   192.168.1.1 - frank [10/Oct/2000:13:55:36 -0700] "GET /apache_pb.gif HTTP/1.0" 200 2326
     *
     * Named groups: ip, ident, user, timestamp, method, uri, protocol, status, size
     */
    public static final String PATTERN_APACHE_COMMON =
            "^(?<ip>[\\d.]+|\\S+)" +
            "\\s+(?<ident>\\S+)" +
            "\\s+(?<user>\\S+)" +
            "\\s+\\[(?<timestamp>[^\\]]+)\\]" +
            "\\s+\"(?<method>\\S+)\\s+(?<uri>\\S+)\\s+(?<protocol>[^\"]+)\"" +
            "\\s+(?<status>\\d{3})" +
            "\\s+(?<size>\\d+|-)$";

    /**
     * Generic timestamp prefix pattern for the GenericLogParser.
     * Flexible enough to match most common timestamp formats.
     * Matches:
     *   2024-01-15 10:30:00
     *   2024-01-15T10:30:00
     *   2024-01-15 10:30:00.123
     *   2024-01-15 10:30:00,456
     */
    public static final String PATTERN_GENERIC_TIMESTAMP =
            "(?<timestamp>\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d{1,9})?)";

    /**
     * Generic log level pattern — matches anywhere in a line.
     * Handles all common level names including aliases.
     */
    public static final String PATTERN_GENERIC_LEVEL =
            "(?<level>TRACE|TRC|DEBUG|DBG|INFO|INF|WARN(?:ING)?|WRN|ERROR|ERR|FATAL|FTL|SEVERE|CRITICAL|NOTICE|VERBOSE)";

    /**
     * IP address detection pattern.
     * Matches IPv4 addresses in dotted decimal notation.
     * Used by IpSearch and ApacheLogParser.
     */
    public static final String PATTERN_IPV4 =
            "\\b(?<ip>(?:(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}" +
            "(?:25[0-5]|2[0-4]\\d|[01]?\\d\\d?))\\b";

    /**
     * Java class name / logger name pattern.
     * Matches fully-qualified class names like com.example.MyService
     * or short names like MyService.
     * Used by ModuleSearch.
     */
    public static final String PATTERN_CLASS_NAME =
            "(?<className>(?:[a-zA-Z_$][a-zA-Z0-9_$]*\\.)*[A-Z][a-zA-Z0-9_$]*)";

    /**
     * ISO 8601 timestamp for range-based search.
     * Matches: 2024-01-15, 2024-01-15T10:30, 2024-01-15 10:30:00
     */
    public static final String PATTERN_ISO_TIMESTAMP =
            "\\d{4}-\\d{2}-\\d{2}(?:[T ]\\d{2}:\\d{2}(?::\\d{2}(?:[.,]\\d{1,9})?)?)?";

    // =========================================================
    // PRIVATE CONSTRUCTOR
    // =========================================================

    private RegexUtils() {
        throw new UnsupportedOperationException("RegexUtils is a utility class.");
    }

    // =========================================================
    // PATTERN COMPILATION (CACHED)
    // =========================================================

    /**
     * Returns a compiled {@link Pattern} for the given regex string,
     * using the pattern cache to avoid recompilation.
     *
     * <p>Thread-safe: ConcurrentHashMap.computeIfAbsent() ensures
     * each pattern is compiled exactly once even under high concurrency.
     *
     * @param regex the regular expression string
     * @return compiled Pattern, never null
     * @throws PatternSyntaxException if the regex is syntactically invalid
     */
    public static Pattern compile(String regex) {
        return PATTERN_CACHE.computeIfAbsent(regex, r -> {
            log.debug("Compiling new pattern: {}", r.length() > 60 ? r.substring(0, 60) + "…" : r);
            return Pattern.compile(r);
        });
    }

    /**
     * Returns a compiled {@link Pattern} with specified flags,
     * using a cache key of "flags:regex" to allow the same regex
     * with different flags to coexist in the cache.
     *
     * @param regex the regular expression string
     * @param flags Pattern flags (e.g., Pattern.CASE_INSENSITIVE)
     * @return compiled Pattern with the given flags
     */
    public static Pattern compile(String regex, int flags) {
        String cacheKey = flags + ":" + regex;
        return PATTERN_CACHE.computeIfAbsent(cacheKey, k -> {
            log.debug("Compiling new pattern (flags={}): {}", flags,
                    regex.length() > 60 ? regex.substring(0, 60) + "…" : regex);
            return Pattern.compile(regex, flags);
        });
    }

    /**
     * Returns a compiled, case-insensitive Pattern.
     * Convenience wrapper for the common case.
     *
     * @param regex the regular expression string
     * @return case-insensitive compiled Pattern
     */
    public static Pattern compileIgnoreCase(String regex) {
        return compile(regex, Pattern.CASE_INSENSITIVE);
    }

    /**
     * Validates that a regex string is syntactically correct
     * without adding it to the cache.
     * Used by SearchPanel to validate user-entered regex queries.
     *
     * @param regex the regex to validate
     * @return Optional with a descriptive error message if invalid,
     *         or empty Optional if valid
     */
    public static Optional<String> validateRegex(String regex) {
        if (regex == null || regex.isBlank()) {
            return Optional.of("Regex pattern must not be blank.");
        }
        try {
            Pattern.compile(regex);
            return Optional.empty();
        } catch (PatternSyntaxException e) {
            return Optional.of("Invalid regex: " + e.getDescription() +
                    " at index " + e.getIndex());
        }
    }

    // =========================================================
    // MATCHING UTILITIES
    // =========================================================

    /**
     * Tests whether a string matches the given cached pattern.
     * Convenience method for simple boolean match checks.
     *
     * @param pattern the pre-compiled or cached pattern
     * @param input   the string to test
     * @return true if the pattern matches anywhere in input
     */
    public static boolean matches(Pattern pattern, String input) {
        if (input == null || input.isEmpty()) return false;
        return pattern.matcher(input).find();
    }

    /**
     * Tests whether a line matches the given regex string.
     * Uses the cached Pattern. Prefer {@link #matches(Pattern, String)}
     * when the same pattern is used repeatedly.
     *
     * @param regex the pattern string (from cache)
     * @param input the string to test
     * @return true if pattern matches anywhere in input
     */
    public static boolean matches(String regex, String input) {
        return matches(compile(regex), input);
    }

    /**
     * Extracts all non-overlapping matches of the given pattern
     * from the input string, returning matched group 0 (full match).
     *
     * @param pattern the compiled pattern
     * @param input   the input to scan
     * @return list of all matching substrings; empty if none
     */
    public static List<String> findAll(Pattern pattern, String input) {
        if (input == null || input.isEmpty()) return List.of();
        Matcher m = pattern.matcher(input);
        java.util.List<String> results = new java.util.ArrayList<>();
        while (m.find()) {
            results.add(m.group());
        }
        return results;
    }

    /**
     * Extracts a named capture group from the first match of the
     * given pattern in the input string.
     *
     * @param pattern   the compiled pattern (must have named group)
     * @param input     the string to search
     * @param groupName the name of the capture group
     * @return Optional containing the captured string, or empty if no match
     */
    public static Optional<String> extractGroup(Pattern pattern, String input,
                                                  String groupName) {
        if (input == null || input.isEmpty()) return Optional.empty();
        try {
            Matcher m = pattern.matcher(input);
            if (m.find()) {
                String value = m.group(groupName);
                return Optional.ofNullable(value);
            }
        } catch (IllegalArgumentException e) {
            // Named group does not exist in pattern
            log.warn("Named group '{}' not found in pattern.", groupName);
        }
        return Optional.empty();
    }

    /**
     * Returns the current size of the pattern cache.
     * Useful for diagnostics and tests.
     *
     * @return number of compiled patterns currently cached
     */
    public static int getCacheSize() {
        return PATTERN_CACHE.size();
    }

    /**
     * Clears the pattern cache.
     * Only intended for use in unit tests to reset state between tests.
     * Do NOT call this in production code — it forces recompilation.
     */
    public static void clearCacheForTesting() {
        PATTERN_CACHE.clear();
        log.debug("Pattern cache cleared (testing only).");
    }
}
