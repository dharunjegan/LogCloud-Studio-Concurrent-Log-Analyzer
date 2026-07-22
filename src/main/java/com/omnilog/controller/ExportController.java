package com.omnilog.controller;

import com.omnilog.engine.export.CsvExporter;
import com.omnilog.engine.export.ExportEngine;
import com.omnilog.engine.export.JsonExporter;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.LoggerUtil;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;

import java.io.File;
import java.net.URL;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;

/**
 * ============================================================
 * FILE         : ExportController.java
 * PACKAGE      : com.omnilog.controller
 * LOCATION     : src/main/java/com/omnilog/controller/
 * LAYER        : Controller Layer (MVC)
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   JavaFX Controller for the Export Dialog.
 *   Allows the user to select an export format (CSV, JSON),
 *   choose a destination file, and runs the export operation
 *   asynchronously with a progress bar.
 *
 * THREAD SAFETY:
 *   Runs export async via CompletableFuture. UI updates
 *   are dispatched back to the JavaFX Application Thread.
 * ============================================================
 */
public class ExportController implements Initializable {

    private static final Logger log = LoggerUtil.getLogger(ExportController.class);

    // =========================================================
    // FXML INJECTED NODES
    // =========================================================

    @FXML private ComboBox<ExportFormatWrapper> cmbFormat;
    @FXML private TextField txtFilePath;
    @FXML private Button btnBrowse;
    @FXML private Button btnExport;
    @FXML private Button btnCancel;
    @FXML private ProgressBar exportProgressBar;
    @FXML private Label lblStatus;

    // =========================================================
    // STATE
    // =========================================================

    private StatisticsReport reportToExport;
    private File selectedFile;

    // =========================================================
    // INITIALIZATION
    // =========================================================

    @Override
    public void initialize(URL url, ResourceBundle resources) {
        // Populate formats
        cmbFormat.setItems(FXCollections.observableArrayList(
                new ExportFormatWrapper(new CsvExporter()),
                new ExportFormatWrapper(new JsonExporter())
        ));
        cmbFormat.getSelectionModel().select(0);

        lblStatus.setText("Ready to export.");
        exportProgressBar.setProgress(0.0);
    }

    /**
     * Initializes the controller with the report to export.
     * Called by the parent controller before showing the dialog.
     */
    public void initReport(StatisticsReport report) {
        this.reportToExport = report;
    }

    // =========================================================
    // ACTIONS
    // =========================================================

    @FXML
    private void onBrowse() {
        ExportFormatWrapper selectedFormat = cmbFormat.getValue();
        if (selectedFormat == null) return;

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Export As");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                selectedFormat.engine().getFileChooserDescription(),
                "*." + selectedFormat.engine().getFileExtension()
        ));

        // Default file name
        String defaultName = "OmniLog_Export." + selectedFormat.engine().getFileExtension();
        chooser.setInitialFileName(defaultName);

        File file = chooser.showSaveDialog(btnBrowse.getScene().getWindow());
        if (file != null) {
            selectedFile = file;
            txtFilePath.setText(file.getAbsolutePath());
            lblStatus.setText("Ready to export.");
        }
    }

    @FXML
    private void onExport() {
        if (reportToExport == null) {
            showAlert(Alert.AlertType.ERROR, "No Data", "No analysis report available to export.");
            return;
        }

        if (selectedFile == null) {
            showAlert(Alert.AlertType.WARNING, "No File", "Please select a destination file.");
            return;
        }

        ExportEngine engine = cmbFormat.getValue().engine();
        
        // Disable UI
        setExportRunning(true);
        lblStatus.setText("Exporting...");
        exportProgressBar.setProgress(ProgressIndicator.INDETERMINATE_PROGRESS);

        // Wire progress callback
        engine.setProgressCallback(progress -> 
            Platform.runLater(() -> exportProgressBar.setProgress(progress))
        );

        long startMs = System.currentTimeMillis();

        CompletableFuture.supplyAsync(() -> {
            try {
                return engine.export(reportToExport, selectedFile.toPath());
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).thenAcceptAsync(result -> {
            Platform.runLater(() -> {
                setExportRunning(false);
                exportProgressBar.setProgress(1.0);
                lblStatus.setText("Export complete: " + result.summary());
                showAlert(Alert.AlertType.INFORMATION, "Export Complete", 
                        "Successfully exported to:\n" + selectedFile.getAbsolutePath());
                closeDialog();
            });
        }).exceptionally(ex -> {
            Platform.runLater(() -> {
                setExportRunning(false);
                exportProgressBar.setProgress(0.0);
                lblStatus.setText("Export failed.");
                log.error("Export failed", ex);
                showAlert(Alert.AlertType.ERROR, "Export Failed", ex.getMessage());
            });
            return null;
        });
    }

    @FXML
    private void onCancel() {
        closeDialog();
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private void setExportRunning(boolean running) {
        btnExport.setDisable(running);
        btnBrowse.setDisable(running);
        cmbFormat.setDisable(running);
    }

    private void closeDialog() {
        Stage stage = (Stage) btnCancel.getScene().getWindow();
        stage.close();
    }

    private void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    // =========================================================
    // NESTED WRAPPER
    // =========================================================

    /**
     * Wraps an ExportEngine for display in a ComboBox.
     */
    private record ExportFormatWrapper(ExportEngine engine) {
        @Override
        public String toString() {
            return engine.getFormatName();
        }
    }
}
