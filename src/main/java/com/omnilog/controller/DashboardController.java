package com.omnilog.controller;

import com.omnilog.app.AnalysisService;
import com.omnilog.config.Constants;
import com.omnilog.engine.statistics.PerformanceMonitor;
import com.omnilog.model.LogEntry;
import com.omnilog.model.StatisticsReport;
import com.omnilog.util.FileUtils;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import com.omnilog.util.ValidationUtils;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.image.Image;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;

/**
 * ============================================================
 * DashboardController.java
 * High-performance JavaFX controller for OmniLog Visualizer.
 * ============================================================
 */
public class DashboardController implements Initializable {

    private static final Logger log = LoggerUtil.getLogger(DashboardController.class);

    @FXML private Label lblFileInfo;
    @FXML private Label lblStatus;
    @FXML private Label lblStatusDot;
    @FXML private Label lblTotalLines;
    @FXML private Label lblErrorCount;
    @FXML private Label lblWarnCount;
    @FXML private Label lblThroughput;
    @FXML private Label lblElapsedTime;
    @FXML private Label lblParseFailures;

    @FXML private ProgressBar progressBar;

    @FXML private TableView<LogEntry> logTable;
    @FXML private TableColumn<LogEntry, Long> colLineNumber;
    @FXML private TableColumn<LogEntry, String> colTimestamp;
    @FXML private TableColumn<LogEntry, String> colLevel;
    @FXML private TableColumn<LogEntry, String> colLogger;
    @FXML private TableColumn<LogEntry, String> colMessage;

    @FXML private Button btnOpenFile;
    @FXML private Button btnStartAnalysis;
    @FXML private Button btnCancelAnalysis;
    @FXML private Button btnExport;

    @FXML private ComboBox<String> cmbLogFormat;
    @FXML private TextField txtFilterKeyword;
    @FXML private VBox statsPanel;

    @FXML private Button btnMinimize;
    @FXML private Button btnMaximize;
    @FXML private Button btnClose;

    private double dragOffsetX;
    private double dragOffsetY;

    private final AnalysisService analysisService;
    private Path selectedFilePath;
    private final ObservableList<LogEntry> logEntries = FXCollections.observableArrayList();
    private FilteredList<LogEntry> filteredEntries;
    private StatisticsReport lastReport;

    /** Root StackPane — used to show toast overlay notifications. */
    @FXML private StackPane rootStack;

    public DashboardController(AnalysisService analysisService) {
        this.analysisService = ValidationUtils.requireNonNull(analysisService, "analysisService");
    }

    @Override
    public void initialize(URL url, ResourceBundle resources) {
        setupTableColumns();

        // Wrap in FilteredList so the keyword filter field works live
        filteredEntries = new FilteredList<>(logEntries, e -> true);
        logTable.setItems(filteredEntries);

        // Wire filter field → live predicate
        txtFilterKeyword.textProperty().addListener((obs, oldVal, newVal) -> {
            String kw = newVal == null ? "" : newVal.trim().toLowerCase();
            filteredEntries.setPredicate(entry -> {
                if (kw.isEmpty()) return true;
                return entry.getMessage().toLowerCase().contains(kw)
                    || entry.getLevel().getDisplayName().toLowerCase().contains(kw)
                    || entry.getLoggerName().orElse("").toLowerCase().contains(kw);
            });
        });

        List<String> formats = new ArrayList<>();
        formats.add("Auto-Detect");
        formats.addAll(com.omnilog.engine.parser.ParserFactory.getAvailableFormats());
        cmbLogFormat.setItems(FXCollections.observableArrayList(formats));
        cmbLogFormat.getSelectionModel().select(0);
        // Format combo is ALWAYS enabled — user can switch format anytime
        cmbLogFormat.setDisable(false);

        // ── Anti-shake fix for UNDECORATED window ─────────────────────
        // JavaFX fires a focus / layout pass when a ComboBox popup opens,
        // which nudges the undecorated Stage position. Pinning X/Y before
        // and restoring it after eliminates the visible shake.
        cmbLogFormat.showingProperty().addListener((obs, wasShowing, isShowing) -> {
            if (cmbLogFormat.getScene() == null) return;
            Stage stage = (Stage) cmbLogFormat.getScene().getWindow();
            if (isShowing) {
                // Capture current position the moment the popup opens
                final double savedX = stage.getX();
                final double savedY = stage.getY();
                // Restore on next pulse so we overwrite any nudge JavaFX applied
                Platform.runLater(() -> {
                    stage.setX(savedX);
                    stage.setY(savedY);
                });
            }
        });
        // ──────────────────────────────────────────────────────────────

        setAnalysisRunning(false);
        updateStatus("Ready — open a log file to begin.");
        progressBar.setProgress(0.0);
    }

    @FXML
    private void onOpenFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Open Log File");
        chooser.getExtensionFilters().addAll(
            new FileChooser.ExtensionFilter("Log Files", "*.log", "*.txt", "*.gz", "*.out"),
            new FileChooser.ExtensionFilter("All Files", "*.*")
        );
        File selected = chooser.showOpenDialog(btnOpenFile.getScene().getWindow());
        if (selected != null) {
            selectedFilePath = selected.toPath();
            String sizeStr = FileUtils.formatBytes(selected.length());
            lblFileInfo.setText(selected.getName() + " (" + sizeStr + ")");
            btnStartAnalysis.setDisable(false);

            // Status bar update
            updateStatus("✔  File loaded: " + selected.getName() + "  (" + sizeStr + ")");
            setStatusDot("#3FB950"); // green dot

            // Show success toast notification
            showToast("✔  File loaded successfully: " + selected.getName() + "  (" + sizeStr + ")", "#238636");
        }
    }

    @FXML
    private void onStartAnalysis() {
        if (selectedFilePath == null) return;

        logEntries.clear();
        lastReport = null;
        resetStatsDisplay();

        setAnalysisRunning(true);
        updateStatus("Analysis started...");
        progressBar.setProgress(ProgressIndicator.INDETERMINATE_PROGRESS);

        String format = cmbLogFormat.getValue();
        CompletableFuture<StatisticsReport> future = analysisService.analyzeAsync(
                selectedFilePath,
                format,
                this::onProgressUpdate,
                this::onEntriesReceived,
                this::onSnapshotReceived
        );

        future.thenAccept(report -> Platform.runLater(() -> {
            lastReport = report;
            updateStatsDisplay(report);
            setAnalysisRunning(false);
            progressBar.setProgress(1.0);
            updateStatus("✔  Analysis complete — " + FormatUtils.formatCount(report.getTotalLines()) + " lines processed.");
            setStatusDot("#3FB950"); // green
            btnExport.setDisable(false);
            showToast("✔  Analysis complete! " + FormatUtils.formatCount(report.getTotalLines()) +
                      " lines  |  " + FormatUtils.formatCount(report.getErrorCount()) + " errors  |  " +
                      FormatUtils.formatCount(report.getWarnCount()) + " warnings", "#1F6FEB");
        })).exceptionally(ex -> {
            Platform.runLater(() -> {
                setAnalysisRunning(false);
                progressBar.setProgress(0.0);
                String errMsg = ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage();
                updateStatus("❌  Error: " + errMsg);
                setStatusDot("#EF5350"); // red
                showToast("❌  Analysis failed: " + errMsg, "#7D2124");
            });
            return null;
        });
    }

    @FXML
    private void onCancelAnalysis() {
        if (analysisService.isAnalysisRunning()) {
            // ── Active analysis: cancel it ──────────────────────────────
            analysisService.cancelAnalysis();
            updateStatus("⏹  Analysis cancelled.");
            setStatusDot("#FFB74D"); // amber
            btnCancelAnalysis.setOpacity(0.45);
            progressBar.setProgress(0.0);
            showToast("Analysis cancelled.", "#9E6A03");
        } else {
            // ── No active analysis: clear results / reset the view ──────
            logEntries.clear();
            lastReport   = null;
            selectedFilePath = null;
            resetStatsDisplay();
            lblFileInfo.setText("No file selected");
            btnStartAnalysis.setDisable(true);
            btnExport.setDisable(true);
            progressBar.setProgress(0.0);
            txtFilterKeyword.clear();
            updateStatus("View cleared — open a log file to begin.");
            setStatusDot("#3FB950");
            btnCancelAnalysis.setOpacity(0.45);
            showToast("Results cleared.", "#21262D");
        }
    }

    @FXML
    private void onExport() {
        if (lastReport == null) return;
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/ExportDialog.fxml"));
            Parent root = loader.load();
            ExportController controller = loader.getController();
            controller.initReport(lastReport);

            Stage stage = new Stage();
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.initOwner(btnExport.getScene().getWindow());
            stage.setTitle("Export Results");
            stage.setScene(new Scene(root));
            stage.showAndWait();
        } catch (IOException e) {
            log.error("Export failed", e);
        }
    }

    @FXML private void onExit() { Platform.exit(); }
    @FXML private void onMinimize() { ((Stage) btnMinimize.getScene().getWindow()).setIconified(true); }
    @FXML private void onMaximize() {
        Stage s = (Stage) btnMaximize.getScene().getWindow();
        s.setMaximized(!s.isMaximized());
    }
    @FXML private void onClose() { Platform.exit(); }

    @FXML private void onTitleBarPressed(MouseEvent e) {
        Stage s = (Stage) btnClose.getScene().getWindow();
        dragOffsetX = s.getX() - e.getScreenX();
        dragOffsetY = s.getY() - e.getScreenY();
    }

    @FXML private void onTitleBarDragged(MouseEvent e) {
        Stage s = (Stage) btnClose.getScene().getWindow();
        if (s.isMaximized()) s.setMaximized(false);
        s.setX(e.getScreenX() + dragOffsetX);
        s.setY(e.getScreenY() + dragOffsetY);
    }

    private void onEntriesReceived(List<LogEntry> entries) {
        Platform.runLater(() -> {
            if (logEntries.size() < Constants.UI.MAX_TABLE_ROWS) {
                logEntries.addAll(entries);
            }
        });
    }

    private void onProgressUpdate(double progress) {
        Platform.runLater(() -> progressBar.setProgress(progress));
    }

    private void onSnapshotReceived(PerformanceMonitor.PerformanceSnapshot snapshot) {
        Platform.runLater(() -> {
            lblTotalLines.setText(FormatUtils.formatCount(snapshot.linesProcessed()));
            lblThroughput.setText(snapshot.formattedThroughput());
            lblElapsedTime.setText(snapshot.formattedElapsed());
        });
    }

    private void setupTableColumns() {
        colLineNumber.setCellValueFactory(new PropertyValueFactory<>("lineNumber"));
        colTimestamp.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(FormatUtils.formatForDisplay(d.getValue().getTimestampRaw())));
        colLevel.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getLevel().getDisplayName()));
        colLogger.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getLoggerName().orElse("")));
        colMessage.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getMessage()));
        
        colLevel.setCellFactory(col -> new TableCell<LogEntry, String>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); }
                else { setText(item); setStyle("-fx-text-fill: " + getLevelColor(item) + "; -fx-font-weight: bold;"); }
            }
        });
    }

    private String getLevelColor(String level) {
        return switch (level.toUpperCase()) {
            case "ERROR", "FATAL" -> Constants.UI.COLOR_ERROR;
            case "WARN" -> Constants.UI.COLOR_WARNING;
            case "INFO" -> "#4DD0E1";
            default -> "#FFFFFF";
        };
    }

    private void setAnalysisRunning(boolean running) {
        btnStartAnalysis.setDisable(running || selectedFilePath == null);
        btnOpenFile.setDisable(running);
        // Cancel is ALWAYS enabled — never disabled, just dimmed when idle
        btnCancelAnalysis.setDisable(false);
        btnCancelAnalysis.setOpacity(running ? 1.0 : 0.45);
        // Format combo stays enabled always
        cmbLogFormat.setDisable(false);
        if (running) {
            setStatusDot("#58A6FF"); // blue = running
        } else if (selectedFilePath != null) {
            setStatusDot("#3FB950"); // green = ready
        } else {
            setStatusDot("#3FB950"); // default green
        }
    }

    private void updateStatus(String msg) { lblStatus.setText(msg); }

    private void setStatusDot(String color) {
        lblStatusDot.setStyle("-fx-text-fill: " + color + "; -fx-font-size: 10px;");
    }

    /**
     * Shows a slide-in / fade-out toast notification at the bottom of the window.
     *
     * @param message the message text
     * @param bgColor hex background color (e.g. "#238636" for green)
     */
    private void showToast(String message, String bgColor) {
        // Build toast label
        Label toast = new Label(message);
        toast.setStyle(
            "-fx-background-color: " + bgColor + ";" +
            "-fx-text-fill: #FFFFFF;" +
            "-fx-font-size: 13px;" +
            "-fx-font-weight: bold;" +
            "-fx-padding: 10 20 10 20;" +
            "-fx-background-radius: 8;" +
            "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.5), 12, 0, 0, 4);"
        );
        toast.setMaxWidth(600);
        toast.setWrapText(true);

        // Position at bottom-center using StackPane alignment
        StackPane.setAlignment(toast, Pos.BOTTOM_CENTER);
        StackPane.setMargin(toast, new Insets(0, 0, 60, 0));
        toast.setOpacity(0);

        // Add to root stack if available, otherwise skip
        if (rootStack == null) return;
        rootStack.getChildren().add(toast);

        // Fade in
        FadeTransition fadeIn = new FadeTransition(Duration.millis(250), toast);
        fadeIn.setFromValue(0); fadeIn.setToValue(1);

        // Hold for 2.5 seconds
        PauseTransition hold = new PauseTransition(Duration.millis(2500));

        // Fade out
        FadeTransition fadeOut = new FadeTransition(Duration.millis(400), toast);
        fadeOut.setFromValue(1); fadeOut.setToValue(0);
        fadeOut.setOnFinished(e -> rootStack.getChildren().remove(toast));

        fadeIn.setOnFinished(e -> hold.play());
        hold.setOnFinished(e -> fadeOut.play());
        fadeIn.play();
    }

    private void updateStatsDisplay(StatisticsReport report) {
        lblTotalLines.setText(FormatUtils.formatCount(report.getTotalLines()));
        lblErrorCount.setText(FormatUtils.formatCount(report.getErrorCount()));
        lblWarnCount.setText(FormatUtils.formatCount(report.getWarnCount()));
        lblThroughput.setText(FormatUtils.formatThroughputLines(report.getThroughputLinesPerSecond()));
        lblElapsedTime.setText(FileUtils.formatElapsedTime(report.getElapsedMs()));
        lblParseFailures.setText(FormatUtils.formatCount(report.getUnparseableLines()));
    }

    private void resetStatsDisplay() {
        lblTotalLines.setText("0"); lblErrorCount.setText("0"); lblWarnCount.setText("0");
        lblThroughput.setText("—"); lblElapsedTime.setText("—"); lblParseFailures.setText("0");
    }

    private void showAlert(Alert.AlertType type, String title, String content) {
        Alert a = new Alert(type); a.setTitle(title); a.setHeaderText(null); a.setContentText(content); a.showAndWait();
    }
    
    @FXML private void onAbout() { showAlert(Alert.AlertType.INFORMATION, "About", "LogCloud Studio v1.0"); }
}
