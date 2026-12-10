
package com.practice.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;

public class DeepSeekClient {

    // ================= НАСТРОЙКИ =================

    // Telegram-сообщение должно умещаться в 2000 символов
    private static final int MAX_ANSWER_LENGTH = 2000;

    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    private final String apiKey;
    private final String endpoint;
    private final String model;
    private final double temperature;
    private final int maxRetries;
    private final long retryDelayMs;
    private final Duration requestTimeout;

    private final String systemPrompt;

    public DeepSeekClient(Properties properties, ProfileLoader profileLoader) {

        this.systemPrompt = profileLoader.getProfile();
        this.apiKey = properties.getProperty("deepseek.api.key");
        this.endpoint = properties.getProperty(
                "deepseek.base.url",
                "https://api.deepseek.com/chat/completions"
        );
        this.model = properties.getProperty(
                "deepseek.model",
                "deepseek-chat"
        );
        this.temperature = Double.parseDouble(
                properties.getProperty("deepseek.temperature", "0.7")
        );
        this.maxRetries = Integer.parseInt(
                properties.getProperty("deepseek.max.retries", "3")
        );
        this.retryDelayMs = Long.parseLong(
                properties.getProperty("deepseek.retry.delay.ms", "1000")
        );
        this.requestTimeout = Duration.ofSeconds(Long.parseLong(
                properties.getProperty("deepseek.timeout.seconds", "60")
        ));
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    // ================= ЗАПРОС К НЕЙРОСЕТИ =================

    // Отправляем тему и вопрос, возвращаем ответ до 2000 символов
    public String getAnswer(String topicTitle, String question) {

        String payload = buildPayload(topicTitle, question);

        for (int attempt = 1; ; attempt++) {

            try {
                HttpRequest request = HttpRequest
                        .newBuilder(URI.create(endpoint))
                        .timeout(requestTimeout)
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + apiKey)
                        .POST(HttpRequest.BodyPublishers.ofString(
                                payload,
                                StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> response = http.send(
                        request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );

                int status = response.statusCode();

                if (status >= 200 && status < 300) {
                    return limitAnswerLength(parseAnswer(response.body()));
                }

                // Ошибки клиента не повторяем
                if (status == 400 || status == 401 || status == 402
                        || status == 403 || status == 422) {
                    throw new IllegalStateException(
                            "DeepSeek отклонил запрос (HTTP " + status
                                    + "): " + response.body());
                }

                // Слишком много запросов и ошибки сервера повторяем
                if ((status == 429 || status >= 500) && attempt < maxRetries) {

                    long delay = applyRetryAfter(
                            response,
                            retryDelayMs * attempt
                    );

                    System.out.println("DeepSeek вернул HTTP " + status
                            + ". Повтор через " + delay + " мс (попытка "
                            + attempt + "/" + maxRetries + ")");
                    Thread.sleep(delay);
                    continue;
                }

                throw new IllegalStateException(
                        "DeepSeek вернул HTTP " + status + ": " + response.body());

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(
                        "Запрос к DeepSeek прерван", e);

            } catch (IOException e) {
                if (attempt < maxRetries) {
                    System.out.println(
                            "Сетевая ошибка при обращении к DeepSeek ("
                                    + e.getMessage() + "). Повтор "
                                    + attempt + "/" + maxRetries);
                    try {
                        Thread.sleep(retryDelayMs * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(
                                "Запрос к DeepSeek прерван", ie);
                    }
                    continue;
                }
                throw new IllegalStateException(
                        "DeepSeek недоступен после " + maxRetries
                                + " попыток", e);
            }
        }
    }

    // ================= СБОРКА ЗАПРОСА =================

    String buildPayload(String topicTitle, String question) {

        ObjectNode root = mapper.createObjectNode();
        root.put("model", model);
        root.put("temperature", temperature);

        ArrayNode messages = root.putArray("messages");

        ObjectNode system = messages.addObject();
        system.put("role", "system");
        system.put("content", systemPrompt);

        ObjectNode user = messages.addObject();
        user.put("role", "user");
        user.put("content", formatUserMessage(topicTitle, question));

        return root.toString();
    }

    private String formatUserMessage(String topicTitle, String question) {

        if (topicTitle == null || topicTitle.isBlank()) {
            return question;
        }

        return "Тема: " + topicTitle + "\n\n" + question;
    }

    // ================= РАЗБОР ОТВЕТА =================

    private String parseAnswer(String body) {

        try {
            JsonNode root = mapper.readTree(body);
            JsonNode content = root.path("choices")
                    .path(0)
                    .path("message")
                    .path("content");

            if (content.isMissingNode() || content.isNull()) {
                throw new IllegalStateException(
                        "В ответе DeepSeek нет choices[0].message.content: "
                                + body);
            }

            return content.asText().trim();

        } catch (IOException e) {
            throw new IllegalStateException(
                    "Не удалось разобрать ответ DeepSeek: " + body, e);
        }
    }

    // Ограничиваем ответ, чтобы сообщение помещалось в Telegram
    String limitAnswerLength(String answer) {

        if (answer == null || answer.length() <= MAX_ANSWER_LENGTH) {
            return answer;
        }

        String cut = answer.substring(0, MAX_ANSWER_LENGTH);

        int lastSentence = Math.max(cut.lastIndexOf('.'), cut.lastIndexOf('!'));
        lastSentence = Math.max(lastSentence, cut.lastIndexOf('?'));

        if (lastSentence > MAX_ANSWER_LENGTH / 2) {
            return cut.substring(0, lastSentence + 1);
        }

        return cut;
    }

    // Учитываем заголовок Retry-After, если сервер его прислал
    private long applyRetryAfter(
            HttpResponse<String> response,
            long fallbackDelay
    ) {

        String retryAfter = response.headers()
                .firstValue("Retry-After")
                .orElse(null);

        if (retryAfter != null && retryAfter.matches("\\d+")) {
            return Long.parseLong(retryAfter) * 1000L;
        }

        return fallbackDelay;
    }
}
