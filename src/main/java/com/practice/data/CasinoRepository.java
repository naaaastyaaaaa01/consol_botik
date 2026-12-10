
package com.practice.data;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class CasinoRepository {

    private static final int START_CHIPS = 100;

    private final DatabaseManager database;

    public CasinoRepository(DatabaseManager database) {
        this.database = database;
    }

    // Банк игрока (счёт создаётся при первом обращении)
    public CasinoWallet getWallet(String telegramId)
            throws SQLException {

        String sql = """
                SELECT chips, last_free_chips
                FROM casino_wallets
                WHERE telegram_id = ?
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);

            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return new CasinoWallet(
                            result.getInt("chips"),
                            result.getLong("last_free_chips")
                    );
                }
            }
        }

        createWallet(telegramId);

        return new CasinoWallet(START_CHIPS, 0L);
    }

    // Создаём счёт со стартовым банком
    private void createWallet(String telegramId)
            throws SQLException {

        String sql = """
                INSERT INTO casino_wallets
                (telegram_id, chips, last_free_chips)
                VALUES (?, ?, 0)
                ON CONFLICT (telegram_id) DO NOTHING
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setInt(2, START_CHIPS);

            statement.executeUpdate();
        }
    }

    // Сохраняем банк и время последней бесплатной подачки
    public void updateWallet(
            String telegramId,
            int chips,
            long lastFreeChips
    ) throws SQLException {

        String sql = """
                INSERT INTO casino_wallets
                (telegram_id, chips, last_free_chips)
                VALUES (?, ?, ?)
                ON CONFLICT (telegram_id) DO UPDATE SET
                    chips = EXCLUDED.chips,
                    last_free_chips = EXCLUDED.last_free_chips
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setInt(2, chips);
            statement.setLong(3, lastFreeChips);

            statement.executeUpdate();
        }
    }

    // Сохраняем завершённую ставку
    public int recordBet(
            String telegramId,
            int questionIndex,
            int stake,
            boolean won,
            int profit
    ) throws SQLException {

        String sql = """
                INSERT INTO casino_bets
                (telegram_id, question_index, stake,
                 won, profit, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, telegramId);
            statement.setInt(2, questionIndex);
            statement.setInt(3, stake);
            statement.setBoolean(4, won);
            statement.setInt(5, profit);
            statement.setLong(6, System.currentTimeMillis());

            return statement.executeUpdate();
        }
    }

    // Топ-10 игроков казино
    public List<CasinoRankingEntry> getRanking()
            throws SQLException {

        List<CasinoRankingEntry> ranking = new ArrayList<>();

        String sql = """
                SELECT
                    w.telegram_id,
                    COALESCE(NULLIF(u.display_name, ''), 'Игрок')
                        AS display_name,
                    w.chips
                FROM casino_wallets w
                LEFT JOIN users u
                    ON w.telegram_id = u.telegram_id
                ORDER BY w.chips DESC, w.telegram_id ASC
                LIMIT 10
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {

            while (result.next()) {
                ranking.add(new CasinoRankingEntry(
                        result.getString("telegram_id"),
                        result.getString("display_name"),
                        result.getInt("chips")
                ));
            }
        }

        return ranking;
    }

    // Место игрока в рейтинге казино (-1, если счёта ещё нет)
    public int getUserPlace(String telegramId)
            throws SQLException {

        String walletSql = """
                SELECT chips
                FROM casino_wallets
                WHERE telegram_id = ?
                """;

        int chips;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(walletSql)) {

            statement.setString(1, telegramId);

            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return -1;
                }
                chips = result.getInt("chips");
            }
        }

        String placeSql = """
                SELECT COUNT(*) + 1
                FROM casino_wallets
                WHERE chips > ?
                """;

        try (Connection connection = database.connect();
             PreparedStatement statement =
                     connection.prepareStatement(placeSql)) {

            statement.setInt(1, chips);

            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getInt(1);
            }
        }
    }
}
