package com.practice.logic;

public class CasinoSession {

    public enum Stage {
        MENU,           // выбор действия в казино
        WAITING_STAKE,  // ждём ставку
        WAITING_ANSWER  // ждём ответ на вопрос
    }

    private Stage stage = Stage.MENU;

    // индекс вопроса в QuestionProvider
    private int questionIndex;

    private int stake;
    private int streak;

    public Stage getStage() {
        return stage;
    }

    public void setStage(Stage stage) {
        this.stage = stage;
    }

    public int getQuestionIndex() {
        return questionIndex;
    }

    public void setQuestionIndex(int questionIndex) {
        this.questionIndex = questionIndex;
    }

    public int getStake() {
        return stake;
    }

    public void setStake(int stake) {
        this.stake = stake;
    }

    public int getStreak() {
        return streak;
    }

    public void incrementStreak() {
        streak++;
    }

    public void resetStreak() {
        streak = 0;
    }
}
