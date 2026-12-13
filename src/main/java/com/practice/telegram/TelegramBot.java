
package com.practice.telegram;

import com.practice.ai.DeepSeekClient;
import com.practice.ai.ProfileLoader;
import com.practice.data.CasinoRepository;
import com.practice.data.CasinoWallet;
import com.practice.data.DatabaseManager;
import com.practice.logic.CasinoSession;
import com.practice.logic.DialogLogic;
import com.practice.logic.Topic;
import com.practice.logic.Difficulty;
import com.practice.logic.UserStatisticsService;

import org.telegram.telegrambots.bots.TelegramLongPollingBot;
import org.telegram.telegrambots.meta.api.methods.ActionType;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;
import org.telegram.telegrambots.meta.api.methods.send.SendChatAction;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.CallbackQuery;
import org.telegram.telegrambots.meta.api.objects.commands.BotCommand;
import org.telegram.telegrambots.meta.api.objects.commands.scope.BotCommandScopeDefault;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TelegramBot extends TelegramLongPollingBot {

    private final DialogLogic logic;

    private final String botUsername;
    private final DatabaseManager database;
    private final UserStatisticsService statisticsService;

    private final Map<String, ComplaintDraft> pendingComplaints =
            new HashMap<>();

    // Репозиторий казино (выдача фишек администратором)
    private final CasinoRepository casinoRepository;

    // Нейросеть для объяснения тем (null, если ключ не задан)
    private final DeepSeekClient ai;

    // Потоки для запросов к нейросети
    private final ExecutorService aiExecutor =
            Executors.newVirtualThreadPerTaskExecutor();

    private static final Pattern CARD_FRAME_PATTERN =
            Pattern.compile("(?m)┌─+┐\\R│.*│\\R└─+┘");

    private static final Pattern BOLD_TAG_PATTERN =
            Pattern.compile("</?b>");



    public TelegramBot(DialogLogic logic) {
        this(logic, loadProperties());
    }

    private TelegramBot(DialogLogic logic, Properties properties) {
        super(getRequiredProperty(properties, "bot.token"));

        this.logic = logic;
        this.botUsername =
                getRequiredProperty(properties, "bot.username");

        // Подключаем нейросеть для объяснения тем (если задан ключ)
        String deepSeekKey = properties.getProperty("deepseek.api.key");

        if (deepSeekKey != null && !deepSeekKey.isBlank()) {
            this.ai = new DeepSeekClient(properties, new ProfileLoader());
            System.out.println("Нейросеть для объяснения тем подключена.");
        } else {
            this.ai = null;
            System.out.println("Ключ deepseek.api.key не задан: "
                    + "помощь с вопросами недоступна.");
        }

        try {
            this.database = new DatabaseManager();
            this.statisticsService = new UserStatisticsService(database);
        } catch (SQLException e) {
            throw new RuntimeException(
                    "Не удалось подключиться к базе данных", e);
        }

        // Подключаем статистику к общей логике диалога
        logic.setStatisticsService(statisticsService);

        // Подключаем режим казино
        this.casinoRepository = new CasinoRepository(database);
        logic.setCasinoRepository(casinoRepository);

        loadAdmins(properties);
        registerCommands();
    }

    private static Properties loadProperties() {
        Properties properties = new Properties();

        try (InputStreamReader reader =
                     new InputStreamReader(
                             new FileInputStream("bot.properties"),
                             StandardCharsets.UTF_8)) {

            properties.load(reader);

        } catch (IOException e) {
            throw new RuntimeException(
                    "Не удалось загрузить bot.properties", e);
        }

        return properties;
    }

    private static String getRequiredProperty(
            Properties properties,
            String key
    ) {
        String value = properties.getProperty(key);

        if (value == null || value.isBlank()) {
            throw new RuntimeException(
                    "В bot.properties не указано свойство: " + key);
        }

        return value.trim();
    }


    // ================= РЕГИСТРАЦИЯ КОМАНД TELEGRAM =================

    private void registerCommands() {

        List<BotCommand> commands = new ArrayList<>();

        commands.add(new BotCommand("help", "Показать справку"));
        commands.add(new BotCommand("hint", "Подсказка к текущему вопросу"));
        commands.add(new BotCommand("review", "Повторить вопросы с ошибками"));
        commands.add(new BotCommand("restart", "Начать заново"));
        commands.add(new BotCommand("exit", "Завершить игру"));
        commands.add(new BotCommand("profile", "Моя статистика"));
        commands.add(new BotCommand("rating", "Рейтинг игроков"));
        commands.add(new BotCommand("casino", "Математическое казино"));
        commands.add(new BotCommand("casinorating", "Рейтинг казино"));

        SetMyCommands setMyCommands = new SetMyCommands();
        setMyCommands.setCommands(commands);
        setMyCommands.setScope(new BotCommandScopeDefault());
        setMyCommands.setLanguageCode("ru");

        try {
            execute(setMyCommands);
            System.out.println("Команды Telegram успешно зарегистрированы!");
        } catch (TelegramApiException e) {
            System.out.println(
                    "Не удалось зарегистрировать команды Telegram: "
                            + e.getMessage());
        }
    }

    // ================= АДМИНИСТРАТОРЫ =================

    private void loadAdmins(Properties properties) {
        try {
            for (int i = 1; i <= 2; i++) {

                String adminId =
                        properties.getProperty("admin.id." + i);

                String adminName =
                        properties.getProperty("admin.name." + i);

                if (adminId != null && !adminId.isBlank()) {

                    if (adminName == null || adminName.isBlank()) {
                        adminName = "Администратор " + i;
                    }

                    database.addAdmin(
                            adminId.trim(),
                            adminName.trim());

                    System.out.println(
                            "Загружен администратор: " + adminName);
                }
            }

        } catch (SQLException e) {
            throw new RuntimeException(
                    "Не удалось загрузить администраторов", e);
        }
    }

    private boolean isAdmin(String userId) {
        try {
            return database.isAdmin(userId);
        } catch (SQLException e) {
            System.out.println(
                    "Ошибка проверки администратора: " + e.getMessage());
            return false;
        }
    }

    // ================= ПОЛУЧЕНИЕ СООБЩЕНИЙ =================

    @Override
    public void onUpdateReceived(Update update) {

        if (update.hasCallbackQuery()) {
            handleCallback(update.getCallbackQuery());
            return;
        }

        if (update.getMessage() == null
                || update.getMessage().getText() == null) {
            return;
        }

        String chatId =
                update.getMessage().getChatId().toString();

        String userId =
                update.getMessage().getFrom().getId().toString();

        String command =
                update.getMessage().getText().trim();

        String displayName = getDisplayName(update);

        recordActivity(
                userId,
                chatId,
                displayName,
                getUserName(update)
        );

        // Команда просмотра жалоб
        if (command.equals("/complaints")
                || command.startsWith("/complaints@")) {

            if (!isAdmin(userId)) {
                sendText(chatId,
                        "⛔ У тебя нет доступа к этой команде.");
                return;
            }

            showComplaints(chatId);
            return;
        }

        // Скрытая команда администратора: выдача фишек казино
        if (command.startsWith("/givechips")
                || command.startsWith("/givechips@")) {

            if (!isAdmin(userId)) {
                sendText(chatId,
                        "⛔ У тебя нет доступа к этой команде.");
                return;
            }

            handleGiveChips(userId, chatId, command);
            return;
        }

        // Если пользователь оставляет комментарий к жалобе
        if (pendingComplaints.containsKey(userId)) {

            if (command.equalsIgnoreCase("/cancel")) {
                pendingComplaints.remove(userId);
                sendText(chatId, "Создание жалобы отменено.");
                return;
            }

            saveComplaint(userId, chatId, command);
            return;
        }

        // Если во время викторины пользователь задаёт вопрос нейросети
        if (isAiQuestion(userId, command)) {
            handleAiQuestion(userId, chatId, command);
            return;
        }

        boolean finishingRegularQuiz =
                isRegularQuizAnswer(userId, command);

        String response =
                logic.processInput(userId, command);

        if (finishingRegularQuiz && logic.isFinished(userId)) {
            recordCompletedQuiz(userId, chatId);
        }

        sendBotResponse(chatId, userId, response);
    }

    // ================= УЧЁТ ВИКТОРИН =================

    private boolean isRegularQuizAnswer(
            String userId,
            String input
    ) {

        if (!logic.isAwaitingAnswer(userId)) {
            return false;
        }

        if (logic.isReviewMode(userId)) {
            return false;
        }

        return input.matches("[1-4]");
    }


    private void recordCompletedQuiz(
            String userId,
            String chatId
    ) {

        try {

            int questionsCount =
                    logic.getRoundQuestionCount(userId);

            int correctCount =
                    logic.getRoundCorrectCount(userId);

            if (questionsCount <= 0) {
                return;
            }

            String newTitle =
                    statisticsService.recordCompletedQuiz(
                            userId,
                            questionsCount,
                            correctCount
                    );

            System.out.println(
                    "Сохранена завершённая викторина пользователя "
                            + userId);

            if (newTitle != null) {

                sendHtmlText(
                        chatId,
                        "🎉 <b>НОВОЕ ДОСТИЖЕНИЕ!</b>\n\n"
                                + "Ты получила новый титул:\n"
                                + newTitle
                                + "\n\n"
                                + "✨ Продолжай в том же духе!"
                );
            }

        } catch (SQLException e) {

            System.out.println(
                    "Ошибка сохранения результата викторины: "
                            + e.getMessage());
        }
    }


    // ================= ОТПРАВКА ОТВЕТА БОТА =================

    private void sendBotResponse(
            String chatId,
            String userId,
            String response
    ) {

        SendMessage message = new SendMessage();
        message.setChatId(chatId);
        message.setParseMode("HTML");

        if (logic.isChoosingTopic(userId)) {

            message.setText(
                    "👋 <b>Привет! Добро пожаловать в математическую викторину!</b>\n\n"
                            + "🧠 Проверь свои знания по линейной алгебре!\n\n"
                            + "📚 <b>Выбери тему, по которой хочешь пройти тест:</b>"
            );

            message.setReplyMarkup(createTopicKeyboard());

        } else if (logic.isChoosingDifficulty(userId)) {

            message.setText(
                    "✨ <b>Отличный выбор!</b>\n\n"
                            + "🎯 Теперь выбери уровень сложности:\n\n"
                            + "💡 После каждого ответа ты увидишь правильный ответ и объяснение."
            );

            message.setReplyMarkup(createDifficultyKeyboard());

        } else {

            message.setText(toTelegramHtml(response));

            if (logic.isInCasino(userId)) {

                message.setReplyMarkup(createCasinoKeyboard(userId));

            } else if (response.contains("КАРТОЧКА")
                    && logic.isAwaitingAnswer(userId)) {

                int questionIndex =
                        logic.getCurrentQuestionIndex(userId);

                if (questionIndex >= 0) {
                    message.setReplyMarkup(
                            createQuestionKeyboard(questionIndex, userId));
                }
            }
        }

        try {
            execute(message);
        } catch (TelegramApiException e) {
            System.out.println(
                    "Ошибка отправки сообщения: " + e.getMessage());
        }
    }

    // ================= ФОРМАТИРОВАНИЕ HTML =================

    private String toTelegramHtml(String text) {

        Matcher matcher = CARD_FRAME_PATTERN.matcher(text);
        StringBuilder result = new StringBuilder();

        int lastPosition = 0;

        while (matcher.find()) {

            result.append(escapeHtmlPreservingBold(
                    text.substring(lastPosition, matcher.start())));

            result.append("<pre>");
            result.append(escapeHtml(matcher.group()));
            result.append("</pre>");

            lastPosition = matcher.end();
        }

        result.append(escapeHtmlPreservingBold(
                text.substring(lastPosition)));

        return result.toString();
    }

    private String escapeHtmlPreservingBold(String text) {

        Matcher matcher = BOLD_TAG_PATTERN.matcher(text);
        StringBuilder result = new StringBuilder();

        int lastPosition = 0;

        while (matcher.find()) {

            result.append(escapeHtml(
                    text.substring(lastPosition, matcher.start())));

            result.append(matcher.group());

            lastPosition = matcher.end();
        }

        result.append(escapeHtml(text.substring(lastPosition)));

        return result.toString();
    }

    private String escapeHtml(String text) {

        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    // ================= КНОПКИ ВЫБОРА ТЕМЫ =================

    private InlineKeyboardMarkup createTopicKeyboard() {

        List<List<InlineKeyboardButton>> keyboard =
                new ArrayList<>();

        addButtonRow(keyboard, "🌍 Все темы", "topic:0");

        Topic[] topics = Topic.values();

        String[] emojis = {
                "📐", "🔢", "🔄", "📏",
                "✏️", "🔷", "🌐"
        };

        for (int i = 0; i < topics.length; i++) {

            String buttonText =
                    emojis[i] + " " + topics[i].getTitle();

            addButtonRow(
                    keyboard,
                    buttonText,
                    "topic:" + (i + 1)
            );
        }

        InlineKeyboardMarkup markup =
                new InlineKeyboardMarkup();

        markup.setKeyboard(keyboard);

        return markup;
    }

    // ================= КНОПКИ ВЫБОРА СЛОЖНОСТИ =================

    private InlineKeyboardMarkup createDifficultyKeyboard() {

        List<List<InlineKeyboardButton>> keyboard =
                new ArrayList<>();

        addButtonRow(keyboard, "🎲 Любая сложность", "difficulty:0");

        Difficulty[] levels = Difficulty.values();

        String[] emojis = {
                "🟢", "🟡", "🔴"
        };

        for (int i = 0; i < levels.length; i++) {

            String buttonText =
                    emojis[i] + " " + levels[i].getTitle();

            addButtonRow(
                    keyboard,
                    buttonText,
                    "difficulty:" + (i + 1)
            );
        }

        InlineKeyboardMarkup markup =
                new InlineKeyboardMarkup();

        markup.setKeyboard(keyboard);

        return markup;
    }

    // ================= ВСПОМОГАТЕЛЬНЫЙ МЕТОД КНОПОК =================

    private void addButtonRow(
            List<List<InlineKeyboardButton>> keyboard,
            String text,
            String callbackData
    ) {

        InlineKeyboardButton button =
                new InlineKeyboardButton();

        button.setText(text);
        button.setCallbackData(callbackData);

        List<InlineKeyboardButton> row =
                new ArrayList<>();

        row.add(button);
        keyboard.add(row);
    }

    // ================= КНОПКИ ОТВЕТОВ И ЖАЛОБЫ =================

    private InlineKeyboardMarkup createQuestionKeyboard(
            int questionIndex,
            String userId
    ) {

        List<List<InlineKeyboardButton>> keyboard =
                new ArrayList<>();

        String[] options = logic.getCurrentOptions(userId);

        for (int i = 0; i < options.length; i++) {

            InlineKeyboardButton button =
                    new InlineKeyboardButton();

            String buttonText = options[i];

            if (buttonText.length() > 64) {
                buttonText = buttonText.substring(0, 61) + "...";
            }

            button.setText(buttonText);

            button.setCallbackData(
                    "answer:" + questionIndex + ":" + (i + 1));

            List<InlineKeyboardButton> answerRow =
                    new ArrayList<>();

            answerRow.add(button);
            keyboard.add(answerRow);
        }

        // Кнопки «Помощь с вопросом» и «Пожаловаться» — в одном ряду
        InlineKeyboardButton helpButton =
                new InlineKeyboardButton();

        helpButton.setText("💡 Помощь с вопросом");
        helpButton.setCallbackData("help:" + questionIndex);

        InlineKeyboardButton complaintButton =
                new InlineKeyboardButton();

        complaintButton.setText("🚩 Пожаловаться на вопрос");
        complaintButton.setCallbackData(
                "complaint:" + questionIndex);

        List<InlineKeyboardButton> helpRow =
                new ArrayList<>();

        helpRow.add(helpButton);
        helpRow.add(complaintButton);
        keyboard.add(helpRow);

        InlineKeyboardMarkup markup =
                new InlineKeyboardMarkup();

        markup.setKeyboard(keyboard);

        return markup;
    }

    // ================= ОБРАБОТКА КНОПОК =================

    private void handleCallback(CallbackQuery callback) {

        String userId =
                callback.getFrom().getId().toString();

        if (callback.getMessage() == null) {
            return;
        }

        String chatId =
                callback.getMessage().getChatId().toString();

        recordActivity(
                userId,
                chatId,
                getDisplayName(callback),
                getUserName(callback)
        );

        AnswerCallbackQuery answer =
                new AnswerCallbackQuery();

        answer.setCallbackQueryId(callback.getId());

        try {
            execute(answer);
        } catch (TelegramApiException e) {
            System.out.println(
                    "Ошибка обработки нажатия: " + e.getMessage());
        }

        String data = callback.getData();

        if (data == null) {
            return;
        }

        if (data.startsWith("topic:")) {
            handleTopicCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("difficulty:")) {
            handleDifficultyCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("answer:")) {
            handleAnswerCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("complaint:")) {
            handleComplaintCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("help:")) {
            handleHelpCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("back:")) {
            handleBackCallback(userId, chatId);
            return;
        }

        if (data.startsWith("casino:")) {
            handleCasinoCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("stake:")) {
            handleStakeCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("casinoanswer:")) {
            handleCasinoAnswerCallback(data, userId, chatId);
            return;
        }

        if (data.startsWith("review:")) {

            if (!isAdmin(userId)) {
                sendText(chatId,
                        "⛔ У тебя нет доступа к этой функции.");
                return;
            }

            handleReviewCallback(data, chatId);
        }
    }

    // ================= ОБРАБОТКА ВЫБОРА ТЕМЫ =================

    private void handleTopicCallback(
            String data,
            String userId,
            String chatId
    ) {

        if (!logic.isChoosingTopic(userId)) {
            sendText(chatId,
                    "Это меню уже неактуально. Используй последнее сообщение бота.");
            return;
        }

        try {
            int choice = Integer.parseInt(
                    data.substring("topic:".length()));

            if (choice < 0 || choice > Topic.values().length) {
                sendText(chatId, "Некорректный выбор темы.");
                return;
            }

            String response = logic.processInput(
                    userId,
                    String.valueOf(choice)
            );

            sendBotResponse(chatId, userId, response);

        } catch (NumberFormatException e) {
            sendText(chatId, "Не удалось обработать выбор темы.");
        }
    }

    // ================= ОБРАБОТКА ВЫБОРА СЛОЖНОСТИ =================

    private void handleDifficultyCallback(
            String data,
            String userId,
            String chatId
    ) {

        if (!logic.isChoosingDifficulty(userId)) {
            sendText(chatId,
                    "Это меню уже неактуально. Используй последнее сообщение бота.");
            return;
        }

        try {
            int choice = Integer.parseInt(
                    data.substring("difficulty:".length()));

            if (choice < 0 || choice > Difficulty.values().length) {
                sendText(chatId, "Некорректный выбор сложности.");
                return;
            }

            String response = logic.processInput(
                    userId,
                    String.valueOf(choice)
            );

            sendBotResponse(chatId, userId, response);

        } catch (NumberFormatException e) {
            sendText(chatId, "Не удалось обработать выбор сложности.");
        }
    }

    // ================= ОБРАБОТКА ОТВЕТА КНОПКОЙ =================

    private void handleAnswerCallback(
            String data,
            String userId,
            String chatId
    ) {

        try {
            String[] parts = data.split(":");

            if (parts.length != 3) {
                sendText(chatId, "Не удалось обработать ответ.");
                return;
            }

            int questionIndex = Integer.parseInt(parts[1]);
            int selectedAnswer = Integer.parseInt(parts[2]);

            if (selectedAnswer < 1 || selectedAnswer > 4) {
                sendText(chatId, "Некорректный вариант ответа.");
                return;
            }

            int currentQuestionIndex =
                    logic.getCurrentQuestionIndex(userId);

            if (currentQuestionIndex != questionIndex) {
                sendText(chatId,
                        "Этот вопрос уже неактуален. "
                                + "Используй кнопки последней карточки.");
                return;
            }

            boolean finishingRegularQuiz =
                    isRegularQuizAnswer(
                            userId,
                            String.valueOf(selectedAnswer));

            String response = logic.processInput(
                    userId,
                    String.valueOf(selectedAnswer)
            );

            if (finishingRegularQuiz && logic.isFinished(userId)) {
                recordCompletedQuiz(userId, chatId);
            }

            sendBotResponse(chatId, userId, response);

        } catch (NumberFormatException e) {
            sendText(chatId, "Не удалось обработать выбранный ответ.");
        }
    }

    // ================= ОБРАБОТКА ЖАЛОБ =================

    private void handleComplaintCallback(
            String data,
            String userId,
            String chatId
    ) {

        try {
            int questionIndex = Integer.parseInt(
                    data.substring("complaint:".length()));

            String questionText =
                    logic.getQuestionText(questionIndex);

            if (questionText == null) {
                sendText(chatId,
                        "Не удалось определить вопрос для жалобы.");
                return;
            }

            pendingComplaints.put(
                    userId,
                    new ComplaintDraft(questionIndex, questionText));

            sendText(chatId,
                    "🚩 Напиши, пожалуйста, что именно не так с этим вопросом.\n\n"
                            + "Можешь описать ошибку в условии, вариантах ответа "
                            + "или правильном ответе.\n\n"
                            + "Для отмены отправь /cancel.");

        } catch (NumberFormatException e) {
            sendText(chatId,
                    "Не удалось обработать эту жалобу.");
        }
    }

    private void handleReviewCallback(String data, String chatId) {

        try {
            int complaintId = Integer.parseInt(
                    data.substring("review:".length()));

            database.markComplaintReviewed(complaintId);

            sendText(chatId,
                    "✅ Жалоба №" + complaintId
                            + " отмечена как рассмотренная.");

        } catch (NumberFormatException e) {
            sendText(chatId, "Некорректный номер жалобы.");
        } catch (SQLException e) {
            System.out.println(
                    "Ошибка обновления жалобы: " + e.getMessage());

            sendText(chatId,
                    "Не удалось обновить статус жалобы.");
        }
    }

    // ================= ПОМОЩЬ НЕЙРОСЕТИ =================

    private void handleHelpCallback(
            String data,
            String userId,
            String chatId
    ) {

        try {
            int questionIndex = Integer.parseInt(
                    data.substring("help:".length()));

            int currentQuestionIndex =
                    logic.getCurrentQuestionIndex(userId);

            if (currentQuestionIndex != questionIndex) {
                sendText(chatId,
                        "Этот вопрос уже неактуален. "
                                + "Используй кнопку на последней карточке.");
                return;
            }

            if (ai == null) {
                sendText(chatId, "ИИ временно недоступен.");
                return;
            }

            String questionText =
                    logic.getQuestionText(questionIndex);

            String topicTitle =
                    logic.getQuestionTopic(questionIndex);

            sendChatAction(chatId);
            aiExecutor.submit(
                    () -> askAi(chatId, topicTitle, questionText)
            );

        } catch (NumberFormatException e) {
            sendText(chatId, "Не удалось обработать этот запрос.");
        }
    }

    // Вопрос с клавиатуры во время викторины
    // считаем вопросом к нейросети
    private boolean isAiQuestion(String userId, String input) {

        if (ai == null) {
            return false;
        }

        if (!logic.isAwaitingAnswer(userId)) {
            return false;
        }

        if (input.startsWith("/")
                || input.equalsIgnoreCase("подсказка")
                || input.matches("[1-4]")) {
            return false;
        }

        return true;
    }

    private void handleAiQuestion(
            String userId,
            String chatId,
            String question
    ) {

        String topicTitle = logic.getQuestionTopic(
                logic.getCurrentQuestionIndex(userId)
        );

        sendChatAction(chatId);
        aiExecutor.submit(
                () -> askAi(chatId, topicTitle, question)
        );
    }

    private void askAi(
            String chatId,
            String topicTitle,
            String questionText
    ) {

        String answer;

        try {
            answer = ai.getAnswer(topicTitle, questionText);
        } catch (Exception e) {
            System.out.println(
                    "Ошибка запроса к нейросети: " + e.getMessage());
            answer = "Не получилось получить подсказку, "
                    + "попробуй ещё раз через минуту.";
        }

        sendAiAnswer(chatId, answer);
    }

    // Ответ нейросети с кнопкой возврата к вопросу
    private void sendAiAnswer(String chatId, String answer) {

        SendMessage message = new SendMessage();
        message.setChatId(chatId);
        message.setText(escapeHtml(answer));
        message.setParseMode("HTML");

        InlineKeyboardButton backButton =
                new InlineKeyboardButton();

        backButton.setText("🔙 Вернуться к вопросу");
        backButton.setCallbackData("back:question");

        List<InlineKeyboardButton> backRow =
                new ArrayList<>();

        backRow.add(backButton);

        List<List<InlineKeyboardButton>> keyboard =
                new ArrayList<>();

        keyboard.add(backRow);

        InlineKeyboardMarkup markup =
                new InlineKeyboardMarkup();

        markup.setKeyboard(keyboard);
        message.setReplyMarkup(markup);

        try {
            execute(message);
        } catch (TelegramApiException e) {
            System.out.println(
                    "Ошибка отправки ответа нейросети: " + e.getMessage());
        }
    }

    // Показываем карточку вопроса заново
    private void handleBackCallback(String userId, String chatId) {

        String response = logic.getCurrentQuestionMessage(userId);

        if (response == null) {
            sendText(chatId,
                    "Викторина уже завершена. /restart — начать заново.");
            return;
        }

        sendBotResponse(chatId, userId, response);
    }

    private void sendChatAction(String chatId) {

        try {
            SendChatAction action = new SendChatAction();
            action.setChatId(chatId);
            action.setAction(ActionType.TYPING);
            execute(action);
        } catch (TelegramApiException e) {
            System.out.println(
                    "Не удалось отправить статус печати: " + e.getMessage());
        }
    }

    // ================= КАЗИНО =================

    // Кнопки казино: ставки, ответы или меню
    private InlineKeyboardMarkup createCasinoKeyboard(String userId) {

        List<List<InlineKeyboardButton>> keyboard =
                new ArrayList<>();

        CasinoSession.Stage stage = logic.getCasinoStage(userId);

        if (stage == CasinoSession.Stage.WAITING_STAKE) {

            addButtonRow(keyboard, "10", "stake:10");
            addButtonRow(keyboard, "25", "stake:25");
            addButtonRow(keyboard, "50", "stake:50");
            addButtonRow(keyboard, "100", "stake:100");
            addButtonRow(keyboard, "💰 Ва-банк", "stake:all");
            addButtonRow(keyboard, "🎲 Пас", "stake:pass");
            addButtonRow(keyboard, "🚪 Выйти из казино", "casino:exit");

        } else if (stage == CasinoSession.Stage.WAITING_ANSWER) {

            String[] options = logic.getCasinoOptions(userId);
            int questionIndex = logic.getCasinoQuestionIndex(userId);

            for (int i = 0; i < options.length; i++) {

                InlineKeyboardButton button =
                        new InlineKeyboardButton();

                String buttonText = options[i];

                if (buttonText.length() > 64) {
                    buttonText = buttonText.substring(0, 61) + "...";
                }

                button.setText(buttonText);
                button.setCallbackData(
                        "casinoanswer:" + questionIndex + ":" + (i + 1));

                List<InlineKeyboardButton> answerRow =
                        new ArrayList<>();

                answerRow.add(button);
                keyboard.add(answerRow);
            }

        } else {

            addButtonRow(keyboard, "🎲 Играть", "casino:play");
            addButtonRow(keyboard, "💰 Мой банк", "casino:bank");
            addButtonRow(keyboard, "📜 Правила", "casino:rules");
            addButtonRow(keyboard, "🚪 Выйти", "casino:exit");
        }

        InlineKeyboardMarkup markup =
                new InlineKeyboardMarkup();

        markup.setKeyboard(keyboard);

        return markup;
    }

    private void handleCasinoCallback(
            String data,
            String userId,
            String chatId
    ) {

        String action = data.substring("casino:".length());

        String input;

        switch (action) {
            case "play" -> input = "играть";
            case "bank" -> input = "банк";
            case "rules" -> input = "правила";
            case "exit" -> input = "выйти";
            default -> {
                sendText(chatId, "Не удалось обработать это действие.");
                return;
            }
        }

        sendCasinoResponse(userId, chatId, input);
    }

    private void handleStakeCallback(
            String data,
            String userId,
            String chatId
    ) {

        String stake = data.substring("stake:".length());

        String input;

        switch (stake) {
            case "all" -> input = "ва-банк";
            case "pass" -> input = "пас";
            default -> input = stake;
        }

        sendCasinoResponse(userId, chatId, input);
    }

    private void handleCasinoAnswerCallback(
            String data,
            String userId,
            String chatId
    ) {

        try {
            String[] parts = data.split(":");

            if (parts.length != 3) {
                sendText(chatId, "Не удалось обработать ответ.");
                return;
            }

            int questionIndex = Integer.parseInt(parts[1]);
            int selectedAnswer = Integer.parseInt(parts[2]);

            if (selectedAnswer < 1 || selectedAnswer > 4) {
                sendText(chatId, "Некорректный вариант ответа.");
                return;
            }

            int currentQuestionIndex =
                    logic.getCasinoQuestionIndex(userId);

            if (currentQuestionIndex != questionIndex) {
                sendText(chatId,
                        "Этот вопрос уже неактуален. "
                                + "Используй кнопки последней карточки.");
                return;
            }

            sendCasinoResponse(
                    userId,
                    chatId,
                    String.valueOf(selectedAnswer)
            );

        } catch (NumberFormatException e) {
            sendText(chatId, "Не удалось обработать выбранный ответ.");
        }
    }

    private void sendCasinoResponse(
            String userId,
            String chatId,
            String input
    ) {

        String response = logic.processInput(userId, input);

        sendBotResponse(chatId, userId, response);
    }

    // ================= ВЫДАЧА ФИШЕК АДМИНОМ =================

    // Скрытая команда: /givechips <ник_или_id> <количество>
    // или /givechips себе <количество>
    private void handleGiveChips(
            String adminId,
            String chatId,
            String command
    ) {

        String[] parts = command.trim().split("\\s+");

        if (parts.length != 3) {
            sendText(chatId,
                    "Формат: /givechips @ник 500\n"
                            + "или: /givechips себе 500");
            return;
        }

        // Определяем, кому выдаём: себе, по числовому id
        // или по нику из профиля Telegram
        String targetId;
        String targetLabel;

        if (parts[1].equalsIgnoreCase("себе")
                || parts[1].equalsIgnoreCase("me")
                || parts[1].equalsIgnoreCase("self")) {

            targetId = adminId;
            targetLabel = adminId;

        } else if (parts[1].matches("\\d+")) {

            targetId = parts[1];
            targetLabel = parts[1];

        } else {

            String raw = parts[1];

            String username = raw.startsWith("@")
                    ? raw.substring(1).toLowerCase()
                    : raw.toLowerCase();

            try {
                targetId = database.findTelegramIdByUsername(username);
            } catch (SQLException e) {
                System.out.println(
                        "Ошибка поиска игрока по нику: " + e.getMessage());

                sendText(chatId, "Не удалось найти игрока по нику.");
                return;
            }

            if (targetId == null) {
                sendText(chatId,
                        "Пользователь с ником @" + username
                                + " не найден. Пусть он сначала "
                                + "напишет боту (/start).");
                return;
            }

            targetLabel = "@" + username;
        }

        int amount;

        try {
            amount = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            sendText(chatId, "Количество должно быть целым числом.");
            return;
        }

        if (amount <= 0) {
            sendText(chatId, "Количество должно быть больше нуля.");
            return;
        }

        try {
            CasinoWallet wallet = casinoRepository.getWallet(targetId);

            int newChips = wallet.chips() + amount;

            casinoRepository.updateWallet(
                    targetId,
                    newChips,
                    wallet.lastFreeChips()
            );

            sendText(chatId, "✅ Выдано " + amount + " фишек игроку "
                    + targetLabel + " (id " + targetId + "). "
                    + "Теперь у него: " + newChips + " фишек.");

        } catch (SQLException e) {
            System.out.println(
                    "Ошибка выдачи фишек: " + e.getMessage());

            sendText(chatId, "Не удалось выдать фишки.");
        }
    }

    // ================= СПИСОК ЖАЛОБ =================

    private void showComplaints(String chatId) {

        try {
            var complaints = database.getNewComplaints();

            if (complaints.isEmpty()) {
                sendText(chatId,
                        "✅ Новых жалоб нет. Всё рассмотрено!");
                return;
            }

            DateTimeFormatter formatter =
                    DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                            .withZone(ZoneId.systemDefault());

            sendText(chatId,
                    "📋 Новые жалобы: " + complaints.size());

            for (var complaint : complaints) {

                String date = formatter.format(
                        Instant.ofEpochMilli(
                                complaint.getCreatedAt()));

                String text =
                        "🚩 Жалоба №" + complaint.getId() + "\n\n"
                                + "Вопрос №"
                                + (complaint.getQuestionIndex() + 1)
                                + ":\n"
                                + complaint.getQuestionText()
                                + "\n\nКомментарий пользователя:\n"
                                + complaint.getComment()
                                + "\n\nДата: " + date;

                SendMessage message = new SendMessage();
                message.setChatId(chatId);
                message.setText(escapeHtml(text));
                message.setParseMode("HTML");
                message.setReplyMarkup(
                        createReviewKeyboard(complaint.getId()));

                execute(message);
            }

        } catch (SQLException | TelegramApiException e) {
            System.out.println(
                    "Ошибка получения жалоб: " + e.getMessage());

            sendText(chatId,
                    "Не удалось загрузить список жалоб.");
        }
    }

    private InlineKeyboardMarkup createReviewKeyboard(
            int complaintId
    ) {

        InlineKeyboardButton button =
                new InlineKeyboardButton();

        button.setText("✅ Рассмотрено");
        button.setCallbackData("review:" + complaintId);

        List<InlineKeyboardButton> row = new ArrayList<>();
        row.add(button);

        List<List<InlineKeyboardButton>> keyboard =
                new ArrayList<>();

        keyboard.add(row);

        InlineKeyboardMarkup markup =
                new InlineKeyboardMarkup();

        markup.setKeyboard(keyboard);

        return markup;
    }

    // ================= СОХРАНЕНИЕ ЖАЛОБ =================

    private void saveComplaint(
            String userId,
            String chatId,
            String comment
    ) {

        ComplaintDraft draft =
                pendingComplaints.get(userId);

        if (draft == null) {
            return;
        }

        try {
            database.addComplaint(
                    userId,
                    draft.questionIndex,
                    draft.questionText,
                    comment);

            pendingComplaints.remove(userId);

            sendText(chatId,
                    "✅ Спасибо! Твоя жалоба сохранена.\n"
                            + "Мы обязательно её рассмотрим.");

        } catch (SQLException e) {
            System.out.println(
                    "Ошибка сохранения жалобы: " + e.getMessage());

            sendText(chatId,
                    "Не удалось сохранить жалобу. "
                            + "Попробуй отправить комментарий ещё раз.");
        }
    }

    // ================= ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ =================

    private void recordActivity(
            String userId,
            String chatId,
            String displayName,
            String username
    ) {

        try {
            database.recordActivity(
                    userId,
                    chatId,
                    displayName,
                    username);
        } catch (SQLException e) {
            System.out.println(
                    "Ошибка сохранения активности пользователя: "
                            + e.getMessage());
        }
    }

    private String getDisplayName(Update update) {

        if (update.getMessage() == null
                || update.getMessage().getFrom() == null) {
            return null;
        }

        var user = update.getMessage().getFrom();

        String firstName = user.getFirstName();
        String lastName = user.getLastName();

        String displayName = "";

        if (firstName != null && !firstName.isBlank()) {
            displayName = firstName;
        }

        if (lastName != null && !lastName.isBlank()) {
            if (!displayName.isEmpty()) {
                displayName += " ";
            }
            displayName += lastName;
        }

        if (displayName.isBlank()) {
            displayName = user.getUserName();
        }

        return displayName;
    }

    private String getDisplayName(CallbackQuery callback) {

        if (callback.getFrom() == null) {
            return null;
        }

        var user = callback.getFrom();

        String firstName = user.getFirstName();
        String lastName = user.getLastName();

        String displayName = "";

        if (firstName != null && !firstName.isBlank()) {
            displayName = firstName;
        }

        if (lastName != null && !lastName.isBlank()) {
            if (!displayName.isEmpty()) {
                displayName += " ";
            }
            displayName += lastName;
        }

        if (displayName.isBlank()) {
            displayName = user.getUserName();
        }

        return displayName;
    }

    // Ник пользователя (@username) в нижнем регистре
    private String getUserName(Update update) {

        if (update.getMessage() == null
                || update.getMessage().getFrom() == null) {
            return null;
        }

        String userName = update.getMessage().getFrom().getUserName();

        if (userName == null || userName.isBlank()) {
            return null;
        }

        return userName.toLowerCase().trim();
    }

    private String getUserName(CallbackQuery callback) {

        if (callback.getFrom() == null) {
            return null;
        }

        String userName = callback.getFrom().getUserName();

        if (userName == null || userName.isBlank()) {
            return null;
        }

        return userName.toLowerCase().trim();
    }

    private void sendText(String chatId, String text) {

        SendMessage message = new SendMessage();
        message.setChatId(chatId);
        message.setText(escapeHtml(text));
        message.setParseMode("HTML");

        try {
            execute(message);
        } catch (TelegramApiException e) {
            System.out.println(
                    "Ошибка отправки сообщения: " + e.getMessage());
        }
    }

    private void sendHtmlText(String chatId, String text) {

        SendMessage message = new SendMessage();
        message.setChatId(chatId);
        message.setText(text);
        message.setParseMode("HTML");

        try {
            execute(message);
        } catch (TelegramApiException e) {
            System.out.println(
                    "Ошибка отправки HTML-сообщения: " + e.getMessage());
        }
    }

    // ================= НАПОМИНАНИЯ =================

    public void sendReminderMessage(String chatId)
            throws TelegramApiException {

        SendMessage message = new SendMessage();
        message.setChatId(chatId);
        message.setText(
                "👋 Привет! 😊 Давно тебя не было в нашей викторине.\n\n"
                        + "📚 Возвращайся и продолжай проверять свои знания!\n"
                        + "🧠 Новые вопросы уже ждут тебя."
        );

        execute(message);
    }

    // ================= ЧЕРНОВИК ЖАЛОБЫ =================

    private static class ComplaintDraft {

        private final int questionIndex;
        private final String questionText;

        public ComplaintDraft(
                int questionIndex,
                String questionText
        ) {
            this.questionIndex = questionIndex;
            this.questionText = questionText;
        }
    }

    // ================= ДАННЫЕ БОТА =================

    @Override
    public String getBotUsername() {
        return botUsername;
    }


}
