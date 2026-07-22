module com.omnilog {
    requires javafx.controls;
    requires javafx.fxml;
    requires javafx.graphics;
    requires javafx.base;
    requires javafx.swing;
    
    requires org.slf4j;
    requires ch.qos.logback.classic;
    requires ch.qos.logback.core;
    
    requires com.fasterxml.jackson.databind;
    requires com.fasterxml.jackson.datatype.jsr310;
    requires com.google.gson;
    
    requires org.apache.pdfbox;
    requires org.apache.poi.ooxml;
    requires org.apache.commons.csv;
    
    requires org.jfree.jfreechart;
    
    requires java.desktop;
    requires java.management;
    requires java.logging;
    requires java.prefs;
    requires java.sql;

    // Export all packages
    exports com.omnilog.app;
    exports com.omnilog.config;
    exports com.omnilog.controller;
    exports com.omnilog.model;
    exports com.omnilog.util;
    exports com.omnilog.engine.concurrency;
    exports com.omnilog.engine.export;
    exports com.omnilog.engine.memory;
    exports com.omnilog.engine.parser;
    exports com.omnilog.engine.search;
    exports com.omnilog.engine.statistics;

    // Open packages for reflection
    opens com.omnilog.app to javafx.graphics, javafx.fxml;
    opens com.omnilog.controller to javafx.fxml;
    opens com.omnilog.model to javafx.base, com.fasterxml.jackson.databind;
    opens com.omnilog.config to com.fasterxml.jackson.databind;
}
