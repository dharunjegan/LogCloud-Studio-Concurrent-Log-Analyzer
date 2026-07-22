package com.omnilog.app;

import com.omnilog.config.ConfigManager;
import com.omnilog.config.Constants;
import com.omnilog.util.LoggerUtil;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.URL;

/**
 * ============================================================
 * FILE         : OmniLogApp.java
 * PACKAGE      : com.omnilog.app
 * LOCATION     : src/main/java/com/omnilog/app/
 * LAYER        : Application Entry Point
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   JavaFX Application entry point. Responsible for:
 *   1. Bootstrapping the JavaFX runtime
 *   2. Loading the root FXML (MainView.fxml)
 *   3. Configuring the primary Stage (window title, size, icon)
 *   4. Creating the global AnalysisService
 *   5. Graceful shutdown on window close
 *
 *   MAIN METHOD:
 *   The static main() method calls Application.launch() which
 *   starts the JavaFX runtime on the JavaFX Application Thread
 *   and then calls start(primaryStage).
 *
 *   JPMS NOTE:
 *   JavaFX modules need access to this package via module-info.java:
 *     opens com.omnilog.app to javafx.graphics, javafx.fxml;
 *   This is already defined in module-info.java (Phase 1).
 *
 * ============================================================
 */
public class OmniLogApp extends Application {

    private static final Logger log = LoggerUtil.getLogger(OmniLogApp.class);

    /**
     * Global AnalysisService — created once, shared with all controllers
     * via the FXML controller factory or static accessor.
     */
    private static AnalysisService analysisService;

    // =========================================================
    // JAVAFX APPLICATION LIFECYCLE
    // =========================================================

    /**
     * JavaFX entry point. Called by the JavaFX runtime on the
     * Application Thread after launch().
     *
     * @param primaryStage the primary window provided by JavaFX
     * @throws IOException if the FXML file cannot be loaded
     */
    @Override
    public void start(Stage primaryStage) throws IOException {
        LoggerUtil.setPhase(LoggerUtil.PHASE_STARTUP);
        log.info("OmniLog Visualizer {} starting...", Constants.UI.APP_VERSION);

        // Initialize the singleton AnalysisService
        analysisService = new AnalysisService();

        // Load the main FXML layout
        URL fxmlUrl = getClass().getResource("/fxml/MainView.fxml");
        if (fxmlUrl == null) {
            throw new IOException("Cannot find /fxml/MainView.fxml in classpath. " +
                    "Ensure it is present in src/main/resources/fxml/");
        }

        FXMLLoader loader = new FXMLLoader(fxmlUrl);
        // Controller factory: inject AnalysisService into DashboardController
        loader.setControllerFactory(clazz -> {
            try {
                if (clazz == com.omnilog.controller.DashboardController.class) {
                    return new com.omnilog.controller.DashboardController(analysisService);
                }
                return clazz.getDeclaredConstructor().newInstance();
            } catch (Exception e) {
                throw new RuntimeException("Failed to instantiate controller: " + clazz, e);
            }
        });

        Scene scene = new Scene(loader.load(),
                Constants.UI.DEFAULT_WINDOW_WIDTH,
                Constants.UI.DEFAULT_WINDOW_HEIGHT);

        // Apply the CSS theme
        URL cssUrl = getClass().getResource("/css/dark-theme.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        } else {
            log.warn("dark-theme.css not found — running without custom styles.");
        }

        // Configure stage: UNDECORATED = custom title bar, no OS chrome
        primaryStage.initStyle(StageStyle.UNDECORATED);
        primaryStage.setTitle(Constants.UI.APP_TITLE + " v" + Constants.UI.APP_VERSION);
        primaryStage.setMinWidth(Constants.UI.MIN_WINDOW_WIDTH);
        primaryStage.setMinHeight(Constants.UI.MIN_WINDOW_HEIGHT);

        // Set X/Y BEFORE setScene and show() so the window's very first
        // rendered frame is already at the screen center — no position jump.
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        primaryStage.setX((screen.getWidth()  - Constants.UI.DEFAULT_WINDOW_WIDTH)  / 2.0);
        primaryStage.setY((screen.getHeight() - Constants.UI.DEFAULT_WINDOW_HEIGHT) / 2.0);

        primaryStage.setScene(scene);

        // Load application icon (if present)
        URL iconUrl = getClass().getResource("/images/omnilog-icon.png");
        if (iconUrl != null) {
            primaryStage.getIcons().add(new Image(iconUrl.toExternalForm()));
        }

        // Graceful shutdown on window close
        primaryStage.setOnCloseRequest(event -> {
            log.info("Application close requested — initiating graceful shutdown.");
            analysisService.close();
            Platform.exit();
        });

        // Show window — already at correct position, no animation tricks
        primaryStage.show();

        log.info("OmniLog Visualizer started successfully. Window: {}×{}",
                Constants.UI.DEFAULT_WINDOW_WIDTH, Constants.UI.DEFAULT_WINDOW_HEIGHT);
        LoggerUtil.cleanupMdc();
    }

    /**
     * Called by the JavaFX runtime when the application is stopping.
     * Ensures resources are released even if stop() is called without
     * a window close event.
     */
    @Override
    public void stop() {
        log.info("JavaFX stop() called — releasing resources.");
        if (analysisService != null) {
            analysisService.close();
        }
    }

    // =========================================================
    // STATIC ACCESSOR (for controllers that can't use injection)
    // =========================================================

    /**
     * Returns the global AnalysisService instance.
     * Controllers that cannot receive the service via constructor
     * injection may use this static accessor.
     *
     * @return the global AnalysisService
     */
    public static AnalysisService getAnalysisService() {
        return analysisService;
    }

    // =========================================================
    // MAIN
    // =========================================================

    /**
     * Application entry point.
     * Launches the JavaFX runtime.
     *
     * @param args command-line arguments (not used)
     */
    public static void main(String[] args) {
        // Log JVM info at startup for diagnostics
        System.out.printf("OmniLog Visualizer%nJava: %s%nJVM: %s%nHeap: %d MB max%n",
                System.getProperty("java.version"),
                System.getProperty("java.vm.name"),
                Runtime.getRuntime().maxMemory() / (1024 * 1024));

        Application.launch(OmniLogApp.class, args);
    }
}
