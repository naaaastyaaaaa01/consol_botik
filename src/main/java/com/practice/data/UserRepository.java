
package com.practice.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class UserRepository {

    private static final long THREE_DAYS =
            3L * 24 * 60 * 60 * 1000;

    private final DatabaseManager database;

    public UserRepository(DatabaseManager database) {
        this.database = database;
    }

    // Сохраняем активность пользователя
    public int recordActivity(String telegramId, String chatId)
            throws SQLException {
        return recordActivity(telegramId, chatId, null);
    }

    // Сохраняем активность и имя пользователя
    public int recordActivity(
            String telegramId,
            String chatId,
            String displayName
    ) throws SQLException {

        String sql = """
                INSERT INTO users
                (telegram_id, chat_id, last_activity,
                 last_reminder, display_name, registered_at)
                VALUES (?, ?, ?, NULL, ?, ?)
                ON CONFLICT (telegram_id) DO UPDATE SET
                    chat_id = EXCLUDED.chat_id,
                    last_activity = EXCLUDED.last_activity,
                    last_reminder = NULL,
                    display_name = COALESCE(
                        EXCLUDED.display_name,
                        users.display_name
                    )
                """;

        long now = System.currentTimeMillis();

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setString(2, chatId);
            statement.setLong(3, now);
            statement.setString(4, displayName);
            statement.setLong(5, now);

            return statement.executeUpdate();
        }
    }

    // Получаем пользователей, которым пора отправить напоминание
    public List<UserForReminder> getUsersDueForReminder()
            throws SQLException {

        List<UserForReminder> users = new ArrayList<>();

        String sql = """
                SELECT telegram_id, chat_id
                FROM users
                WHERE last_activity <= ?
                AND (
                    last_reminder IS NULL
                    OR last_reminder <= ?
                )
                """;

        long now = System.currentTimeMillis();

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, now - THREE_DAYS);
            statement.setLong(2, now - THREE_DAYS);

            try (ResultSet result = statement.executeQuery()) {

                while (result.next()) {
                    users.add(new UserForReminder(
                            result.getString("telegram_id"),
                            result.getString("chat_id")
                    ));
                }
            }
        }

        return users;
    }

    // Сохраняем время отправки напоминания
    public int markReminderSent(String telegramId)
            throws SQLException {

        String sql = """
                UPDATE users
                SET last_reminder = ?
                WHERE telegram_id = ?
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setLong(1, System.currentTimeMillis());
            statement.setString(2, telegramId);

            return statement.executeUpdate();
        }
    }
}
