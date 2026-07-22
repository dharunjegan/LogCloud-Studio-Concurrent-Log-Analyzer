package com.omnilog.engine.memory;

import com.omnilog.model.Chunk;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================
 * FILE         : ChunkReaderTest.java
 * PACKAGE      : com.omnilog.engine.memory
 * AUTHOR       : Principal Java Architect
 *
 * PURPOSE:
 *   Unit tests for ChunkReader.
 *   Validates that ByteBuffers are correctly split into LineRecords,
 *   that trailing partial lines are safely ignored (handled by overlap),
 *   and that empty buffers are handled gracefully.
 * ============================================================
 */
public class ChunkReaderTest {

    @Test
    void testReadLinesWithCompleteLines() {
        String data = "Line 1\nLine 2\nLine 3\n";
        ByteBuffer buffer = ByteBuffer.wrap(data.getBytes(StandardCharsets.UTF_8));
        // Chunk(int chunkIndex, long fileOffset, ByteBuffer data, boolean lastChunk)
        Chunk chunk = new Chunk(1, 0L, buffer, false);

        ChunkReader reader = new ChunkReader(StandardCharsets.UTF_8);
        List<ChunkReader.LineRecord> lines = reader.readLines(chunk);

        assertEquals(3, lines.size(), "Should parse exactly 3 lines");
        assertEquals("Line 1", lines.get(0).lineContent().trim());
        assertEquals(1, lines.get(0).lineNumber());
        assertEquals("Line 2", lines.get(1).lineContent().trim());
        assertEquals(2, lines.get(1).lineNumber());
        assertEquals("Line 3", lines.get(2).lineContent().trim());
        assertEquals(3, lines.get(2).lineNumber());
    }

    @Test
    void testReadLinesWithTrailingPartialLine() {
        // "Line 3" has no trailing newline, so it's a partial line that
        // should be dropped (it will be picked up by the overlap buffer
        // in the next chunk).
        String data = "Line 1\nLine 2\nLine 3";
        ByteBuffer buffer = ByteBuffer.wrap(data.getBytes(StandardCharsets.UTF_8));
        Chunk chunk = new Chunk(1, 0L, buffer, false);

        ChunkReader reader = new ChunkReader(StandardCharsets.UTF_8);
        List<ChunkReader.LineRecord> lines = reader.readLines(chunk);

        assertEquals(2, lines.size(), "Should parse exactly 2 complete lines, dropping the trailing partial line");
        assertEquals("Line 1", lines.get(0).lineContent().trim());
        assertEquals("Line 2", lines.get(1).lineContent().trim());
    }

    @Test
    void testReadLinesWithEmptyBuffer() {
        ByteBuffer buffer = ByteBuffer.allocate(0);
        Chunk chunk = new Chunk(0, 0L, buffer, true);

        ChunkReader reader = new ChunkReader(StandardCharsets.UTF_8);
        List<ChunkReader.LineRecord> lines = reader.readLines(chunk);

        assertTrue(lines.isEmpty(), "Empty buffer should result in empty line list");
    }

    @Test
    void testReadLinesHandlesCarriageReturns() {
        String data = "Line 1\r\nLine 2\r\n";
        ByteBuffer buffer = ByteBuffer.wrap(data.getBytes(StandardCharsets.UTF_8));
        Chunk chunk = new Chunk(1, 0L, buffer, true);

        ChunkReader reader = new ChunkReader(StandardCharsets.UTF_8);
        List<ChunkReader.LineRecord> lines = reader.readLines(chunk);

        assertEquals(2, lines.size());
        assertEquals("Line 1", lines.get(0).lineContent().trim());
        assertEquals("Line 2", lines.get(1).lineContent().trim());
    }
}
