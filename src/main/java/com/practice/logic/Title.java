
package com.practice.logic;

public enum Title {

    BEGINNER(0, "🌱 Новичок"),
    EXPERT(20, "📚 Знаток"),
    RESEARCHER(50, "🎓 Исследователь"),
    ERUDITE(100, "🥇 Эрудит"),
    MASTER(200, "🏅 Мастер знаний"),
    GENIUS(500, "👑 Гений математики");

    private final int threshold;
    private final String displayName;

    Title(int threshold, String displayName) {
        this.threshold = threshold;
        this.displayName = displayName;
    }

    public int getThreshold() {
        return threshold;
    }

    public String getDisplayName() {
        return displayName;
    }

    // Определяем текущий титул
    public static Title forCorrectAnswers(int correctAnswers) {

        Title current = BEGINNER;

        for (Title title : values()) {
            if (correctAnswers >= title.threshold) {
                current = title;
            }
        }

        return current;
    }

    // Получаем порог следующего титула
    public static int getNextThreshold(int correctAnswers) {

        for (Title title : values()) {
            if (correctAnswers < title.threshold) {
                return title.threshold;
            }
        }

        return -1;
    }

    // Получаем название следующего титула
    public static String getNextTitle(int correctAnswers) {

        for (Title title : values()) {
            if (correctAnswers < title.threshold) {
                return title.displayName;
            }
        }

        return null;
    }
}
