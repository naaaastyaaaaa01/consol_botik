
package com.practice.data;

import java.sql.*;
import java.util.List;

public class DatabaseManager {
    private final ComplaintRepository complaintRepository;
    private final AdminRepository adminRepository;
    private final QuizAttemptRepository quizAttemptRepository;
    private final StatisticsRepository statisticsRepository;
    private final UserRepository userRepository;
    private static final String DATABASE_URL =
            System.getenv().getOrDefault(
                    "DB_URL",
                    "jdbc:postgresql://localhost:5432/quiz_bot_db"
            );

    private static final String DATABASE_USER =
            System.getenv().getOrDefault("DB_USER", "postgres");

    private static final String DATABASE_PASSWORD =
            System.getenv("DB_PASSWORD");



    public DatabaseManager() throws SQLException {
        createTables();

        this.complaintRepository = new ComplaintRepository(this);
        this.adminRepository = new AdminRepository(this);
        this.quizAttemptRepository = new QuizAttemptRepository(this);
        this.statisticsRepository = new StatisticsRepository(this);
        this.userRepository = new UserRepository(this);
    }

    Connection connect() throws SQLException {
        if (DATABASE_PASSWORD == null || DATABASE_PASSWORD.isBlank()) {
            throw new SQLException(
                    "Не задана переменная окружения DB_PASSWORD"
            );
        }

        return DriverManager.getConnection(
                DATABASE_URL,
                DATABASE_USER,
                DATABASE_PASSWORD
        );
    }

    // Создаём и обновляем таблицы
    private void createTables() throws SQLException {

        String usersTable = """
                CREATE TABLE IF NOT EXISTS users (
                    telegram_id TEXT PRIMARY KEY,
                    chat_id TEXT NOT NULL,
                    last_activity BIGINT NOT NULL,
                    last_reminder BIGINT,
                    display_name TEXT,
                    username TEXT,
                    registered_at BIGINT
                )
                """;

        String complaintsTable = """
                CREATE TABLE IF NOT EXISTS complaints (
                    id BIGSERIAL PRIMARY KEY,
                    telegram_id TEXT NOT NULL,
                    question_index INTEGER,
                    question_text TEXT NOT NULL,
                    comment TEXT,
                    created_at BIGINT NOT NULL,
                    status TEXT NOT NULL DEFAULT 'NEW'
                )
                """;

        String adminsTable = """
                CREATE TABLE IF NOT EXISTS admins (
                    telegram_id TEXT PRIMARY KEY,
                    name TEXT
                )
                """;

        String quizAttemptsTable = """
                CREATE TABLE IF NOT EXISTS quiz_attempts (
                    id BIGSERIAL PRIMARY KEY,
                    telegram_id TEXT NOT NULL,
                    completed_at BIGINT NOT NULL,
                    questions_count INTEGER NOT NULL,
                    correct_count INTEGER NOT NULL
                )
                """;

        String casinoWalletsTable = """
                CREATE TABLE IF NOT EXISTS casino_wallets (
                    telegram_id TEXT PRIMARY KEY,
                    chips INTEGER NOT NULL,
                    last_free_chips BIGINT
                )
                """;

        String casinoBetsTable = """
                CREATE TABLE IF NOT EXISTS casino_bets (
                    id BIGSERIAL PRIMARY KEY,
                    telegram_id TEXT NOT NULL,
                    question_index INTEGER,
                    stake INTEGER NOT NULL,
                    won BOOLEAN NOT NULL,
                    profit INTEGER NOT NULL,
                    created_at BIGINT NOT NULL
                )
                """;

        try (Connection connection = connect();
             Statement statement = connection.createStatement()) {

            statement.execute(usersTable);
            statement.execute(complaintsTable);
            statement.execute(adminsTable);
            statement.execute(quizAttemptsTable);
            statement.execute(casinoWalletsTable);
            statement.execute(casinoBetsTable);

            // Ник пользователя для существующих баз данных
            statement.execute("""
                    ALTER TABLE users
                    ADD COLUMN IF NOT EXISTS username TEXT
                    """);
        }
    }

    // Сохраняем активность пользователя
    public int recordActivity(
            String telegramId,
            String chatId,
            String displayName
    ) throws SQLException {
        return userRepository.recordActivity(
                telegramId,
                chatId,
                displayName
        );
    }

    // Сохраняем активность с ником пользователя
    public int recordActivity(
            String telegramId,
            String chatId,
            String displayName,
            String username
    ) throws SQLException {
        return userRepository.recordActivity(
                telegramId,
                chatId,
                displayName,
                username
        );
    }

    // Находим telegram_id игрока по нику (@username)
    public String findTelegramIdByUsername(String username)
            throws SQLException {
        return userRepository.findTelegramIdByUsername(username);
    }

    // Сохраняем завершённую викторину
    public int recordQuizAttempt(
            String telegramId,
            int questionsCount,
            int correctCount
    ) throws SQLException {

        return quizAttemptRepository.recordQuizAttempt(
                telegramId,
                questionsCount,
                correctCount
        );
    }

    // Получаем профиль пользователя
    public ProfileData getProfile(String telegramId)
            throws SQLException {
        return statisticsRepository.getProfile(telegramId);
    }

    // Получаем топ-10 пользователей рейтинга
    public List<RankingEntry> getRanking()
            throws SQLException {
        return statisticsRepository.getRanking();
    }

    // Получаем место конкретного пользователя в рейтинге
    public UserRanking getUserRanking(String telegramId)
            throws SQLException {
        return statisticsRepository.getUserRanking(telegramId);
    }

    // Получаем пользователей, которым пора отправить напоминание
    public List<UserForReminder> getUsersDueForReminder()
            throws SQLException {
        return userRepository.getUsersDueForReminder();
    }

    // Сохраняем время отправки напоминания
    public int markReminderSent(String telegramId)
            throws SQLException {
        return userRepository.markReminderSent(telegramId);
    }

    public int addComplaint(
            String telegramId,
            int questionIndex,
            String questionText,
            String comment
    ) throws SQLException {
        return complaintRepository.addComplaint(
                telegramId,
                questionIndex,
                questionText,
                comment
        );
    }

    public List<Complaint> getNewComplaints()
            throws SQLException {
        return complaintRepository.getNewComplaints();
    }

    public int markComplaintReviewed(int complaintId)
            throws SQLException {
        return complaintRepository.markComplaintReviewed(complaintId);
    }

    // Добавляем администратора
    public void addAdmin(String telegramId, String name)
            throws SQLException {
        adminRepository.addAdmin(telegramId, name);
    }

    // Проверяем, является ли пользователь администратором
    public boolean isAdmin(String telegramId)
            throws SQLException {
        return adminRepository.isAdmin(telegramId);
    }
}
