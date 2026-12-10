
package com.practice.logic;

import com.practice.data.CasinoRepository;
import com.practice.data.ProfileData;
import com.practice.data.RankingEntry;
import com.practice.data.UserRanking;

import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DialogLogic {

    private final QuestionProvider questionProvider;
    private UserStatisticsService statisticsService;
    private CasinoLogic casinoLogic;
    private final Map<String, UserSession> sessions = new HashMap<>();

    public DialogLogic(QuestionProvider questionProvider) {
        this.questionProvider = questionProvider;
    }

    // Подключаем сервис статистики (профиль и рейтинг)
    public void setStatisticsService(UserStatisticsService statisticsService) {
        this.statisticsService = statisticsService;
    }

    // Подключаем режим казино (нужна база данных)
    public void setCasinoRepository(CasinoRepository casinoRepository) {
        if (casinoRepository != null) {
            this.casinoLogic =
                    new CasinoLogic(questionProvider, casinoRepository);
        }
    }

    public String processInput(String userId, String input) {

        String text = input == null ? "" : input.trim();

        // Команды викторины внутри казино возвращают к викторине
        if (casinoLogic != null
                && casinoLogic.isActive(userId)
                && isQuizCommand(text)) {
            casinoLogic.deactivate(userId);
        }

        // Режим казино перехватывает ввод раньше викторины
        if (casinoLogic != null
                && !isQuizCommand(text)
                && (casinoLogic.isActive(userId)
                    || text.equalsIgnoreCase("/casino")
                    || text.equalsIgnoreCase("/casinorating"))) {
            return handleCasinoInput(userId, text);
        }

        if (text.equalsIgnoreCase("/casino")
                || text.equalsIgnoreCase("/casinorating")) {
            return "Казино недоступно: "
                    + "нет подключения к базе данных.";
        }

        UserSession session = sessions.computeIfAbsent(
                userId,
                id -> new UserSession()
        );

        if (text.equalsIgnoreCase("/start")) {
            session.setStage(UserSession.Stage.CHOOSE_TOPIC);
            return getTopicMenu();
        }

        if (text.equalsIgnoreCase("/help")) {
            return getHelpMessage();
        }

        if (text.equalsIgnoreCase("/restart")) {
            session.setStage(UserSession.Stage.CHOOSE_TOPIC);
            return getTopicMenu();
        }

        if (text.equalsIgnoreCase("/review")) {
            return startReview(session);
        }

        if (text.equalsIgnoreCase("/profile")) {
            return getProfileMessage(userId);
        }

        if (text.equalsIgnoreCase("/rating")) {
            return getRatingMessage(userId);
        }

        if (text.equalsIgnoreCase("/exit")
                || text.equalsIgnoreCase("exit")) {
            session.setStage(UserSession.Stage.FINISHED);
            return "Ты завершил викторину. До встречи!\n\n"
                    + getFinishedHint(session);
        }

        switch (session.getStage()) {

            case START:
                session.setStage(UserSession.Stage.CHOOSE_TOPIC);
                return getTopicMenu();

            case CHOOSE_TOPIC:
                return handleTopicChoice(session, text);

            case CHOOSE_DIFFICULTY:
                return handleDifficultyChoice(session, text);

            case ANSWERING:
                return handleAnswering(session, text);

            default:
                return "Викторина завершена.\n"
                        + getFinishedHint(session);
        }
    }

    // ================= СОСТОЯНИЕ ДЛЯ TELEGRAM =================

    public boolean isChoosingTopic(String userId) {
        UserSession session = sessions.get(userId);

        return session != null
                && session.getStage() == UserSession.Stage.CHOOSE_TOPIC;
    }

    public boolean isChoosingDifficulty(String userId) {
        UserSession session = sessions.get(userId);

        return session != null
                && session.getStage() == UserSession.Stage.CHOOSE_DIFFICULTY;
    }

    public String[] getCurrentOptions(String userId) {

        UserSession session = sessions.get(userId);

        if (session == null || !isAwaitingAnswer(userId)) {
            return new String[0];
        }

        Question question = questionProvider.getQuestionByIndex(
                session.getCurrentProviderIndex()
        );

        return question.getOptions().clone();
    }

    // Текст текущей карточки вопроса
    // (для кнопки «Вернуться к вопросу» после помощи)
    public String getCurrentQuestionMessage(String userId) {

        UserSession session = sessions.get(userId);

        if (session == null || !isAwaitingAnswer(userId)) {
            return null;
        }

        return formatCurrent(session);
    }

    // ================= ДАННЫЕ ЗАВЕРШЁННОГО РАУНДА =================

    public boolean isReviewMode(String userId) {
        UserSession session = sessions.get(userId);
        return session != null && session.isReviewMode();
    }

    public int getRoundQuestionCount(String userId) {
        UserSession session = sessions.get(userId);
        return session == null ? 0 : session.getQueue().size();
    }

    public int getRoundCorrectCount(String userId) {
        UserSession session = sessions.get(userId);
        return session == null ? 0 : session.getCorrectCount();
    }

    // ================= ВЫБОР ТЕМЫ И СЛОЖНОСТИ =================

    private String getTopicMenu() {

        StringBuilder sb = new StringBuilder();
        sb.append("Выбери тему:\n");
        sb.append("0. Все темы\n");

        Topic[] topics = Topic.values();

        for (int i = 0; i < topics.length; i++) {
            sb.append(i + 1).append(". ")
                    .append(topics[i].getTitle()).append("\n");
        }

        sb.append("\nНомер темы: ");
        return sb.toString();
    }

    private String getDifficultyMenu() {

        StringBuilder sb = new StringBuilder();
        sb.append("Выбери сложность:\n");
        sb.append("0. Любая\n");

        Difficulty[] levels = Difficulty.values();

        for (int i = 0; i < levels.length; i++) {
            sb.append(i + 1).append(". ")
                    .append(levels[i].getTitle()).append("\n");
        }

        sb.append("\nНомер сложности: ");
        return sb.toString();
    }

    private String handleTopicChoice(UserSession session, String text) {

        Topic[] topics = Topic.values();
        int choice = parseNumber(text);

        if (choice < 0 || choice > topics.length) {
            return "Пожалуйста, введи номер темы от 0 до "
                    + topics.length + ".";
        }

        session.setTopic(choice == 0 ? null : topics[choice - 1]);
        session.setStage(UserSession.Stage.CHOOSE_DIFFICULTY);

        return getDifficultyMenu();
    }

    private String handleDifficultyChoice(UserSession session, String text) {

        Difficulty[] levels = Difficulty.values();
        int choice = parseNumber(text);

        if (choice < 0 || choice > levels.length) {
            return "Пожалуйста, введи номер сложности от 0 до "
                    + levels.length + ".";
        }

        session.setDifficulty(choice == 0 ? null : levels[choice - 1]);

        List<Integer> queue = selectQuestions(
                session.getTopic(),
                session.getDifficulty()
        );

        if (queue.isEmpty()) {
            session.setStage(UserSession.Stage.CHOOSE_TOPIC);
            return "Вопросов с такими параметрами нет. Попробуй другие.\n\n"
                    + getTopicMenu();
        }

        session.startRound(queue, false);

        return "Выбрано: " + describeParams(session)
                + ". Вопросов: " + queue.size() + ".\n"
                + "💡 Подсказка к вопросу — /hint.\n\n"
                + formatCurrent(session);
    }

    // ================= ФИЛЬТРАЦИЯ ВОПРОСОВ =================

    private List<Integer> selectQuestions(
            Topic topic,
            Difficulty difficulty
    ) {

        List<Integer> result = new ArrayList<>();

        for (int i = 0; i < questionProvider.getTotalQuestions(); i++) {
            Question q = questionProvider.getQuestionByIndex(i);

            boolean topicOk = topic == null || q.getTopic() == topic;
            boolean levelOk = difficulty == null
                    || q.getDifficulty() == difficulty;

            if (topicOk && levelOk) {
                result.add(i);
            }
        }

        return result;
    }

    private String describeParams(UserSession session) {

        String topic = session.getTopic() == null
                ? "все темы" : session.getTopic().getTitle();

        String level = session.getDifficulty() == null
                ? "любая сложность" : session.getDifficulty().getTitle();

        return topic + ", " + level;
    }

    // ================= ПОВТОРЕНИЕ ОШИБОК =================

    private String startReview(UserSession session) {

        if (session.getWrongQuestions().isEmpty()) {
            return "Ошибок для повторения пока нет.";
        }

        session.startRound(
                new ArrayList<>(session.getWrongQuestions()),
                true
        );

        return "🔁 Повторение ошибок. Вопросов: "
                + session.getQueue().size() + ".\n\n"
                + formatCurrent(session);
    }

    // ================= ОТВЕТЫ И ПОДСКАЗКИ =================

    private String handleAnswering(UserSession session, String text) {

        Question question = questionProvider.getQuestionByIndex(
                session.getCurrentProviderIndex()
        );

        if (text.equalsIgnoreCase("/hint")
                || text.equalsIgnoreCase("подсказка")) {
            return "💡 Подсказка: " + question.getHint()
                    + "\n\nВаш ответ: ";
        }

        int answer;

        try {
            answer = Integer.parseInt(text);
        } catch (Exception e) {
            return "Пожалуйста, выбери вариант ответа кнопкой ниже "
                    + "или введи номер: 1, 2, 3 или 4.";
        }

        if (answer < 1 || answer > question.getOptions().length) {
            return "Пожалуйста, введи номер ответа от 1 до "
                    + question.getOptions().length + ".";
        }

        boolean correct = question.isCorrect(answer);
        int providerIndex = session.getCurrentProviderIndex();

        if (correct) {
            session.incrementCorrectCount();
            session.getWrongQuestions().remove(providerIndex);
        } else {
            session.getWrongQuestions().add(providerIndex);
        }

        session.incrementQuestionIndex();

        String result;

        if (correct) {
            result = "✅ <b>Верно!</b>";
        } else {
            result = "❌ <b>Неверно.</b>\n"
                    + "<b>Правильный ответ:</b> "
                    + question.getCorrectOption();
        }

        if (!question.getExplanation().isEmpty()) {
            result += "\n<b>📖 Объяснение:</b> "
                    + question.getExplanation();
        }

        if (session.isQueueFinished()) {
            session.setStage(UserSession.Stage.FINISHED);
            return result + "\n\n" + getSummary(session);
        }

        return result + "\n\n" + formatCurrent(session);
    }

    private String getSummary(UserSession session) {

        String title = session.isReviewMode()
                ? "🎉 Повторение завершено!"
                : "🎉 Викторина завершена!";

        return title + "\n"
                + "Правильных ответов: " + session.getCorrectCount()
                + " из " + session.getQueue().size() + "\n\n"
                + getFinishedHint(session);
    }

    private String getFinishedHint(UserSession session) {

        StringBuilder sb = new StringBuilder();
        int wrong = session.getWrongQuestions().size();

        if (wrong > 0) {
            sb.append("Вопросов с ошибками: ").append(wrong)
                    .append(". /review — повторить их.\n");
        }

        sb.append("/restart — начать заново (выбор темы и сложности).\n");
        sb.append("/exit — завершить игру.");

        return sb.toString();
    }

    // ================= ФОРМАТИРОВАНИЕ КАРТОЧКИ =================

    private String formatCurrent(UserSession session) {

        Question question = questionProvider.getQuestionByIndex(
                session.getCurrentProviderIndex()
        );

        return formatQuestion(
                question,
                session.getCurrentQuestionIndex(),
                session.getQueue().size(),
                session.isReviewMode()
        );
    }

    private String formatQuestion(
            Question question,
            int questionIndex,
            int total,
            boolean reviewMode
    ) {

        StringBuilder result = new StringBuilder();

        result.append("<b>📋 КАРТОЧКА ")
                .append(questionIndex + 1)
                .append(" / ")
                .append(total)
                .append("</b>\n");

        result.append("━━━━━━━━━━━━━━━━━━━\n\n");

        if (reviewMode) {
            result.append("🔁 <b>Повторение ошибок</b>\n");
        }

        if (question.getTopic() != null) {
            result.append("<b>📚 Тема:</b> ")
                    .append(question.getTopic().getTitle())
                    .append("\n");
        }

        if (question.getDifficulty() != null) {
            result.append("<b>🎯 Сложность:</b> ")
                    .append(question.getDifficulty().getTitle())
                    .append("\n");
        }

        result.append("\n<b>❓ Вопрос:</b>\n\n");
        result.append(question.getText()).append("\n\n");

        String[] options = question.getOptions();

        if (!allOptionsFitInButtons(options)) {

            result.append("<b>💡 Варианты ответов:</b>\n\n");

            String[] answerEmojis = {
                    "1️⃣", "2️⃣", "3️⃣", "4️⃣"
            };

            for (int i = 0; i < options.length; i++) {

                String emoji = i < answerEmojis.length
                        ? answerEmojis[i]
                        : (i + 1) + ".";

                result.append(emoji)
                        .append(" ")
                        .append(options[i])
                        .append("\n\n");
            }
        }

        result.append("👇 <b>Выбери правильный ответ кнопкой ниже.</b>\n");
        result.append("Ваш ответ: ");

        return result.toString();
    }

    // Проверяет, помещаются ли все варианты в Telegram-кнопки
    private boolean allOptionsFitInButtons(String[] options) {

        for (String option : options) {
            if (option.length() > 64) {
                return false;
            }
        }

        return true;
    }

    // ================= ПРОФИЛЬ И РЕЙТИНГ =================

    private String getProfileMessage(String userId) {

        if (statisticsService == null) {
            return "Функция недоступна: нет подключения к базе данных.";
        }

        try {
            UserStatisticsService.ProfileStatistics statistics =
                    statisticsService.getProfile(userId);

            if (statistics == null) {
                return "Профиль пока не найден. Напиши /start.";
            }

            ProfileData profile = statistics.profile();

            String displayName = profile.displayName();

            if (displayName == null || displayName.isBlank()) {
                displayName = "Пользователь";
            }

            DateTimeFormatter formatter =
                    DateTimeFormatter.ofPattern("dd.MM.yyyy")
                            .withZone(ZoneId.systemDefault());

            String registrationDate =
                    formatter.format(
                            Instant.ofEpochMilli(profile.registeredAt())
                    );

            StringBuilder text = new StringBuilder();

            text.append("🏆 <b>МОИ ДОСТИЖЕНИЯ</b>\n\n");

            text.append("👤 <b>")
                    .append(displayName)
                    .append("</b>\n");

            text.append("📅 В викторине с ")
                    .append(registrationDate)
                    .append("\n\n");

            text.append("ТВОЙ ТИТУЛ:\n");
            text.append(statistics.currentTitle().getDisplayName())
                    .append("\n");
            text.append(profile.correctAnswers())
                    .append(" правильных ответов\n\n");

            text.append("СТАТИСТИКА:\n");
            text.append("🎮 Викторин пройдено: ")
                    .append(profile.quizzesCompleted())
                    .append("\n");
            text.append("📖 Вопросов отвечено: ")
                    .append(profile.questionsAnswered())
                    .append("\n");
            text.append("✅ Правильных ответов: ")
                    .append(profile.correctAnswers())
                    .append("\n");
            text.append("🎯 Точность: ")
                    .append(String.format(
                            Locale.US,
                            "%.1f%%",
                            statistics.accuracy()))
                    .append("\n\n");

            if (statistics.nextThreshold() == -1) {

                text.append("👑 Максимальный титул достигнут!\n");
                text.append(createProgressBar(1.0))
                        .append("\n");
                text.append("Ты достиг вершины математических знаний!");

            } else {

                text.append("✨ СЛЕДУЮЩАЯ ЦЕЛЬ:\n");
                text.append(statistics.nextTitle())
                        .append("\n");
                text.append(statistics.nextThreshold())
                        .append(" правильных ответов\n\n");

                text.append(createProgressBar(statistics.progress()))
                        .append("\n");

                text.append(profile.correctAnswers())
                        .append(" / ")
                        .append(statistics.nextThreshold())
                        .append("\n");

                text.append("Осталось ")
                        .append(statistics.nextThreshold()
                                - profile.correctAnswers())
                        .append(" правильных ответов!");
            }

            return text.toString();

        } catch (SQLException e) {

            return "Не удалось загрузить профиль: " + e.getMessage();
        }
    }

    private String getRatingMessage(String userId) {

        if (statisticsService == null) {
            return "Функция недоступна: нет подключения к базе данных.";
        }

        try {
            UserStatisticsService.RatingStatistics rating =
                    statisticsService.getRating(userId);

            List<RankingEntry> ranking = rating.ranking();
            UserRanking userRanking = rating.userRanking();

            StringBuilder text = new StringBuilder();

            text.append("🏆 <b>РЕЙТИНГ ИГРОКОВ</b>\n");
            text.append("Лучшие игроки математической викторины\n\n");

            if (ranking == null || ranking.isEmpty()) {

                text.append("Пока рейтинг пуст.\n");
                text.append("Пройди первую викторину и займи своё место!");

            } else {

                for (int i = 0; i < ranking.size(); i++) {

                    RankingEntry entry = ranking.get(i);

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

                    text.append(medal)
                            .append(" <b>")
                            .append(name)
                            .append("</b> — ")
                            .append(entry.correctAnswers())
                            .append("\n");
                }
            }

            text.append("\n");
            text.append("━━━━━━━━━━━━━━━━━━━\n\n");
            text.append("👤 <b>ТВОЙ РЕЗУЛЬТАТ</b>\n");

            if (userRanking == null) {

                text.append("Ты пока не участвуешь в рейтинге.\n");
                text.append("Пройди обычную викторину, чтобы получить место!");

            } else {

                text.append("Место: <b>№")
                        .append(userRanking.rank())
                        .append("</b>\n");

                text.append("Правильных ответов: <b>")
                        .append(userRanking.correctAnswers())
                        .append("</b>\n\n");

                if (userRanking.rank() == 1) {
                    text.append("👑 Ты возглавляешь рейтинг!");
                } else if (userRanking.rank() <= 3) {
                    text.append("✨ Ты в тройке лучших! Так держать!");
                } else {
                    text.append("Продолжай играть и поднимайся выше!");
                }
            }

            return text.toString();

        } catch (SQLException e) {

            return "Не удалось загрузить рейтинг: " + e.getMessage();
        }
    }

    private String createProgressBar(double progress) {

        int totalBlocks = 10;

        progress = Math.max(0.0, Math.min(1.0, progress));

        int filledBlocks =
                (int) Math.floor(progress * totalBlocks);

        StringBuilder bar = new StringBuilder();

        for (int i = 0; i < totalBlocks; i++) {

            if (i < filledBlocks) {
                bar.append("█");
            } else {
                bar.append("░");
            }
        }

        return bar.toString();
    }

    // ================= КАЗИНО =================

    // Команды викторины, которые работают и внутри казино
    private boolean isQuizCommand(String text) {

        return text.equalsIgnoreCase("/start")
                || text.equalsIgnoreCase("/help")
                || text.equalsIgnoreCase("/profile")
                || text.equalsIgnoreCase("/rating")
                || text.equalsIgnoreCase("/restart")
                || text.equalsIgnoreCase("/hint")
                || text.equalsIgnoreCase("/review");
    }

    // Ввод внутри казино или его команды
    private String handleCasinoInput(String userId, String text) {

        String casinoResponse = casinoLogic.processInput(userId, text);

        // После выхода из казино показываем текущий вопрос викторины
        if (!casinoLogic.isActive(userId)
                && (text.equalsIgnoreCase("/exit")
                    || text.equalsIgnoreCase("exit")
                    || text.equalsIgnoreCase("выйти"))) {

            String quizCard = getCurrentQuestionMessage(userId);

            if (quizCard != null) {
                return casinoResponse + "\n\n" + quizCard;
            }
        }

        return casinoResponse;
    }

    public boolean isInCasino(String userId) {
        return casinoLogic != null && casinoLogic.isActive(userId);
    }

    public CasinoSession.Stage getCasinoStage(String userId) {
        return casinoLogic == null ? null : casinoLogic.getStage(userId);
    }

    public String[] getCasinoOptions(String userId) {
        return casinoLogic == null
                ? new String[0]
                : casinoLogic.getOptions(userId);
    }

    public int getCasinoQuestionIndex(String userId) {
        return casinoLogic == null
                ? -1
                : casinoLogic.getCurrentQuestionIndex(userId);
    }

    // ================= ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ =================

    private int parseNumber(String text) {
        try {
            return Integer.parseInt(text);
        } catch (Exception e) {
            return -1;
        }
    }

    public boolean isFinished(String userId) {

        UserSession session = sessions.get(userId);

        if (session == null) {
            return false;
        }

        return session.getStage() == UserSession.Stage.FINISHED;
    }

    private String getHelpMessage() {

        return "Я бот-викторина по линейной алгебре.\n\n"
                + "Сначала ты выбираешь тему и сложность, затем я показываю карточки с вопросами.\n"
                + "В каждой карточке 4 варианта ответа.\n"
                + "Выбрать ответ можно нажатием на кнопку с его текстом.\n"
                + "После ответа я объясняю правильный вариант.\n\n"
                + "Команды:\n"
                + "/help — показать эту справку\n"
                + "/hint — подсказка к текущему вопросу\n"
                + "/review — повторить вопросы, в которых были ошибки\n"
                + "/profile — показать профиль игрока\n"
                + "/restart — начать заново (выбор темы и сложности)\n"
                + "/casino — математическое казино со ставками\n"
                + "/casinorating — рейтинг казино\n"
                + "/exit — завершить игру.";
    }

    // ================= МЕТОДЫ ДЛЯ СИСТЕМЫ ЖАЛОБ =================

    public boolean isAwaitingAnswer(String userId) {

        UserSession session = sessions.get(userId);

        return session != null
                && session.getStage() == UserSession.Stage.ANSWERING
                && !session.isQueueFinished();
    }

    public int getCurrentQuestionIndex(String userId) {

        UserSession session = sessions.get(userId);

        if (session == null || !isAwaitingAnswer(userId)) {
            return -1;
        }

        return session.getCurrentProviderIndex();
    }

    public String getQuestionText(int providerIndex) {

        if (providerIndex < 0
                || providerIndex >= questionProvider.getTotalQuestions()) {
            return null;
        }

        Question question =
                questionProvider.getQuestionByIndex(providerIndex);

        return question.getText();
    }

    // Название темы вопроса (нужно для объяснения нейросетью)
    public String getQuestionTopic(int providerIndex) {

        if (providerIndex < 0
                || providerIndex >= questionProvider.getTotalQuestions()) {
            return null;
        }

        Question question =
                questionProvider.getQuestionByIndex(providerIndex);

        if (question.getTopic() == null) {
            return null;
        }

        return question.getTopic().getTitle();
    }
}
