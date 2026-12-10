
package com.practice.logic;

import com.practice.data.CasinoRankingEntry;
import com.practice.data.CasinoRepository;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class CasinoLogic {

    // ================= НАСТРОЙКИ =================

    // Стартовый банк и ежедневная подачка для банкрота
    private static final int START_CHIPS = 100;
    private static final int DAILY_FREE_CHIPS = 50;
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final QuestionProvider questionProvider;
    private final CasinoRepository repository;
    private final Random random = new Random();

    private final Map<String, CasinoSession> sessions = new HashMap<>();

    // Банк в памяти, когда базы данных нет (тесты)
    private final Map<String, Integer> memoryChips = new HashMap<>();
    private final Map<String, Long> memoryFreeAt = new HashMap<>();

    public CasinoLogic(
            QuestionProvider questionProvider,
            CasinoRepository repository
    ) {
        this.questionProvider = questionProvider;
        this.repository = repository;
    }

    // ================= ОБРАБОТКА ВВОДА =================

    public String processInput(String userId, String text) {

        if (text.equalsIgnoreCase("/casino")) {
            return handleCasinoCommand(userId);
        }

        if (text.equalsIgnoreCase("/casinorating")) {
            return getRatingMessage(userId);
        }

        CasinoSession session = sessions.get(userId);

        if (session == null) {
            return "🎰 Напиши /casino, чтобы войти в казино.";
        }

        // Выход доступен на любом этапе казино
        if (text.equalsIgnoreCase("/exit")
                || text.equalsIgnoreCase("exit")
                || text.equalsIgnoreCase("выйти")) {
            sessions.remove(userId);
            return "Ты вышел из казино.";
        }

        try {

            switch (session.getStage()) {

                case MENU:
                    return handleMenu(userId, session, text);

                case WAITING_STAKE:
                    return handleStake(userId, session, text);

                case WAITING_ANSWER:
                    return handleAnswer(userId, session, text);

                default:
                    session.setStage(CasinoSession.Stage.MENU);
                    return getMenuMessage(userId, session);
            }

        } catch (SQLException e) {
            return "Не удалось обратиться к базе данных казино: "
                    + e.getMessage();
        }
    }

    // Входим в казино или открываем меню
    private String handleCasinoCommand(String userId) {

        CasinoSession session = sessions.get(userId);

        // Ставка уже сделана — сначала нужно ответить
        if (session != null
                && session.getStage() == CasinoSession.Stage.WAITING_ANSWER) {
            return getQuestionCard(userId, session);
        }

        if (session == null) {
            session = new CasinoSession();
            sessions.put(userId, session);
        }

        session.setStage(CasinoSession.Stage.MENU);

        try {
            return getMenuMessage(userId, session);
        } catch (SQLException e) {
            return "Не удалось обратиться к базе данных казино: "
                    + e.getMessage();
        }
    }

    // Покидаем казино (например, по команде викторины)
    public void deactivate(String userId) {
        sessions.remove(userId);
    }

    // ================= МЕНЮ =================

    private String handleMenu(
            String userId,
            CasinoSession session,
            String text
    ) throws SQLException {

        if (text.equalsIgnoreCase("играть")) {
            return startRound(userId, session);
        }

        if (text.equalsIgnoreCase("банк")) {
            return getBankMessage(userId, session);
        }

        if (text.equalsIgnoreCase("правила")) {
            return getRulesMessage();
        }

        return "Выбери действие кнопкой ниже: "
                + "играть, банк, правила или выйти.";
    }

    // Начинаем новый раунд: выбираем случайный вопрос
    private String startRound(String userId, CasinoSession session)
            throws SQLException {

        int chips = getChips(userId);

        if (chips <= 0) {

            String bonus = tryDailyBonus(userId);

            if (bonus == null) {
                return "😞 Фишки кончились. Бесплатные "
                        + DAILY_FREE_CHIPS
                        + " фишек появятся через сутки.";
            }

            return bonus + "\n\n" + pickQuestion(userId, session);
        }

        return pickQuestion(userId, session);
    }

    // Выбираем вопрос и ждём ставку
    private String pickQuestion(String userId, CasinoSession session)
            throws SQLException {

        session.setQuestionIndex(
                random.nextInt(questionProvider.getTotalQuestions())
        );
        session.setStage(CasinoSession.Stage.WAITING_STAKE);

        return getStakePrompt(userId, session);
    }

    // ================= СТАВКИ =================

    private String handleStake(
            String userId,
            CasinoSession session,
            String text
    ) throws SQLException {

        int chips = getChips(userId);

        if (text.equalsIgnoreCase("пас")) {
            return "Пас. Новый вопрос:\n\n"
                    + pickQuestion(userId, session);
        }

        int stake;

        if (text.equalsIgnoreCase("ва-банк")) {
            stake = chips;
        } else {
            try {
                stake = Integer.parseInt(text);
            } catch (Exception e) {
                return "Ставка: 10 / 25 / 50 / 100 / ва-банк / пас.";
            }
        }

        if (stake <= 0) {
            return "Ставка: 10 / 25 / 50 / 100 / ва-банк / пас.";
        }

        if (stake > chips) {
            return "Не хватает фишек: в банке " + chips
                    + ", ставка " + stake + ".\n\n"
                    + getStakePrompt(userId, session);
        }

        setChips(userId, chips - stake);
        session.setStake(stake);
        session.setStage(CasinoSession.Stage.WAITING_ANSWER);

        return getQuestionCard(userId, session);
    }

    // ================= ОТВЕТЫ =================

    private String handleAnswer(
            String userId,
            CasinoSession session,
            String text
    ) throws SQLException {

        Question question = questionProvider.getQuestionByIndex(
                session.getQuestionIndex()
        );

        int answer;

        try {
            answer = Integer.parseInt(text);
        } catch (Exception e) {
            return "Выбери вариант ответа кнопкой ниже "
                    + "или введи номер: 1, 2, 3 или 4.";
        }

        if (answer < 1 || answer > question.getOptions().length) {
            return "Введи номер ответа от 1 до "
                    + question.getOptions().length + ".";
        }

        boolean won = question.isCorrect(answer);
        int stake = session.getStake();
        int chips = getChips(userId);
        int profit;

        StringBuilder result = new StringBuilder();

        if (won) {

            double coefficient = coefficientFor(question.getDifficulty())
                    * streakMultiplier(session.getStreak());

            int win = (int) Math.round(stake * coefficient);
            chips += win;
            setChips(userId, chips);
            session.incrementStreak();
            profit = win - stake;

            result.append("🎰 <b>ДЖЕКПОТ!</b>\n\n");
            result.append("Верно! +").append(win)
                    .append(" фишек (ставка ").append(stake)
                    .append(" × ").append(formatCoefficient(coefficient))
                    .append(")\n");
            result.append("🔥 Серия: ")
                    .append(session.getStreak()).append("\n");

        } else {

            session.resetStreak();
            profit = -stake;

            result.append("😞 <b>Ставка сгорела.</b>\n\n");
            result.append("Неверно. <b>Правильный ответ:</b> ")
                    .append(question.getCorrectOption()).append("\n");

            if (!question.getExplanation().isEmpty()) {
                result.append("<b>📖 Объяснение:</b> ")
                        .append(question.getExplanation()).append("\n");
            }

            result.append("Серия сброшена.\n");
        }

        recordBet(
                userId,
                session.getQuestionIndex(),
                stake,
                won,
                profit
        );

        result.append("\n💰 Твой банк: ").append(chips)
                .append(" фишек");

        session.setStage(CasinoSession.Stage.MENU);

        return result.toString();
    }

    // ================= КОЭФФИЦИЕНТЫ =================

    // Коэффициент выигрыша по сложности вопроса
    static double coefficientFor(Difficulty difficulty) {

        if (difficulty == Difficulty.HARD) {
            return 3;
        }

        if (difficulty == Difficulty.MEDIUM) {
            return 2;
        }

        return 1.5;
    }

    // Бонус за серию выигрышей
    private double streakMultiplier(int streakBeforeWin) {

        if (streakBeforeWin >= 5) {
            return 1.5;
        }

        if (streakBeforeWin >= 3) {
            return 1.2;
        }

        return 1.0;
    }

    private String formatCoefficient(double coefficient) {

        if (coefficient == Math.floor(coefficient)) {
            return String.valueOf((int) coefficient);
        }

        return String.valueOf(coefficient);
    }

    // ================= ТЕКСТЫ =================

    private String getMenuMessage(String userId, CasinoSession session)
            throws SQLException {

        StringBuilder sb = new StringBuilder();

        sb.append("🎰 <b>МАТЕМАТИЧЕСКОЕ КАЗИНО</b>\n\n");
        sb.append("💰 Твой банк: ").append(getChips(userId))
                .append(" фишек\n");
        sb.append("🔥 Серия: ").append(session.getStreak())
                .append("\n\n");
        sb.append("Сначала делаешь ставку, потом видишь вопрос.\n");
        sb.append("Чем сложнее вопрос, тем больше выигрыш.\n\n");
        sb.append("Выбери действие кнопкой ниже.");

        return sb.toString();
    }

    private String getBankMessage(String userId, CasinoSession session)
            throws SQLException {

        StringBuilder sb = new StringBuilder();

        sb.append("💰 <b>ТВОЙ БАНК</b>\n\n");
        sb.append(getChips(userId)).append(" фишек\n");
        sb.append("🔥 Серия: ").append(session.getStreak())
                .append("\n");

        if (getChips(userId) == 0) {
            sb.append("\nБанкрот! Раз в сутки можно получить ")
                    .append(DAILY_FREE_CHIPS)
                    .append(" фишек бесплатно — нажми «Играть».");
        }

        return sb.toString();
    }

    private String getRulesMessage() {

        return "📜 <b>ПРАВИЛА КАЗИНО</b>\n\n"
                + "Сначала делаешь ставку, потом видишь вопрос.\n"
                + "Выигрыш = ставка × коэффициент сложности:\n"
                + "🟢 Лёгкий — ×1.5\n"
                + "🟡 Средний — ×2\n"
                + "🔴 Сложный — ×3\n\n"
                + "3 выигрыша подряд — коэффициент ×1.2\n"
                + "5 выигрышей подряд — коэффициент ×1.5\n\n"
                + "Банкрот? Раз в сутки даём "
                + DAILY_FREE_CHIPS + " фишек.\n"
                + "Казино-ответы не влияют на титулы "
                + "и обычный рейтинг.";
    }

    private String getStakePrompt(String userId, CasinoSession session)
            throws SQLException {

        Question question = questionProvider.getQuestionByIndex(
                session.getQuestionIndex()
        );

        StringBuilder sb = new StringBuilder();

        sb.append("🎲 <b>ДЕЛАЙ СТАВКУ</b>\n\n");
        sb.append("<b>📚 Тема:</b> ")
                .append(question.getTopic().getTitle()).append("\n");
        sb.append("<b>🎯 Сложность:</b> ")
                .append(question.getDifficulty().getTitle()).append("\n");
        sb.append("<b>💰 Коэффициент:</b> ×")
                .append(formatCoefficient(
                        coefficientFor(question.getDifficulty())))
                .append("\n\n");
        sb.append("Твой банк: ").append(getChips(userId))
                .append(" фишек\n\n");
        sb.append("Ставка: 10 / 25 / 50 / 100 / ва-банк / пас.");

        return sb.toString();
    }

    private String getQuestionCard(String userId, CasinoSession session) {

        Question question = questionProvider.getQuestionByIndex(
                session.getQuestionIndex()
        );

        StringBuilder sb = new StringBuilder();

        sb.append("🎰 <b>КАРТОЧКА КАЗИНО</b> — ставка ")
                .append(session.getStake()).append("\n");
        sb.append("━━━━━━━━━━━━━━━━━━━\n\n");
        sb.append("<b>📚 Тема:</b> ")
                .append(question.getTopic().getTitle()).append("\n");
        sb.append("<b>🎯 Сложность:</b> ")
                .append(question.getDifficulty().getTitle())
                .append("\n\n");
        sb.append("<b>❓ Вопрос:</b>\n\n");
        sb.append(question.getText()).append("\n\n");
        sb.append("👇 Выбери ответ кнопкой ниже.\n");
        sb.append("Ваш ответ: ");

        return sb.toString();
    }

    // ================= РЕЙТИНГ КАЗИНО =================

    private String getRatingMessage(String userId) {

        if (repository == null) {
            return "Рейтинг казино недоступен: "
                    + "нет подключения к базе данных.";
        }

        try {
            List<CasinoRankingEntry> ranking = repository.getRanking();
            int place = repository.getUserPlace(userId);

            StringBuilder sb = new StringBuilder();

            sb.append("🎰 <b>РЕЙТИНГ КАЗИНО</b>\n");
            sb.append("Богатейшие игроки казино\n\n");

            if (ranking.isEmpty()) {

                sb.append("Пока рейтинг пуст.\n");
                sb.append("Сыграй первый раунд!");

            } else {

                for (int i = 0; i < ranking.size(); i++) {

                    CasinoRankingEntry entry = ranking.get(i);

                    String medal;

                    switch (i) {
                        case 0 -> medal = "🥇";
                        case 1 -> medal = "🥈";
                        case 2 -> medal = "🥉";
                        default -> medal = (i + 1) + ".";
                    }

                    String name = entry.displayName();

                    if (name == null || name.isBlank()) {
                        name = "Игрок";
                    }

                    sb.append(medal)
                            .append(" <b>")
                            .append(name)
                            .append("</b> — ")
                            .append(entry.chips())
                            .append("\n");
                }
            }

            sb.append("\n");
            sb.append("━━━━━━━━━━━━━━━━━━━\n\n");
            sb.append("👤 <b>ТВОЙ БАНК</b>\n");

            if (place == -1) {

                sb.append("Ты пока не играл в казино. ")
                        .append("/casino — вперёд!");

            } else {

                sb.append("Место: <b>№").append(place)
                        .append("</b>\n");
                sb.append("Фишек: <b>").append(getChips(userId))
                        .append("</b>\n\n");

                if (place == 1) {
                    sb.append("👑 Ты самый богатый игрок казино!");
                } else if (place <= 3) {
                    sb.append("✨ Ты в тройке богачей!");
                } else {
                    sb.append("Продолжай играть и поднимайся выше!");
                }
            }

            return sb.toString();

        } catch (SQLException e) {

            return "Не удалось загрузить рейтинг казино: "
                    + e.getMessage();
        }
    }

    // ================= БАНК =================

    private int getChips(String userId) throws SQLException {

        if (repository == null) {
            return memoryChips.getOrDefault(userId, START_CHIPS);
        }

        return repository.getWallet(userId).chips();
    }

    private void setChips(String userId, int chips)
            throws SQLException {

        if (repository == null) {
            memoryChips.put(userId, chips);
            return;
        }

        repository.updateWallet(
                userId,
                chips,
                getLastFreeChips(userId)
        );
    }

    private long getLastFreeChips(String userId) throws SQLException {

        if (repository == null) {
            return memoryFreeAt.getOrDefault(userId, 0L);
        }

        return repository.getWallet(userId).lastFreeChips();
    }

    private void setLastFreeChips(String userId, long time)
            throws SQLException {

        if (repository == null) {
            memoryFreeAt.put(userId, time);
            return;
        }

        repository.updateWallet(userId, getChips(userId), time);
    }

    // Ежедневная подачка для банкрота
    private String tryDailyBonus(String userId) throws SQLException {

        long now = System.currentTimeMillis();

        if (now - getLastFreeChips(userId) < DAY_MS) {
            return null;
        }

        setChips(userId, getChips(userId) + DAILY_FREE_CHIPS);
        setLastFreeChips(userId, now);

        return "🎁 Банкрот? Держи " + DAILY_FREE_CHIPS
                + " фишек бесплатно!";
    }

    private void recordBet(
            String userId,
            int questionIndex,
            int stake,
            boolean won,
            int profit
    ) throws SQLException {

        if (repository == null) {
            return;
        }

        repository.recordBet(
                userId,
                questionIndex,
                stake,
                won,
                profit
        );
    }

    // ================= СОСТОЯНИЕ ДЛЯ UI =================

    public boolean isActive(String userId) {
        return sessions.containsKey(userId);
    }

    public CasinoSession.Stage getStage(String userId) {

        CasinoSession session = sessions.get(userId);

        return session == null ? null : session.getStage();
    }

    public String[] getOptions(String userId) {

        CasinoSession session = sessions.get(userId);

        if (session == null
                || session.getStage() != CasinoSession.Stage.WAITING_ANSWER) {
            return new String[0];
        }

        Question question = questionProvider.getQuestionByIndex(
                session.getQuestionIndex()
        );

        return question.getOptions().clone();
    }

    public int getCurrentQuestionIndex(String userId) {

        CasinoSession session = sessions.get(userId);

        return session == null ? -1 : session.getQuestionIndex();
    }
}
