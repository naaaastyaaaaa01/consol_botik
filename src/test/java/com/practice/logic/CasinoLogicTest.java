
package com.practice.logic;

import com.practice.data.InMemoryQuestionProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CasinoLogicTest {

    // Создаём казино без базы данных (банк хранится в памяти)
    private CasinoLogic createCasino() {
        return new CasinoLogic(new InMemoryQuestionProvider(), null);
    }

    // Входим в казино и начинаем раунд
    private CasinoLogic startRound(String user, CasinoLogic casino) {
        casino.processInput(user, "/casino");
        casino.processInput(user, "играть");
        return casino;
    }

    // 1. Вход в казино показывает стартовый банк
    @Test
    void casinoStartsWithHundredChips() {
        CasinoLogic casino = createCasino();

        String result = casino.processInput("user1", "/casino");

        assertTrue(result.contains("МАТЕМАТИЧЕСКОЕ КАЗИНО"));
        assertTrue(result.contains("100 фишек"));
        assertTrue(casino.isActive("user1"));
    }

    // 2. Играть показывает тему и коэффициент
    @Test
    void playShowsStakePrompt() {
        CasinoLogic casino = createCasino();
        casino.processInput("user1", "/casino");

        String result = casino.processInput("user1", "играть");

        assertTrue(result.contains("ДЕЛАЙ СТАВКУ"));
        assertTrue(result.contains("Тема"));
        assertTrue(result.contains("Коэффициент"));
    }

    // 3. После ставки показывается карточка вопроса
    @Test
    void stakeShowsQuestionCard() {
        InMemoryQuestionProvider provider = new InMemoryQuestionProvider();
        CasinoLogic casino = new CasinoLogic(provider, null);
        startRound("user1", casino);

        casino.processInput("user1", "10");

        Question question = provider.getQuestionByIndex(
                casino.getCurrentQuestionIndex("user1")
        );

        String card = casino.processInput("user1", "/casino");

        assertTrue(card.contains("КАРТОЧКА КАЗИНО"));
        assertTrue(card.contains(question.getText()));
        assertEquals(
                CasinoSession.Stage.WAITING_ANSWER,
                casino.getStage("user1")
        );
    }

    // 4. Неверный ответ сжигает ставку
    @Test
    void wrongAnswerLosesStake() {
        InMemoryQuestionProvider provider = new InMemoryQuestionProvider();
        CasinoLogic casino = new CasinoLogic(provider, null);
        startRound("user1", casino);
        casino.processInput("user1", "10");

        Question question = provider.getQuestionByIndex(
                casino.getCurrentQuestionIndex("user1")
        );

        int wrong = question.getCorrectOption() == 1 ? 2 : 1;

        String result = casino.processInput(
                "user1",
                String.valueOf(wrong)
        );

        assertTrue(result.contains("сгорела"));
        assertTrue(result.contains("90 фишек"));
        assertTrue(result.contains("Серия сброшена"));
    }

    // 5. Верный ответ приносит выигрыш с коэффициентом
    @Test
    void correctAnswerWinsStake() {
        InMemoryQuestionProvider provider = new InMemoryQuestionProvider();
        CasinoLogic casino = new CasinoLogic(provider, null);
        startRound("user1", casino);
        casino.processInput("user1", "10");

        Question question = provider.getQuestionByIndex(
                casino.getCurrentQuestionIndex("user1")
        );

        double coefficient =
                CasinoLogic.coefficientFor(question.getDifficulty());

        int win = (int) Math.round(10 * coefficient);
        int expectedBank = 100 - 10 + win;

        String result = casino.processInput(
                "user1",
                String.valueOf(question.getCorrectOption())
        );

        assertTrue(result.contains("ДЖЕКПОТ"));
        assertTrue(result.contains(expectedBank + " фишек"));
    }

    // 6. Нельзя поставить больше, чем есть в банке
    @Test
    void cannotStakeMoreThanBank() {
        CasinoLogic casino = createCasino();
        startRound("user1", casino);

        String result = casino.processInput("user1", "200");

        assertTrue(result.contains("Не хватает фишек"));
        assertEquals(
                CasinoSession.Stage.WAITING_STAKE,
                casino.getStage("user1")
        );
    }

    // 7. Пас оставляет банк и снова ждёт ставку
    @Test
    void passKeepsBankAndStage() {
        CasinoLogic casino = createCasino();
        startRound("user1", casino);

        String result = casino.processInput("user1", "пас");

        assertTrue(result.contains("Пас"));
        assertTrue(result.contains("ДЕЛАЙ СТАВКУ"));
        assertEquals(
                CasinoSession.Stage.WAITING_STAKE,
                casino.getStage("user1")
        );
    }

    // 8. Банкрот получает ежедневную подачку
    @Test
    void bankruptGetsDailyChips() {
        InMemoryQuestionProvider provider = new InMemoryQuestionProvider();
        CasinoLogic casino = new CasinoLogic(provider, null);
        startRound("user1", casino);
        casino.processInput("user1", "ва-банк");

        Question question = provider.getQuestionByIndex(
                casino.getCurrentQuestionIndex("user1")
        );

        int wrong = question.getCorrectOption() == 1 ? 2 : 1;
        casino.processInput("user1", String.valueOf(wrong));

        String result = casino.processInput("user1", "играть");

        assertTrue(result.contains("🎁"));
        assertTrue(result.contains("50 фишек"));
    }

    // 9. Выход из казино закрывает режим
    @Test
    void exitLeavesCasino() {
        CasinoLogic casino = createCasino();
        casino.processInput("user1", "/casino");

        String result = casino.processInput("user1", "выйти");

        assertTrue(result.contains("вышел из казино"));
        assertFalse(casino.isActive("user1"));
    }

    // 10. Рейтинг без базы данных недоступен
    @Test
    void ratingWithoutDatabaseIsUnavailable() {
        CasinoLogic casino = createCasino();

        String result = casino.processInput("user1", "/casinorating");

        assertTrue(result.contains("недоступен"));
    }
}
