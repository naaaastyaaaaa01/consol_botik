
package com.practice.data;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class StatisticsRepository {

    private final DatabaseManager database;

    public StatisticsRepository(DatabaseManager database) {
        this.database = database;
    }

    // Получаем профиль пользователя
    public DatabaseManager.ProfileData getProfile(String telegramId)
            throws SQLException {

        String sql = """
                SELECT
                    u.display_name,
                    u.registered_at,
                    COALESCE(COUNT(q.id), 0) AS quizzes_completed,
                    COALESCE(SUM(q.questions_count), 0) AS questions_answered,
                    COALESCE(SUM(q.correct_count), 0) AS correct_answers
                FROM users u
                LEFT JOIN quiz_attempts q
                    ON u.telegram_id = q.telegram_id
                WHERE u.telegram_id = ?
                GROUP BY u.telegram_id, u.display_name, u.registered_at
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return new DatabaseManager.ProfileData(
                            result.getString("display_name"),
                            result.getLong("registered_at"),
                            result.getInt("quizzes_completed"),
                            result.getInt("questions_answered"),
                            result.getInt("correct_answers")
                    );
                }
            }
        }

        return null;
    }

    // Получаем топ-10 пользователей
    public List<RankingEntry> getRanking() throws SQLException {

        List<RankingEntry> ranking = new ArrayList<>();

        String sql = """
                SELECT
                    u.telegram_id,
                    COALESCE(NULLIF(u.display_name, ''), 'Игрок')
                        AS display_name,
                    SUM(q.correct_count) AS total_correct
                FROM users u
                JOIN quiz_attempts q
                    ON u.telegram_id = q.telegram_id
                GROUP BY u.telegram_id, u.display_name
                ORDER BY
                    total_correct DESC,
                    COUNT(q.id) DESC,
                    display_name ASC
                LIMIT 10
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                ranking.add(new RankingEntry(
                        result.getString("telegram_id"),
                        result.getString("display_name"),
                        result.getInt("total_correct")
                ));
            }
        }

        return ranking;
    }

    // Получаем место пользователя в рейтинге
    public DatabaseManager.UserRanking getUserRanking(String telegramId)
            throws SQLException {

        String sql = """
                WITH player_totals AS (
                    SELECT
                        u.telegram_id,
                        COALESCE(NULLIF(u.display_name, ''), 'Игрок')
                            AS display_name,
                        SUM(q.correct_count) AS total_correct,
                        COUNT(q.id) AS quizzes_completed
                    FROM users u
                    JOIN quiz_attempts q
                        ON u.telegram_id = q.telegram_id
                    GROUP BY u.telegram_id, u.display_name
                ),
                ranked_players AS (
                    SELECT
                        telegram_id,
                        display_name,
                        total_correct,
                        RANK() OVER (
                            ORDER BY
                            total_correct DESC,
                            quizzes_completed DESC
                            ) AS player_rank
                    FROM player_totals
                )
                SELECT
                    player_rank,
                    display_name,
                    total_correct
                FROM ranked_players
                WHERE telegram_id = ?
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return new DatabaseManager.UserRanking(
                            result.getInt("player_rank"),
                            result.getString("display_name"),
                            result.getInt("total_correct")
                    );
                }
            }
        }

        return null;
    }
}
