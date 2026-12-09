
package com.practice.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class ProfileLoader {

    private static final String RESOURCE_NAME = "profile.md";

    private final String profile;

    public ProfileLoader() {

        String fromClasspath = loadFromClasspath();

        if (fromClasspath == null) {
            fromClasspath = readFromFile(Paths.get(RESOURCE_NAME));
        }

        this.profile = fromClasspath;

        System.out.println("Профиль преподавателя загружен: "
                + profile.length() + " символов");
    }

    // Ищем profile.md в classpath (запуск из jar или IDEA)
    private String loadFromClasspath() {

        try (InputStream in = ProfileLoader.class
                .getClassLoader()
                .getResourceAsStream(RESOURCE_NAME)) {

            if (in == null) {
                System.out.println(RESOURCE_NAME + " не найден в classpath");
                return null;
            }

            return new String(in.readAllBytes(), StandardCharsets.UTF_8);

        } catch (IOException e) {
            System.out.println("Не удалось прочитать " + RESOURCE_NAME
                    + " из classpath: " + e.getMessage());
            return null;
        }
    }

    // Читаем profile.md из рабочего каталога
    static String readFromFile(Path path) {

        if (!Files.isRegularFile(path)) {
            throw new IllegalStateException(
                    "Файл профиля не найден: " + path.toAbsolutePath()
                            + ". Положите profile.md в src/main/resources/");
        }

        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Не удалось прочитать профиль: " + path.toAbsolutePath(),
                    e);
        }
    }

    // Полный текст профиля — системный промпт для нейросети
    public String getProfile() {
        return profile;
    }
}
