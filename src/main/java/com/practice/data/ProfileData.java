package com.practice.data;

public record ProfileData(
        String displayName,
        long registeredAt,
        int quizzesCompleted,
        int questionsAnswered,
        int correctAnswers
) {
}
