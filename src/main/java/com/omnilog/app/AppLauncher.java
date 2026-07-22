package com.omnilog.app;

/**
 * ============================================================
 * FILE         : AppLauncher.java
 * PACKAGE      : com.omnilog.app
 * LOCATION     : src/main/java/com/omnilog/app/
 * LAYER        : Application Entry Point Wrapper
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Wrapper class to launch the JavaFX application.
 *   
 *   WHY IS THIS NEEDED?
 *   In Java 11+ (when JavaFX was decoupled from the JDK), launching
 *   a fat JAR where the main class directly extends javafx.application.Application
 *   will result in a runtime error ("JavaFX runtime components are missing").
 *   This is because the JVM strictly checks the module path if the main
 *   class extends Application.
 *
 *   By using a separate launcher class that DOES NOT extend Application,
 *   the JVM doesn't perform this check, allowing the fat JAR to boot
 *   and load the JavaFX dependencies from the classpath perfectly.
 * ============================================================
 */
public class AppLauncher {

    /**
     * Entry point for the executable JAR.
     * Passes command line arguments to the actual JavaFX application.
     *
     * @param args command line arguments
     */
    public static void main(String[] args) {
        // Delegate to the class extending javafx.application.Application
        OmniLogApp.main(args);
    }
}
