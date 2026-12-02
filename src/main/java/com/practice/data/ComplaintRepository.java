
package com.practice.data;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class ComplaintRepository {

    private final DatabaseManager database;

    public ComplaintRepository(DatabaseManager database) {
        this.database = database;
    }

    // Добавляем жалобу и возвращаем её ID
    public int addComplaint(
            String telegramId,
            int questionIndex,
            String questionText,
            String comment
    ) throws SQLException {

        String sql = """
                INSERT INTO complaints
                (telegram_id, question_index, question_text,
                 comment, created_at, status)
                VALUES (?, ?, ?, ?, ?, 'NEW')
                RETURNING id
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setInt(2, questionIndex);
            statement.setString(3, questionText);
            statement.setString(4, comment);
            statement.setLong(5, System.currentTimeMillis());

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return result.getInt("id");
                }
            }
        }

        throw new SQLException("Не удалось получить ID созданной жалобы");
    }

    // Получаем нерассмотренные жалобы
    public List<Complaint> getNewComplaints()
            throws SQLException {

        List<Complaint> complaints = new ArrayList<>();

        String sql = """
                SELECT *
                FROM complaints
                WHERE status = 'NEW'
                ORDER BY created_at
                """;

        try (Connection connection = database.connect();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(sql)) {

            while (result.next()) {
                complaints.add(new Complaint(
                        result.getInt("id"),
                        result.getString("telegram_id"),
                        result.getInt("question_index"),
                        result.getString("question_text"),
                        result.getString("comment"),
                        result.getLong("created_at")
                ));
            }
        }

        return complaints;
    }

    // Отмечаем жалобу как рассмотренную
    public int markComplaintReviewed(int complaintId)
            throws SQLException {

        String sql = """
                UPDATE complaints
                SET status = 'REVIEWED'
                WHERE id = ?
                AND status = 'NEW'
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setInt(1, complaintId);

            return statement.executeUpdate();
        }
    }
}
