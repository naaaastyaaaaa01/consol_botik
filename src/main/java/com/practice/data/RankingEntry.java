package com.practice.data;

public record RankingEntry(
        String telegramId,
        String displayName,
        int correctAnswers
) {
}