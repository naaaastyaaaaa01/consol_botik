

package com.practice.ai;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProfileLoaderTest {

    @TempDir
    Path tempDir;

    // 1. Файл читается в UTF-8
    @Test
    void readsUtf8File() throws IOException {
        Path file = tempDir.resolve("profile.md");
        Files.writeString(
                file,
                "Ты преподаватель математики",
                StandardCharsets.UTF_8
        );

        assertEquals(
                "Ты преподаватель математики",
                ProfileLoader.readFromFile(file)
        );
    }

    // 2. Отсутствующий файл даёт понятную ошибку
    @Test
    void missingFileThrowsClearError() {
        Path missing = tempDir.resolve("no-such-file.md");

        IllegalStateException e = assertThrows(
                IllegalStateException.class,
                () -> ProfileLoader.readFromFile(missing)
        );

        assertTrue(e.getMessage().contains("не найден"));
    }
}
