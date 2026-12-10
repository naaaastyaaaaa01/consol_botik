

package com.practice.ai;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class DeepSeekClientTest {

    // Собираем клиент с настройками по умолчанию
    private DeepSeekClient createClient() {
        return new DeepSeekClient(new Properties(), new ProfileLoader());
    }

    // 1. В запрос попадают системный промпт и тема с вопросом
    @Test
    void payloadContainsTopicAndQuestion() {
        DeepSeekClient client = createClient();

        String payload = client.buildPayload(
                "Матрицы",
                "Чему равен определитель произведения матриц?"
        );

        assertTrue(payload.contains("system"));
        assertTrue(payload.contains("Тема: Матрицы"));
        assertTrue(payload.contains(
                "Чему равен определитель произведения матриц?"));
    }

    // 2. Без темы в сообщении пользователя остаётся только вопрос
    @Test
    void payloadWithoutTopicContainsQuestion() {
        DeepSeekClient client = createClient();

        String payload = client.buildPayload(
                null,
                "Что такое ранг матрицы?"
        );

        assertTrue(payload.contains(
                "\"content\":\"Что такое ранг матрицы?\""));
    }

    // 3. Короткий ответ не обрезается
    @Test
    void shortAnswerStaysAsIs() {
        DeepSeekClient client = createClient();

        assertEquals("Привет!", client.limitAnswerLength("Привет!"));
    }

    // 4. Длинный ответ обрезается до 2000 символов
    // по концу предложения
    @Test
    void longAnswerIsCutToLimit() {
        DeepSeekClient client = createClient();

        String longAnswer = "Длинное предложение. ".repeat(300);

        String result = client.limitAnswerLength(longAnswer);

        assertTrue(result.length() <= 2000);
        assertTrue(result.endsWith("."));
    }
}
