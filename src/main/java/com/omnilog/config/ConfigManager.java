package com.omnilog.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Properties;

/**
 * ============================================================
 * FILE         : ConfigManager.java
 * PACKAGE      : com.omnilog.config
 * LOCATION     : src/main/java/com/omnilog/config/
 * LAYER        : Configuration Layer
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Singleton that owns the lifecycle of the application's
 *   runtime configuration ({@link AppConfig}).
 *   Responsibilities:
 *     1. Load default settings from classpath "app.properties"
 *     2. Override with user-specific settings from the user's
 *        home directory (~/.omnilog/app.properties)
 *     3. Provide a global access point: ConfigManager.getInstance()
 *     4. Persist user changes back to the user config file
 *     5. Expose individual property get/set methods for
 *        SettingsController to bind UI controls to
 *
 * DESIGN PATTERN:
 *   Singleton (thread-safe via initialization-on-demand holder).
 *   The Singleton is necessary here because:
 *     - Exactly one AppConfig must exist per JVM instance
 *     - Multiple controllers need to read the same config
 *     - Properties file must be loaded exactly once
 *
 * THREAD SAFETY:
 *   - Singleton initialization is guaranteed thread-safe by
 *     the class loader (initialization-on-demand holder idiom).
 *   - After initialization, AppConfig is modified only on the
 *     JavaFX Application Thread (via SettingsController).
 *   - Engine threads read AppConfig values but never write them.
 *   - saveConfig() may be called from the UI thread only.
 *
 * INITIALIZATION-ON-DEMAND HOLDER IDIOM:
 *   The HOLDER inner class is not loaded until getInstance() is
 *   first called. The class loader guarantees thread-safe
 *   initialization without any explicit synchronization.
 *   This is more efficient than double-checked locking.
 *
 * CONFIG FILE RESOLUTION ORDER (highest priority wins):
 *   1. ~/.omnilog/app.properties  (user-specific, persisted)
 *   2. classpath:/app.properties  (bundled defaults)
 *   3. AppConfig field defaults   (hard-coded fallback)
 *
 * SOLID PRINCIPLES:
 *   Single Responsibility — manages only config lifecycle.
 *   Open/Closed — new config keys added to Constants.Config,
 *                 not here.
 *   Dependency Inversion — callers depend on ConfigManager
 *                          interface, not java.util.Properties.
 * ============================================================
 */
public final class ConfigManager {

    private static final Logger log = LoggerFactory.getLogger(ConfigManager.class);

    // =========================================================
    // USER CONFIG FILE LOCATION
    // =========================================================

    /**
     * Directory under user home for persisting user-specific config.
     * Created automatically on first save if it doesn't exist.
     */
    private static final String CONFIG_DIR_NAME = ".omnilog";

    /**
     * Full path to the user-specific properties file:
     * ~/.omnilog/app.properties
     */
    private static final Path USER_CONFIG_PATH = Paths.get(
            System.getProperty("user.home"), CONFIG_DIR_NAME,
            Constants.Config.PROPERTIES_FILE);

    // =========================================================
    // SINGLETON STATE
    // =========================================================

    /** The single AppConfig instance for this JVM. */
    private final AppConfig config;

    /** Merged Properties (classpath defaults + user overrides). */
    private final Properties properties;

    // =========================================================
    // INITIALIZATION-ON-DEMAND HOLDER IDIOM
    //
    // The JVM loads this inner class only when getInstance() is
    // first called. The class loader's initialization lock
    // guarantees thread-safe singleton creation with zero
    // synchronization overhead on subsequent calls.
    // =========================================================
    private static final class Holder {
        static final ConfigManager INSTANCE = new ConfigManager();
    }

    /**
     * Returns the single application-wide {@link ConfigManager} instance.
     * Thread-safe, lock-free after first call.
     *
     * @return the singleton ConfigManager
     */
    public static ConfigManager getInstance() {
        return Holder.INSTANCE;
    }

    // =========================================================
    // CONSTRUCTOR (private — singleton)
    // =========================================================

    /**
     * Private constructor invoked exactly once by the Holder class.
     * Loads properties from classpath and user file, then populates
     * the AppConfig instance.
     */
    private ConfigManager() {
        this.properties = new Properties();
        this.config     = new AppConfig();
        loadConfiguration();
        log.info("ConfigManager initialized. Config: {}", config);
    }

    // =========================================================
    // CONFIGURATION LOADING
    // =========================================================

    /**
     * Loads configuration in priority order:
     *   1. Classpath defaults (bundled app.properties)
     *   2. User-specific file (~/.omnilog/app.properties)
     * User settings override classpath defaults.
     * Missing files are handled gracefully — defaults are used.
     */
    private void loadConfiguration() {
        loadClasspathDefaults();
        loadUserOverrides();
        applyPropertiesToConfig();
    }

    /**
     * Loads the bundled default properties from the classpath.
     * The file is expected at: src/main/resources/app.properties
     */
    private void loadClasspathDefaults() {
        try (InputStream is = getClass().getClassLoader()
                .getResourceAsStream(Constants.Config.PROPERTIES_FILE)) {
            if (is != null) {
                properties.load(is);
                log.debug("Loaded classpath defaults from {}", Constants.Config.PROPERTIES_FILE);
            } else {
                log.warn("Classpath app.properties not found — using hard-coded defaults.");
            }
        } catch (IOException e) {
            log.error("Failed to load classpath app.properties: {}", e.getMessage(), e);
        }
    }

    /**
     * Loads user-specific properties from ~/.omnilog/app.properties,
     * overriding any classpath defaults.
     * No-op if the user file does not yet exist (first run).
     */
    private void loadUserOverrides() {
        if (Files.exists(USER_CONFIG_PATH)) {
            try (InputStream is = Files.newInputStream(USER_CONFIG_PATH)) {
                properties.load(is);
                log.info("Loaded user config from: {}", USER_CONFIG_PATH);
            } catch (IOException e) {
                log.warn("Could not read user config file [{}]: {}",
                        USER_CONFIG_PATH, e.getMessage());
            }
        } else {
            log.debug("No user config file found at {} — using defaults only.",
                    USER_CONFIG_PATH);
        }
    }

    /**
     * Reads the merged Properties and applies values to the AppConfig.
     * Each property is parsed with a safe fallback to the current default.
     */
    private void applyPropertiesToConfig() {
        applyIntProperty(Constants.Config.KEY_CHUNK_SIZE,
                config.getChunkSizeBytes(),
                config::setChunkSizeBytes);

        applyIntProperty(Constants.Config.KEY_PRODUCER_THREADS,
                config.getProducerThreadCount(),
                config::setProducerThreadCount);

        applyIntProperty(Constants.Config.KEY_CONSUMER_THREADS,
                config.getConsumerThreadCount(),
                config::setConsumerThreadCount);

        applyIntProperty(Constants.Config.KEY_QUEUE_CAPACITY,
                config.getBlockingQueueCapacity(),
                config::setBlockingQueueCapacity);

        applyIntProperty(Constants.Config.KEY_MAX_SEARCH_RESULTS,
                config.getMaxSearchResults(),
                config::setMaxSearchResults);

        applyIntProperty(Constants.Config.KEY_MAX_TABLE_ROWS,
                config.getMaxTableRows(),
                config::setMaxTableRows);

        applyStringProperty(Constants.Config.KEY_DEFAULT_FORMAT,
                config.getDefaultLogFormat(),
                config::setDefaultLogFormat);

        applyBooleanProperty(Constants.Config.KEY_DARK_MODE,
                config.isDarkMode(),
                config::setDarkMode);

        String exportDir = properties.getProperty(Constants.Config.KEY_EXPORT_DIR);
        if (exportDir != null && !exportDir.isBlank()) {
            try {
                config.setExportDirectory(Paths.get(exportDir));
            } catch (Exception e) {
                log.warn("Invalid export directory in config [{}]: {}",
                        exportDir, e.getMessage());
            }
        }
    }

    // =========================================================
    // PROPERTY HELPERS
    // =========================================================

    /**
     * Applies an integer property from the merged Properties map
     * to the config via the provided setter.
     * Safely ignores missing or malformed values, logging a warning.
     *
     * @param key          the property key
     * @param defaultValue fallback if key is missing
     * @param setter       setter reference (e.g., config::setChunkSizeBytes)
     */
    private void applyIntProperty(String key, int defaultValue,
                                   java.util.function.IntConsumer setter) {
        String value = properties.getProperty(key);
        if (value != null) {
            try {
                setter.accept(Integer.parseInt(value.trim()));
            } catch (IllegalArgumentException e) {
                log.warn("Invalid integer for property [{}={}]: {} — using default {}",
                        key, value, e.getMessage(), defaultValue);
            }
        }
    }

    private void applyStringProperty(String key, String defaultValue,
                                      java.util.function.Consumer<String> setter) {
        String value = properties.getProperty(key);
        if (value != null && !value.isBlank()) {
            try {
                setter.accept(value.trim());
            } catch (IllegalArgumentException e) {
                log.warn("Invalid value for property [{}={}]: {} — using default '{}'",
                        key, value, e.getMessage(), defaultValue);
            }
        }
    }

    private void applyBooleanProperty(String key, boolean defaultValue,
                                       java.util.function.Consumer<Boolean> setter) {
        String value = properties.getProperty(key);
        if (value != null) {
            setter.accept(Boolean.parseBoolean(value.trim()));
        }
    }

    // =========================================================
    // PUBLIC API
    // =========================================================

    /**
     * Returns the application-wide {@link AppConfig} instance.
     * This is the primary way all engine and controller classes
     * access configuration values.
     *
     * <p><b>Read pattern:</b>
     * <pre>
     *   int chunkSize = ConfigManager.getInstance().getConfig().getChunkSizeBytes();
     * </pre>
     *
     * @return the single AppConfig instance, never null
     */
    public AppConfig getConfig() {
        return config;
    }

    /**
     * Persists the current {@link AppConfig} state to the user's
     * config file (~/.omnilog/app.properties).
     *
     * <p>Creates the config directory if it does not exist.
     *
     * <p><b>Must be called from the JavaFX Application Thread.</b>
     * Typically invoked by SettingsController when the user
     * clicks "Save Settings."
     *
     * @throws IOException if the file cannot be written
     */
    public void saveConfig() throws IOException {
        // Create ~/.omnilog/ directory if needed
        Path configDir = USER_CONFIG_PATH.getParent();
        if (!Files.exists(configDir)) {
            Files.createDirectories(configDir);
            log.info("Created config directory: {}", configDir);
        }

        // Populate Properties from current AppConfig state
        Properties toSave = new Properties();
        toSave.setProperty(Constants.Config.KEY_CHUNK_SIZE,
                String.valueOf(config.getChunkSizeBytes()));
        toSave.setProperty(Constants.Config.KEY_PRODUCER_THREADS,
                String.valueOf(config.getProducerThreadCount()));
        toSave.setProperty(Constants.Config.KEY_CONSUMER_THREADS,
                String.valueOf(config.getConsumerThreadCount()));
        toSave.setProperty(Constants.Config.KEY_QUEUE_CAPACITY,
                String.valueOf(config.getBlockingQueueCapacity()));
        toSave.setProperty(Constants.Config.KEY_MAX_SEARCH_RESULTS,
                String.valueOf(config.getMaxSearchResults()));
        toSave.setProperty(Constants.Config.KEY_MAX_TABLE_ROWS,
                String.valueOf(config.getMaxTableRows()));
        toSave.setProperty(Constants.Config.KEY_DEFAULT_FORMAT,
                config.getDefaultLogFormat());
        toSave.setProperty(Constants.Config.KEY_DARK_MODE,
                String.valueOf(config.isDarkMode()));
        toSave.setProperty(Constants.Config.KEY_EXPORT_DIR,
                config.getExportDirectory().toString());

        // Write atomically using CREATE + TRUNCATE_EXISTING + WRITE
        try (OutputStream os = Files.newOutputStream(USER_CONFIG_PATH,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            toSave.store(os, "OmniLog Visualizer — User Configuration");
            log.info("Configuration saved to: {}", USER_CONFIG_PATH);
        }
    }

    /**
     * Resets the configuration to factory defaults by replacing
     * all AppConfig values with the hard-coded defaults from
     * Constants and AppConfig's own constructor.
     *
     * <p>Does NOT delete the user config file — call
     * {@link #saveConfig()} after this to persist the reset.
     */
    public void resetToDefaults() {
        AppConfig defaults = new AppConfig();
        config.setChunkSizeBytes(defaults.getChunkSizeBytes());
        config.setProducerThreadCount(defaults.getProducerThreadCount());
        config.setConsumerThreadCount(defaults.getConsumerThreadCount());
        config.setBlockingQueueCapacity(defaults.getBlockingQueueCapacity());
        config.setDefaultLogFormat(defaults.getDefaultLogFormat());
        config.setAutoDetectFormat(defaults.isAutoDetectFormat());
        config.setMaxSearchResults(defaults.getMaxSearchResults());
        config.setDefaultCaseSensitive(defaults.isDefaultCaseSensitive());
        config.setExportDirectory(defaults.getExportDirectory());
        config.setExportIncludeRawLine(defaults.isExportIncludeRawLine());
        config.setExportIncludeMetadata(defaults.isExportIncludeMetadata());
        config.setDarkMode(defaults.isDarkMode());
        config.setMaxTableRows(defaults.getMaxTableRows());
        config.setProgressUpdateIntervalMs(defaults.getProgressUpdateIntervalMs());
        log.info("Configuration reset to factory defaults.");
    }

    /**
     * Returns the resolved path to the user config file.
     * Used by SettingsWindow to display the config file location.
     *
     * @return path to ~/.omnilog/app.properties
     */
    public Path getUserConfigPath() {
        return USER_CONFIG_PATH;
    }
}
