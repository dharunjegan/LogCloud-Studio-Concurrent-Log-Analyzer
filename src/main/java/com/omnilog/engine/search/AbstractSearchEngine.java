package com.omnilog.engine.search;

import com.omnilog.config.Constants;
import com.omnilog.engine.memory.ChunkReader;
import com.omnilog.engine.memory.MemoryMappedFileReader;
import com.omnilog.model.Chunk;
import com.omnilog.model.LogEntry;
import com.omnilog.model.SearchResult;
import com.omnilog.util.LoggerUtil;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ============================================================
 * FILE         : AbstractSearchEngine.java
 * PACKAGE      : com.omnilog.engine.search
 * LOCATION     : src/main/java/com/omnilog/engine/search/
 * LAYER        : Search Engine
 * AUTHOR       : Principal Java Architect
 * JAVA         : 21 (LTS)
 *
 * PURPOSE:
 *   Abstract base class providing the full file-scanning
 *   infrastructure for all SearchEngine implementations.
 *
 *   Concrete search engines (KeywordSearchEngine, RegexSearchEngine,
 *   etc.) extend this class and implement only the {@link #matches}
 *   method — the predicate that determines if a LogEntry matches
 *   the search query. The file scanning, chunk reading, line parsing,
 *   result building, and max-result enforcement are all handled here.
 *
 *   TEMPLATE METHOD PATTERN:
 *   This class defines the algorithm skeleton:
 *   1. Open the file → iterate chunks → decode lines → parse entries
 *   2. For each entry, call matches() [implemented by subclass]
 *   3. If matches() returns true, build a SearchResult and add to list
 *   4. Stop when maxResults is reached
 *   5. Return all results
 *
 *   Subclasses plug in Step 2 only — all other steps are inherited.
 *
 *   SEARCH PIPELINE (single-threaded, sequential):
 *     MemoryMappedFileReader → Chunk → ChunkReader → LineRecord
 *     → LogParser.parseLine() → matches() → SearchResult
 *
 *   WHY SEQUENTIAL SEARCH (not parallel)?
 *   Results must maintain file-order (sorted by lineNumber).
 *   Parallel chunk processing would require a merge-sort step.
 *   For the typical search result sizes (< 100,000), sequential
 *   scanning from the OS page cache is fast enough (~10–30 sec
 *   for 100 GB files, dominated by I/O, not CPU).
 *
 * THREAD SAFETY:
 *   Each call to search() is independent and uses its own
 *   MemoryMappedFileReader and ChunkReader. No shared state
 *   between concurrent search() calls.
 *   AtomicBoolean cancelled is instance-level — cancel()
 *   affects all concurrent calls to the same engine instance.
 *   For concurrent searches, use separate engine instances.
 * ============================================================
 */
public abstract class AbstractSearchEngine implements SearchEngine {

    private static final Logger log = LoggerUtil.getLogger(AbstractSearchEngine.class);

    /** Set to true to cancel the currently running search. */
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    // =========================================================
    // TEMPLATE METHOD PATTERN — MAIN search() IMPLEMENTATION
    // =========================================================

    /**
     * Scans the entire file, applies the {@link #matches} predicate
     * to each parsed LogEntry, and returns up to maxResults matching
     * SearchResult objects.
     *
     * <p>This method handles the entire file-scanning pipeline.
     * Subclasses must only implement {@link #matches(LogEntry, SearchContext)}.
     *
     * @param context the search parameters
     * @return ordered list of SearchResult objects (file order)
     * @throws IOException          if file reading fails
     * @throws InterruptedException if the thread is interrupted
     */
    @Override
    public List<SearchResult> search(SearchContext context)
            throws IOException, InterruptedException {

        cancelled.set(false);
        LoggerUtil.setPhase(LoggerUtil.PHASE_SEARCH);
        long searchStart = System.nanoTime();

        log.info("Starting {} for query '{}' in: {}",
                getSearchTypeName(), context.getQuery(),
                context.getFilePath().getFileName());

        List<SearchResult> results = new ArrayList<>(
                Math.min(1000, context.getMaxResults()));
        AtomicInteger resultRank = new AtomicInteger(1);

        // Open the file for this search pass
        try (MemoryMappedFileReader fileReader =
                     new MemoryMappedFileReader(context.getFilePath(), context.getConfig())) {
            fileReader.open();

            ChunkReader chunkReader = new ChunkReader(context.getCharset());

            // Iterate chunks until end-of-file or cancellation
            while (fileReader.hasMoreChunks() && !cancelled.get()
                    && results.size() < context.getMaxResults()) {

                Chunk chunk = fileReader.mapNextChunk();
                List<ChunkReader.LineRecord> lines = chunkReader.readLines(chunk);

                for (ChunkReader.LineRecord lineRecord : lines) {
                    if (cancelled.get()) break;
                    if (results.size() >= context.getMaxResults()) break;
                    if (lineRecord.isBlank()) continue;

                    // Parse line to structured LogEntry
                    LogEntry entry = context.getParser().parseLine(
                            lineRecord.lineContent(),
                            lineRecord.lineNumber(),
                            lineRecord.byteOffset());

                    if (entry == null) continue;

                    // Apply optional level filter
                    if (context.hasLevelFilter()
                            && !context.getLevelFilter().contains(entry.getLevel())) {
                        continue;
                    }

                    // Apply optional timestamp range filter
                    if (context.hasTimeFilter() && !isInTimeRange(entry, context)) {
                        continue;
                    }

                    // TEMPLATE METHOD CALL: does this entry match?
                    long matchStart = System.nanoTime();
                    boolean matched = matches(entry, context);
                    long matchNanos = System.nanoTime() - matchStart;

                    if (matched) {
                        String excerpt = buildExcerpt(lineRecord.lineContent(),
                                context.getQuery(), context.isCaseSensitive());

                        SearchResult result = new SearchResult.Builder()
                                .matchedEntry(entry)
                                .query(context.getQuery())
                                .searchType(getSearchType())
                                .matchExcerpt(excerpt)
                                .highlightRanges(findHighlightRanges(
                                        lineRecord.lineContent(), context))
                                .resultRank(resultRank.getAndIncrement())
                                .matchTimeNanos(matchNanos)
                                .build();

                        results.add(result);
                    }
                }
                // Release this chunk's buffer after processing
                // (handled by BufferManager inside MemoryMappedFileReader)
            }

        } // fileReader.close() called by try-with-resources

        long searchMs = (System.nanoTime() - searchStart) / 1_000_000L;
        log.info("{} complete: {} results found in {}ms ({})",
                getSearchTypeName(), results.size(), searchMs,
                cancelled.get() ? "cancelled" : "complete");
        LoggerUtil.cleanupMdc();

        return results;
    }

    // =========================================================
    // ABSTRACT METHOD — subclasses implement this ONLY
    // =========================================================

    /**
     * Returns true if the given log entry matches the search query
     * in this engine's specific way.
     *
     * <p><b>Contract:</b>
     * <ul>
     *   <li>Must be stateless — multiple threads may call this concurrently</li>
     *   <li>Must never throw — return false on any internal error</li>
     *   <li>Should be fast — this is the hot path of the search loop</li>
     * </ul>
     *
     * @param entry   the parsed log entry to test
     * @param context the search context containing the query and options
     * @return true if this entry matches the search
     */
    protected abstract boolean matches(LogEntry entry, SearchContext context);

    // =========================================================
    // CANCELLATION
    // =========================================================

    /**
     * Requests cancellation of the current search.
     * The search loop checks this flag after each line.
     */
    public void cancel() {
        cancelled.set(true);
        log.info("{} cancellation requested.", getSearchTypeName());
    }

    // =========================================================
    // HELPERS
    // =========================================================

    /**
     * Returns true if the log entry's timestamp falls within the
     * time range specified in the context.
     */
    private static boolean isInTimeRange(LogEntry entry, SearchContext context) {
        if (entry.getTimestamp() == null) return false;
        if (context.getStartTime() != null
                && entry.getTimestampRaw().isBefore(context.getStartTime())) return false;
        if (context.getEndTime() != null
                && entry.getTimestampRaw().isAfter(context.getEndTime())) return false;
        return true;
    }

    /**
     * Builds a match excerpt (short view of the matched line
     * centered around the first occurrence of the query).
     */
    private static String buildExcerpt(String rawLine, String query, boolean caseSensitive) {
        if (rawLine == null || rawLine.isBlank()) return "";
        if (rawLine.length() <= Constants.Search.EXCERPT_MAX_CHARS) return rawLine;

        // Find first occurrence of query in line
        String searchIn = caseSensitive ? rawLine : rawLine.toLowerCase();
        String searchFor = caseSensitive ? query : query.toLowerCase();
        int idx = searchIn.indexOf(searchFor);

        if (idx < 0) {
            // Query not found in raw line — return beginning of line
            return rawLine.substring(0, Constants.Search.EXCERPT_MAX_CHARS) + "…";
        }

        // Center the excerpt around the match
        int start = Math.max(0, idx - 50);
        int end   = Math.min(rawLine.length(), start + Constants.Search.EXCERPT_MAX_CHARS);
        String excerpt = rawLine.substring(start, end);
        if (start > 0) excerpt = "…" + excerpt;
        if (end < rawLine.length()) excerpt = excerpt + "…";
        return excerpt;
    }

    /**
     * Finds character ranges within the raw line where the query matches.
     * Returns a list of HighlightRange for the SearchResult.
     * Default: finds exact string occurrences. Override for regex highlighting.
     */
    protected List<SearchResult.HighlightRange> findHighlightRanges(
            String rawLine, SearchContext context) {
        if (rawLine == null || context.getQuery() == null) return List.of();

        List<SearchResult.HighlightRange> ranges = new ArrayList<>(4);
        String search = context.isCaseSensitive()
                ? rawLine : rawLine.toLowerCase();
        String query  = context.isCaseSensitive()
                ? context.getQuery() : context.getQuery().toLowerCase();
        int queryLen  = query.length();

        if (queryLen == 0) return List.of();

        int fromIndex = 0;
        while (fromIndex < search.length()) {
            int idx = search.indexOf(query, fromIndex);
            if (idx < 0) break;
            ranges.add(new SearchResult.HighlightRange(idx, idx + queryLen));
            fromIndex = idx + queryLen;
        }

        return ranges;
    }
}
