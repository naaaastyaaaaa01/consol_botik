
package com.practice.logic;

import com.practice.data.DatabaseManager;
import com.practice.data.RankingEntry;

import java.sql.SQLException;
import java.util.List;

public class UserStatisticsService {

    private final DatabaseManager database;

    public UserStatisticsService(DatabaseManager database) {
        this.database = database;
    }

    // Получаем статистику пользователя
    public ProfileStatistics getProfile(String userId)
            throws SQLException {

        DatabaseManager.ProfileData profile =
                database.getProfile(userId);

        if (profile == null) {
            return null;
        }

        int correctAnswers = profile.correctAnswers();
        int questionsAnswered = profile.questionsAnswered();

        double accuracy = questionsAnswered == 0
                ? 0.0
                : correctAnswers * 100.0 / questionsAnswered;

        Title currentTitle =
                Title.forCorrectAnswers(correctAnswers);

        int nextThreshold =
                Title.getNextThreshold(correctAnswers);

        String nextTitle =
                Title.getNextTitle(correctAnswers);

        double progress;

        if (nextThreshold == -1) {
            progress = 1.0;
        } else {
            progress =
                    (correctAnswers - currentTitle.getThreshold())
                            / (double) (nextThreshold
                            - currentTitle.getThreshold());
        }

        return new ProfileStatistics(
                profile,
                accuracy,
                currentTitle,
                nextThreshold,
                nextTitle,
                progress
        );
    }

    // Получаем общий рейтинг и место пользователя
    public RatingStatistics getRating(String userId)
            throws SQLException {

        List<RankingEntry> ranking =
                database.getRanking();

        DatabaseManager.UserRanking userRanking =
                database.getUserRanking(userId);

        return new RatingStatistics(
                ranking,
                userRanking
        );
    }

    // Сохраняем завершённую викторину и проверяем новое звание
    public String recordCompletedQuiz(
            String userId,
            int questionsCount,
            int correctCount
    ) throws SQLException {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        if (questionsCount <= 0
                || correctCount < 0
                || correctCount > questionsCount) {
            return null;
        }

        DatabaseManager.ProfileData before =
                database.getProfile(userId);

        int oldCorrectAnswers = before == null
                ? 0
                : before.correctAnswers();

        String oldTitle =
                Title.forCorrectAnswers(oldCorrectAnswers)
                        .getDisplayName();

        database.recordQuizAttempt(
                userId,
                questionsCount,
                correctCount
        );

        DatabaseManager.ProfileData after =
                database.getProfile(userId);

        if (after == null) {
            return null;
        }

        String newTitle =
                Title.forCorrectAnswers(after.correctAnswers())
                        .getDisplayName();

        if (!oldTitle.equals(newTitle)) {
            return newTitle;
        }

        return null;
    }

    // Результат получения профиля
    public record ProfileStatistics(
            DatabaseManager.ProfileData profile,
            double accuracy,
            Title currentTitle,
            int nextThreshold,
            String nextTitle,
            double progress
    ) {
    }

    // Результат получения рейтинга
    public record RatingStatistics(
            List<RankingEntry> ranking,
            DatabaseManager.UserRanking userRanking
    ) {
    }
}
