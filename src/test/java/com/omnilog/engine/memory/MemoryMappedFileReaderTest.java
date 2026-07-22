package com.omnilog.engine.memory;

import com.omnilog.config.AppConfig;
import com.omnilog.config.ConfigManager;
import com.omnilog.model.Chunk;
import com.omnilog.model.FileMetadata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ============================================================
 * FILE         : MemoryMappedFileReaderTest.java
 * PACKAGE      : com.omnilog.engine.memory
 * AUTHOR       : Principal Java Architect
 *
 * PURPOSE:
 *   Unit tests for MemoryMappedFileReader.
 *   Validates file opening, chunk mapping, file metadata reading,
 *   and proper buffer resource cleanup.
 * ============================================================
 */
public class MemoryMappedFileReaderTest {

    private AppConfig config;

    @BeforeEach
    void setUp() {
        config = ConfigManager.getInstance().getConfig();
    }

    @Test
    void testOpenAndReadMetadata(@TempDir Path tempDir) throws IOException {
        Path testFile = tempDir.resolve("test.log");
        Files.writeString(testFile, "Line 1\nLine 2\nLine 3\n");

        try (MemoryMappedFileReader reader = new MemoryMappedFileReader(testFile, config)) {
            reader.open();

            FileMetadata metadata = reader.getFileMetadata();
            assertNotNull(metadata, "Metadata should not be null");
            assertEquals(testFile, metadata.getFilePath());
            assertTrue(metadata.getFileSizeBytes() > 0);
            assertEquals(1, metadata.getTotalChunks(), "Small file should map to 1 chunk");
        }
    }

    @Test
    void testMapNextChunk(@TempDir Path tempDir) throws IOException {
        Path testFile = tempDir.resolve("chunk_test.log");
        Files.writeString(testFile, "1234567890"); // 10 bytes

        try (MemoryMappedFileReader reader = new MemoryMappedFileReader(testFile, config)) {
            reader.open();

            assertTrue(reader.hasMoreChunks(), "Should have initial chunk");

            Chunk chunk = reader.mapNextChunk();
            assertNotNull(chunk, "Mapped chunk should not be null");
            assertFalse(chunk.isPoisonPill(), "Should not be poison pill");
            // Use getData() instead of buffer(), getFileOffset() instead of startByteOffset()
            assertEquals(10, chunk.getData().limit(), "Chunk limit should match file size");
            assertEquals(0, chunk.getFileOffset(), "Initial chunk offset should be 0");

            assertFalse(reader.hasMoreChunks(), "Should have no more chunks");

            // Buffer cleanup is handled automatically by MemoryMappedFileReader's AutoCloseable
            // No manual release needed in tests — reader.close() (via try-with-resources) handles it.
        }
    }

    @Test
    void testMapNextChunkOnEmptyFile(@TempDir Path tempDir) throws IOException {
        Path testFile = tempDir.resolve("empty.log");
        Files.createFile(testFile);

        try (MemoryMappedFileReader reader = new MemoryMappedFileReader(testFile, config)) {
            reader.open();

            assertFalse(reader.hasMoreChunks(), "Empty file should have no chunks");
            assertNull(reader.mapNextChunk(), "mapNextChunk should return null for empty file");
            assertEquals(0, reader.getFileMetadata().getTotalChunks());
        }
    }
}
