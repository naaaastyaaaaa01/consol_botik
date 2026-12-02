
package com.practice.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class AdminRepository {

    private final DatabaseManager database;

    public AdminRepository(DatabaseManager database) {
        this.database = database;
    }

    // Добавляем администратора или обновляем его имя
    public int addAdmin(String telegramId, String name)
            throws SQLException {

        String sql = """
                INSERT INTO admins (telegram_id, name)
                VALUES (?, ?)
                ON CONFLICT (telegram_id) DO UPDATE SET
                    name = EXCLUDED.name
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setString(2, name);

            return statement.executeUpdate();
        }
    }

    // Проверяем, является ли пользователь администратором
    public boolean isAdmin(String telegramId)
            throws SQLException {

        String sql = """
                SELECT 1
                FROM admins
                WHERE telegram_id = ?
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);

            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }
}
