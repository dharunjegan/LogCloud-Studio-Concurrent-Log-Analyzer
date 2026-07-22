package com.omnilog.engine.search;

import com.omnilog.model.SearchResult;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * ============================================================
 * FILE         : SearchEngine.java
 * PACKAGE      : com.omnilog.engine.search
 * LOCATION     : src/main/java/com/omnilog/engine/search/
 * LAYER        : Search Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Strategy interface for all log search implementations.
 *
 *   SEARCH TYPES IMPLEMENTED:
 *   - KeywordSearchEngine  → simple substring match (case-optional)
 *   - RegexSearchEngine    → full regex pattern matching
 *   - TimestampSearchEngine → date/time range filtering
 *   - ModuleSearchEngine   → logger name / module filter
 *   - IpSearchEngine       → IP address pattern matching
 *
 *   HOW SEARCH WORKS AT THE ENGINE LEVEL:
 *   Unlike the main analysis pipeline (which is streaming and cannot
 *   easily be made two-pass), search requires re-reading the file.
 *   This is intentional:
 *     1. The file is already in the OS page cache after analysis
 *     2. Second reads are near-zero cost (served from page cache)
 *     3. Search operates on the file, not on an in-memory list
 *        (which would fail for 100 GB files with 100M entries)
 *
 *   SEARCH PIPELINE:
 *     MemoryMappedFileReader → [64MB chunks] → ChunkReader
 *     → lines → LogParser → LogEntry → SearchEngine.matches()
 *     → SearchResult collected → returned to SearchPanel
 *
 *   CONCURRENCY:
 *   Search can be parallelized across chunks using the same
 *   Producer-Consumer framework as analysis. SearchOrchestrator
 *   handles this. Each SearchEngine implementation must be
 *   STATELESS (or use only thread-local state) to be shared.
 *
 * DESIGN PATTERN:
 *   Strategy — one interface, multiple implementations.
 *   SearchPanel depends on SearchEngine, not on RegexSearchEngine.
 *
 * SOLID PRINCIPLES:
 *   Interface Segregation — minimal interface (2 required methods).
 *   Liskov Substitution — any implementor can replace any other.
 *   Open/Closed — new search types added without changing SearchPanel.
 *
 * THREAD SAFETY:
 *   All implementations MUST be stateless and thread-safe.
 *   The same SearchEngine instance may be called from multiple
 *   parallel search threads simultaneously.
 * ============================================================
 */
public interface SearchEngine {

    /**
     * Performs the search and returns all matching results as a list.
     *
     * <p>This is the blocking search method. For large files, this may
     * take significant time. Use {@link #searchAsync} for non-blocking
     * operation with streaming results.
     *
     * @param context the search context (file path, parser, config, query)
     * @return ordered list of SearchResult objects (may be empty)
     * @throws IOException          if file reading fails
     * @throws InterruptedException if the search thread is interrupted
     */
    List<SearchResult> search(SearchContext context)
            throws IOException, InterruptedException;

    /**
     * Returns the display name of this search type.
     * Shown in the SearchPanel type indicator.
     *
     * @return display name (e.g., "Keyword Search", "Regex Search")
     */
    String getSearchTypeName();

    /**
     * Returns the {@link SearchResult.SearchType} enum value
     * corresponding to this engine's type.
     * Used when constructing SearchResult objects.
     *
     * @return the search type enum constant
     */
    SearchResult.SearchType getSearchType();

    /**
     * Validates the search query before executing.
     * Returns an error message if the query is invalid, or empty Optional.
     *
     * <p>Default implementation: accepts any non-blank query.
     *
     * @param query the query to validate
     * @return Optional error message, or empty if valid
     */
    default java.util.Optional<String> validateQuery(String query) {
        if (query == null || query.isBlank()) {
            return java.util.Optional.of("Search query must not be empty.");
        }
        return java.util.Optional.empty();
    }

    /**
     * Performs an async search with streaming result delivery.
     *
     * <p>The resultConsumer is called each time a new SearchResult is found,
     * allowing the UI to display results incrementally without waiting
     * for the full search to complete.
     *
     * <p>The returned CompletableFuture completes when all results
     * have been found (or the max result count is reached).
     *
     * <p>Default implementation: wraps the synchronous search() call.
     * Override for a true streaming implementation.
     *
     * @param context        the search context
     * @param resultConsumer callback invoked with each result as it is found
     * @return CompletableFuture completing with the total result count
     */
    default java.util.concurrent.CompletableFuture<Integer> searchAsync(
            SearchContext context,
            Consumer<SearchResult> resultConsumer) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                List<SearchResult> results = search(context);
                results.forEach(resultConsumer);
                return results.size();
            } catch (IOException | InterruptedException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }
}
