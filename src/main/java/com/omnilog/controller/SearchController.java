package com.omnilog.controller;

import com.omnilog.engine.search.SearchContext;
import com.omnilog.engine.search.SearchEngine;
import com.omnilog.engine.search.KeywordSearchEngine;
import com.omnilog.engine.search.RegexSearchEngine;
import com.omnilog.model.SearchResult;
import com.omnilog.util.FormatUtils;
import com.omnilog.util.LoggerUtil;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import org.slf4j.Logger;

import java.net.URL;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;

/**
 * ============================================================
 * FILE         : SearchController.java
 * PACKAGE      : com.omnilog.controller
 * LOCATION     : src/main/java/com/omnilog/controller/
 * LAYER        : Controller Layer (MVC)
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   JavaFX Controller for the dedicated Search/Filter panel.
 *   Manages the search input form, search type selection
 *   (Keyword vs Regex), and displays the {@link SearchResult} list.
 *
 *   Ties into the {@link SearchEngine} implementations via the
 *   {@link SearchContext}.
 *
 * THREAD SAFETY:
 *   Runs async searches via CompletableFuture. UI updates
 *   are dispatched back to the JavaFX Application Thread.
 * ============================================================
 */
public class SearchController implements Initializable {

    private static final Logger log = LoggerUtil.getLogger(SearchController.class);

    // =========================================================
    // FXML INJECTED NODES
    // =========================================================

    @FXML private TextField txtSearchQuery;
    @FXML private ComboBox<String> cmbSearchType;
    @FXML private CheckBox chkCaseSensitive;
    @FXML private Button btnSearch;
    @FXML private Button btnCancel;
    @FXML private Label lblSearchStatus;
    @FXML private ProgressBar searchProgressBar;

    @FXML private TableView<SearchResult> resultsTable;
    @FXML private TableColumn<SearchResult, Integer> colRank;
    @FXML private TableColumn<SearchResult, Long>    colLine;
    @FXML private TableColumn<SearchResult, String>  colMatchExcerpt;

    // =========================================================
    // STATE
    // =========================================================

    private final ObservableList<SearchResult> searchResults =
            FXCollections.observableArrayList();

    private SearchEngine activeEngine;

    // In a real integration, the SearchContext base (file, config, parser)
    // would be passed in from the DashboardController or AnalysisService.
    // For this implementation, we assume it's provided via an init() method.
    private SearchContext baseContext;

    // =========================================================
    // INITIALIZATION
    // =========================================================

    @Override
    public void initialize(URL url, ResourceBundle resources) {
        // Setup Table
        colRank.setCellValueFactory(new PropertyValueFactory<>("resultRank"));
        colLine.setCellValueFactory(data ->
                new javafx.beans.property.SimpleObjectProperty<>(
                        data.getValue().getMatchedEntry().getLineNumber()));
        colMatchExcerpt.setCellValueFactory(new PropertyValueFactory<>("matchExcerpt"));
        resultsTable.setItems(searchResults);

        // Setup Combo
        cmbSearchType.setItems(FXCollections.observableArrayList(
                "Keyword Search", "Regex Search"
        ));
        cmbSearchType.getSelectionModel().select(0);

        setSearchRunning(false);
        lblSearchStatus.setText("Ready.");
    }

    /**
     * Initializes the controller with the context of the currently open file.
     * Called by DashboardController when opening the Search panel.
     */
    public void initContext(SearchContext baseContext) {
        this.baseContext = baseContext;
    }

    // =========================================================
    // ACTIONS
    // =========================================================

    @FXML
    private void onSearch() {
        if (baseContext == null) {
            showAlert("No file loaded. Please analyze a file first.");
            return;
        }

        String query = txtSearchQuery.getText();
        if (query == null || query.isBlank()) {
            showAlert("Please enter a search query.");
            return;
        }

        // 1. Select Engine
        String type = cmbSearchType.getValue();
        activeEngine = "Regex Search".equals(type) ?
                new RegexSearchEngine() : new KeywordSearchEngine();

        // 2. Validate Query
        Optional<String> error = activeEngine.validateQuery(query);
        if (error.isPresent()) {
            showAlert("Invalid query: " + error.get());
            return;
        }

        // 3. Build Context
        SearchContext context = new SearchContext.Builder()
                .filePath(baseContext.getFilePath())
                .charset(baseContext.getCharset())
                .parser(baseContext.getParser())
                .config(baseContext.getConfig())
                .query(query)
                .caseSensitive(chkCaseSensitive.isSelected())
                // .levelFilter() and .timeFilter() could be added here from UI
                .build();

        // 4. Start Search
        searchResults.clear();
        setSearchRunning(true);
        lblSearchStatus.setText("Searching...");
        searchProgressBar.setProgress(ProgressIndicator.INDETERMINATE_PROGRESS);

        long startMs = System.currentTimeMillis();

        CompletableFuture<Integer> future = activeEngine.searchAsync(context, result -> {
            Platform.runLater(() -> searchResults.add(result));
        });

        future.thenAcceptAsync(count -> {
            Platform.runLater(() -> {
                setSearchRunning(false);
                searchProgressBar.setProgress(1.0);
                long elapsed = System.currentTimeMillis() - startMs;
                lblSearchStatus.setText(String.format("Found %s results in %d ms.",
                        FormatUtils.formatCount(count), elapsed));
            });
        }).exceptionally(ex -> {
            Platform.runLater(() -> {
                setSearchRunning(false);
                searchProgressBar.setProgress(0.0);
                lblSearchStatus.setText("Search failed.");
                log.error("Search error", ex);
                showAlert("Search failed: " + ex.getMessage());
            });
            return null;
        });
    }

    @FXML
    private void onCancel() {
        if (activeEngine != null) {
            // Note: AbstractSearchEngine needs a public cancel() method.
            // We added it in Phase 8.
            if (activeEngine instanceof com.omnilog.engine.search.AbstractSearchEngine abs) {
                abs.cancel();
            }
            lblSearchStatus.setText("Cancellation requested...");
            btnCancel.setDisable(true);
        }
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private void setSearchRunning(boolean running) {
        btnSearch.setDisable(running);
        btnCancel.setDisable(!running);
        txtSearchQuery.setDisable(running);
        cmbSearchType.setDisable(running);
        chkCaseSensitive.setDisable(running);
    }

    private void showAlert(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Search Warning");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
