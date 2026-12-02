
package com.practice.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class QuizAttemptRepository {

    private final DatabaseManager database;

    public QuizAttemptRepository(DatabaseManager database) {
        this.database = database;
    }

    // Сохраняем результат завершённой викторины
    public int recordQuizAttempt(
            String telegramId,
            int questionsCount,
            int correctCount
    ) throws SQLException {

        String sql = """
                INSERT INTO quiz_attempts
                (telegram_id, completed_at, questions_count, correct_count)
                VALUES (?, ?, ?, ?)
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setLong(2, System.currentTimeMillis());
            statement.setInt(3, questionsCount);
            statement.setInt(4, correctCount);

            return statement.executeUpdate();
        }
    }
}
