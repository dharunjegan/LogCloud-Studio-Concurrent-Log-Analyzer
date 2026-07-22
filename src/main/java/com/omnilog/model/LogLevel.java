package com.omnilog.model;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * ============================================================
 * FILE         : LogLevel.java
 * PACKAGE      : com.omnilog.model
 * LOCATION     : src/main/java/com/omnilog/model/
 * LAYER        : Domain Model Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Strongly-typed enumeration of all standard log severity levels
 *   recognized by OmniLog Visualizer. Replaces error-prone String
 *   comparisons throughout the codebase with type-safe references.
 *
 * DESIGN PATTERN:
 *   Enum Singleton — each constant is a globally unique, thread-safe
 *   singleton by JVM specification. No locking required.
 *
 * SOLID PRINCIPLES APPLIED:
 *   Single Responsibility — this enum owns only the concept of
 *   "what severity levels exist and how to map strings to them."
 *   Open/Closed — new log levels can be added as new constants
 *   without modifying existing parsing logic.
 *
 * LOG LEVEL ORDER (ascending severity):
 *   UNKNOWN < TRACE < DEBUG < INFO < WARN < ERROR < FATAL
 *
 * ALIASES SUPPORTED:
 *   Many frameworks use different names for the same concept:
 *     "WARNING"  → WARN
 *     "SEVERE"   → FATAL  (java.util.logging)
 *     "CRITICAL" → FATAL  (Python-style logs sometimes appear)
 *     "ERR"      → ERROR
 *     "DBG"      → DEBUG
 *     "TRC"      → TRACE
 *   All aliases are handled by fromString(). This prevents the
 *   GenericLogParser from creating "UNKNOWN" entries for valid
 *   log lines that just use a non-standard level name.
 *
 * TIME COMPLEXITY  : O(1) — lookup via pre-built HashMap
 * SPACE COMPLEXITY : O(k) — k = number of alias entries (~14)
 *
 * THREAD SAFETY:
 *   Fully thread-safe. Enums are initialized once by the class
 *   loader. The static LOOKUP_MAP is an unmodifiable map built
 *   during class initialization — no writes ever occur after that.
 *
 * MEMORY CONSIDERATIONS:
 *   Negligible. Seven enum constants + one small HashMap.
 *   This class is loaded once and stays in PermGen/Metaspace.
 *
 * COMMON MISTAKES AVOIDED:
 *   1. Using String constants for log levels → leads to typos,
 *      case-sensitivity bugs, and missed aliases.
 *   2. Using ordinal() for severity comparison → ordinal is
 *      order-of-declaration dependent. We use 'severity' field.
 *   3. Throwing on unknown level → we return UNKNOWN gracefully
 *      to avoid crashing the pipeline on malformed log lines.
 *
 * TESTING INSTRUCTIONS:
 *   See: LogLevelTest.java (Phase 12)
 *   Key assertions:
 *     - fromString("warning") == WARN
 *     - fromString("SEVERE")  == FATAL
 *     - fromString(null)      == UNKNOWN
 *     - ERROR.isAtLeast(WARN) == true
 * ============================================================
 */
public enum LogLevel {

    // =========================================================
    // ENUM CONSTANTS
    // Each constant carries:
    //   displayName — the canonical display string shown in UI
    //   severity    — numeric rank for comparison (higher = worse)
    //   color       — JavaFX CSS color hint for dashboard coloring
    // =========================================================

    /** Severity 0: Used when level cannot be determined from the log line. */
    UNKNOWN("UNKNOWN", 0, "#9E9E9E"),

    /** Severity 1: Most granular trace-level diagnostic output. */
    TRACE("TRACE", 1, "#90CAF9"),

    /** Severity 2: Developer-level debug information. */
    DEBUG("DEBUG", 2, "#80CBC4"),

    /** Severity 3: Normal operational messages confirming expected behavior. */
    INFO("INFO", 3, "#A5D6A7"),

    /** Severity 4: Potentially harmful situations that deserve attention. */
    WARN("WARN", 4, "#FFE082"),

    /** Severity 5: Error events that may still allow the app to continue. */
    ERROR("ERROR", 5, "#EF9A9A"),

    /**
     * Severity 6: Very severe errors — application will likely abort.
     * Maps from: SEVERE (JUL), CRITICAL (some systems).
     */
    FATAL("FATAL", 6, "#CE93D8");

    // =========================================================
    // INSTANCE FIELDS
    // =========================================================

    /** Canonical display name shown in the JavaFX UI. */
    private final String displayName;

    /**
     * Numeric severity rank.
     * Use this field (not ordinal()) for severity comparisons.
     * ordinal() is tied to declaration order and is fragile
     * if constants are ever reordered.
     */
    private final int severity;

    /**
     * Hex color code for JavaFX dashboard row coloring.
     * Each log level gets a distinct, accessible color.
     * Used by DashboardView to style TableRow cells.
     */
    private final String color;

    // =========================================================
    // ALIAS LOOKUP MAP
    //
    // Built once at class load time. Maps every known string
    // representation (including aliases) to the canonical enum.
    //
    // Key strategy:
    //   - All keys are stored in UPPERCASE
    //   - fromString() uppercases input before lookup
    //   - This makes lookups case-insensitive O(1)
    //
    // Performance: HashMap lookup is O(1) amortized.
    // This is critical because fromString() is called ONCE PER
    // LOG LINE — potentially billions of times on a 100GB file.
    // =========================================================
    private static final Map<String, LogLevel> LOOKUP_MAP;

    static {
        // Start with all enum names mapped to themselves
        Map<String, LogLevel> map = Arrays.stream(values())
                .collect(Collectors.toMap(
                        level -> level.displayName.toUpperCase(),
                        Function.identity()
                ));

        // ---- Standard aliases --------------------------------
        // java.util.logging uses "SEVERE" and "WARNING"
        map.put("WARNING", WARN);
        map.put("SEVERE",  FATAL);

        // Short abbreviations used in some legacy log formats
        map.put("ERR",     ERROR);
        map.put("DBG",     DEBUG);
        map.put("TRC",     TRACE);
        map.put("INF",     INFO);
        map.put("WRN",     WARN);
        map.put("FTL",     FATAL);

        // Python/syslog-style names sometimes appear in ingested logs
        map.put("CRITICAL", FATAL);
        map.put("NOTICE",   INFO);
        map.put("VERBOSE",  TRACE);

        // Wrap as unmodifiable — no modifications after init
        LOOKUP_MAP = Map.copyOf(map);
    }

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Constructs a LogLevel enum constant.
     *
     * @param displayName canonical name shown in the UI
     * @param severity    numeric rank (higher = more severe)
     * @param color       hex color for JavaFX cell styling
     */
    LogLevel(String displayName, int severity, String color) {
        this.displayName = displayName;
        this.severity    = severity;
        this.color       = color;
    }

    // =========================================================
    // FACTORY METHOD
    // =========================================================

    /**
     * Resolves a raw string from a log line to the corresponding
     * {@code LogLevel} constant. This is the PRIMARY entry point
     * used by all parser implementations.
     *
     * <p>Resolution strategy:
     * <ol>
     *   <li>Null or blank input → returns {@code UNKNOWN}</li>
     *   <li>Input is uppercased and trimmed</li>
     *   <li>Exact match in LOOKUP_MAP → returns match</li>
     *   <li>No match → returns {@code UNKNOWN} (never throws)</li>
     * </ol>
     *
     * <p><b>Performance note:</b> This method is called once per parsed
     * log line. On a 100 GB file with ~1 billion lines, it is called
     * ~1 billion times. The O(1) HashMap lookup is non-negotiable.
     *
     * @param raw the raw level string extracted from a log line
     *            (e.g., "INFO", "warning", "SEVERE", null)
     * @return the matched {@code LogLevel}, or {@code UNKNOWN} if
     *         the string cannot be resolved
     */
    public static LogLevel fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNKNOWN;
        }
        // Trim and uppercase for case-insensitive, whitespace-tolerant matching
        return LOOKUP_MAP.getOrDefault(raw.trim().toUpperCase(), UNKNOWN);
    }

    /**
     * Resolves a raw string to an {@code Optional<LogLevel>}.
     * Use this variant when the caller needs to distinguish between
     * "explicitly UNKNOWN" and "not found in map".
     *
     * @param raw the raw level string from a log line
     * @return Optional containing the resolved level, or empty if
     *         input was null/blank or unrecognized
     */
    public static Optional<LogLevel> fromStringOptional(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        LogLevel resolved = LOOKUP_MAP.get(raw.trim().toUpperCase());
        return Optional.ofNullable(resolved);
    }

    // =========================================================
    // COMPARISON UTILITIES
    // =========================================================

    /**
     * Returns {@code true} if this level's severity is greater than
     * or equal to the specified minimum level.
     *
     * <p>Example usage in filtering:
     * <pre>
     *   // Show only WARN and above in the dashboard
     *   logEntry.getLevel().isAtLeast(LogLevel.WARN)
     * </pre>
     *
     * @param minimumLevel the threshold level to compare against
     * @return true if this level is at least as severe as minimumLevel
     */
    public boolean isAtLeast(LogLevel minimumLevel) {
        return this.severity >= minimumLevel.severity;
    }

    /**
     * Returns {@code true} if this level's severity is strictly
     * greater than the specified level.
     *
     * @param other the level to compare against
     * @return true if this level is more severe than other
     */
    public boolean isMoreSevereThan(LogLevel other) {
        return this.severity > other.severity;
    }

    /**
     * Returns {@code true} if this level represents an actionable
     * problem — i.e., WARN, ERROR, or FATAL.
     * Useful for the StatisticsCollector to count "problem lines".
     *
     * @return true if level is WARN or higher
     */
    public boolean isProblematic() {
        return this.severity >= WARN.severity;
    }

    /**
     * Returns {@code true} if this level is an error-class event
     * — i.e., ERROR or FATAL.
     *
     * @return true if level is ERROR or FATAL
     */
    public boolean isError() {
        return this == ERROR || this == FATAL;
    }

    // =========================================================
    // ACCESSORS
    // =========================================================

    /**
     * Returns the canonical display name for this log level,
     * suitable for UI labels and export headers.
     *
     * @return the display name (e.g., "INFO", "WARN")
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Returns the numeric severity rank.
     * Higher values indicate more severe conditions.
     * Use this for sorting and filtering, NOT ordinal().
     *
     * @return severity rank (0 = UNKNOWN, 6 = FATAL)
     */
    public int getSeverity() {
        return severity;
    }

    /**
     * Returns the hex color string for JavaFX cell styling.
     * Format: "#RRGGBB"
     *
     * @return hex color code for this log level
     */
    public String getColor() {
        return color;
    }

    /**
     * Returns all levels that are at least as severe as the given
     * minimum. Useful for building filter checkboxes in the UI.
     *
     * @param minimum the minimum severity threshold
     * @return array of levels with severity >= minimum.severity
     */
    public static LogLevel[] levelsAtLeast(LogLevel minimum) {
        return Arrays.stream(values())
                .filter(level -> level.isAtLeast(minimum))
                .toArray(LogLevel[]::new);
    }

    /**
     * Returns the canonical display name.
     * Overrides Object.toString() so that log statements like
     * {@code log.debug("Parsed level: {}", logLevel)} produce
     * readable output (e.g., "INFO") rather than "INFO" from
     * Enum.toString() — which would already be the constant name,
     * but this makes intent explicit.
     *
     * @return the display name of this log level
     */
    @Override
    public String toString() {
        return displayName;
    }
}
