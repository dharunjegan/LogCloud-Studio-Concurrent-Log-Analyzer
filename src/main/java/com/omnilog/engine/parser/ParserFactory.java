package com.omnilog.engine.parser;

import com.omnilog.config.AppConfig;
import com.omnilog.config.Constants;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * ============================================================
 * FILE         : ParserFactory.java
 * PACKAGE      : com.omnilog.engine.parser
 * LOCATION     : src/main/java/com/omnilog/engine/parser/
 * LAYER        : Parser Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Factory and auto-detection service for {@link LogParser} instances.
 *   Responsibilities:
 *     1. Auto-detects the log format by analyzing sample lines from
 *        the file's beginning using a confidence-scoring contest
 *     2. Creates and returns the best-matching parser
 *     3. Provides explicit parser creation by format name (for user override)
 *     4. Maintains a registry of all available parsers
 *
 *   AUTO-DETECTION ALGORITHM:
 *     1. Read the first N lines of the file (N = FORMAT_DETECT_SAMPLE_LINES)
 *     2. Ask each registered parser: "what is your confidence for this sample?"
 *        (via LogParser.computeConfidence())
 *     3. Select the parser with the highest confidence
 *     4. If no parser exceeds Constants.Parser.FORMAT_DETECT_CONFIDENCE threshold,
 *        fall back to GenericLogParser
 *
 *   THIS IS THE FACTORY METHOD PATTERN:
 *   - The "product" is a LogParser instance
 *   - The "factory method" is detect(Path, Charset)
 *   - The "concrete products" are Log4jLogParser, ApacheLogParser, GenericLogParser
 *   - The "creator" is ParserFactory
 *
 * THREAD SAFETY:
 *   ✅ ParserFactory is stateless. No fields other than the AppConfig.
 *   ✅ The PARSERS list is unmodifiable after construction.
 *   ✅ detect() and create() can be called from any thread.
 *
 * EXTENSIBILITY:
 *   To add a new format: create a new LogParser implementation,
 *   then add an instance to the PARSERS list here.
 *   NO other classes need to change (Open/Closed Principle).
 * ============================================================
 */
public class ParserFactory {

    private static final Logger log = LoggerUtil.getLogger(ParserFactory.class);

    // =========================================================
    // REGISTERED PARSERS (ordered from most-specific to most-general)
    // =========================================================

    /**
     * All registered parser instances.
     * Order matters for tie-breaking when confidence is equal.
     * More specific parsers are listed first.
     *
     * The list is static — parsers are shared across all
     * ParserFactory instances (they are stateless by contract).
     */
    private static final List<LogParser> REGISTERED_PARSERS = List.of(
            new Log4jLogParser(),   // Most specific — Java app logs
            new ApacheLogParser(),  // Web server access logs
            new GenericLogParser()  // Catch-all fallback
    );

    /** Runtime configuration for defaults. */
    private final AppConfig config;

    // =========================================================
    // CONSTRUCTOR
    // =========================================================

    /**
     * Creates a ParserFactory with the given runtime configuration.
     *
     * @param config application configuration
     * @throws NullPointerException if config is null
     */
    public ParserFactory(AppConfig config) {
        this.config = ValidationUtils.requireNonNull(config, "config");
    }

    // =========================================================
    // AUTO-DETECTION API
    // =========================================================

    /**
     * Auto-detects the log format of the given file and returns the
     * best-matching {@link LogParser}.
     *
     * <p>If auto-detection is disabled in config, returns the default
     * parser specified by {@code config.getDefaultLogFormat()}.
     *
     * <p>If confidence is below the threshold for all parsers,
     * falls back to {@link GenericLogParser}.
     *
     * @param filePath the log file to analyze
     * @param charset  the file's detected charset
     * @return the best-matching LogParser, never null
     * @throws IOException if sample lines cannot be read
     */
    public LogParser detect(Path filePath, Charset charset) throws IOException {
        ValidationUtils.requireReadableFile(filePath, "filePath");
        ValidationUtils.requireNonNull(charset, "charset");

        if (!config.isAutoDetectFormat()) {
            log.info("Auto-detection disabled — using default format: {}",
                    config.getDefaultLogFormat());
            return create(config.getDefaultLogFormat());
        }

        log.info("Auto-detecting log format for: {}", filePath.getFileName());

        // Read sample lines from the file beginning
        List<String> sampleLines = readSampleLines(filePath, charset,
                Constants.Parser.FORMAT_DETECT_SAMPLE_LINES);

        if (sampleLines.isEmpty()) {
            log.warn("No sample lines available for format detection — using Generic parser.");
            return new GenericLogParser();
        }

        // Score each parser
        List<ParserScore> scores = new ArrayList<>();
        for (LogParser parser : REGISTERED_PARSERS) {
            double confidence = parser.computeConfidence(sampleLines);
            scores.add(new ParserScore(parser, confidence));
            log.debug("Format detection: {} confidence = {}%",
                    parser.getFormatName(), String.format("%.1f", confidence * 100.0));
        }

        // Select the highest-confidence parser
        Optional<ParserScore> best = scores.stream()
                .filter(s -> s.confidence() >= Constants.Parser.FORMAT_DETECT_CONFIDENCE)
                .max(Comparator.comparingDouble(ParserScore::confidence));

        LogParser selected;
        if (best.isPresent()) {
            selected = best.get().parser();
            log.info("Auto-detected format: {} ({}% confidence)",
                    selected.getFormatName(), String.format("%.1f", best.get().confidence() * 100.0));
        } else {
            selected = new GenericLogParser();
            log.info("No format matched with sufficient confidence — using Generic parser.");
        }

        return selected;
    }

    /**
     * Creates a {@link LogParser} for the given format name.
     * Used when the user manually selects a format in the UI.
     *
     * @param formatName the format name (case-insensitive)
     * @return the matching parser, or GenericLogParser as fallback
     */
    public LogParser create(String formatName) {
        if (formatName == null || formatName.isBlank()) {
            return new GenericLogParser();
        }

        return switch (formatName.trim().toLowerCase()) {
            case "log4j/logback", "log4j", "logback" -> new Log4jLogParser();
            case "apache combined", "apache", "combined" -> new ApacheLogParser();
            case "generic" -> new GenericLogParser();
            default -> {
                log.warn("Unknown format name '{}' — using Generic parser.", formatName);
                yield new GenericLogParser();
            }
        };
    }

    // =========================================================
    // UTILITY METHODS
    // =========================================================

    /**
     * Returns the list of all registered parser format names.
     * Used by SettingsWindow to populate the format selector combo box.
     *
     * @return unmodifiable list of format names
     */
    public static List<String> getAvailableFormats() {
        return REGISTERED_PARSERS.stream()
                .map(LogParser::getFormatName)
                .collect(Collectors.toUnmodifiableList());
    }

    /**
     * Reads the first N non-blank lines from the file for format detection.
     *
     * @param filePath the file to sample
     * @param charset  the file's charset
     * @param maxLines maximum lines to read
     * @return list of sample lines (may be fewer than maxLines if file is short)
     * @throws IOException if the file cannot be read
     */
    private static List<String> readSampleLines(Path filePath, Charset charset,
                                                  int maxLines) throws IOException {
        List<String> samples = new ArrayList<>(maxLines);
        try (var reader = Files.newBufferedReader(filePath, charset)) {
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null && count < maxLines) {
                if (!line.isBlank()) {
                    samples.add(line);
                    count++;
                }
            }
        }
        log.debug("Read {} sample lines for format detection from {}",
                samples.size(), filePath.getFileName());
        return samples;
    }

    // =========================================================
    // PRIVATE RECORD: ParserScore
    // =========================================================

    /**
     * Pairs a LogParser with its confidence score for selection.
     *
     * @param parser     the parser being scored
     * @param confidence the confidence score [0.0, 1.0]
     */
    private record ParserScore(LogParser parser, double confidence) {}
}
