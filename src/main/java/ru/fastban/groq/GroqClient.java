package ru.fastban.groq;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ru.fastban.chat.ChatEntry;
import ru.fastban.config.ServerProfile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Асинхронный клиент Groq API (OpenAI-совместимый chat/completions).
 * Основная модель — llama-3.3-70b-versatile, при ошибке/429 — fallback llama-3.1-8b-instant.
 */
public final class GroqClient {
    public static final String ENDPOINT = "https://api.groq.com/openai/v1/chat/completions";
    public static final String MODELS_ENDPOINT = "https://api.groq.com/openai/v1/models";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private final Gson gson = new Gson();

    public CompletableFuture<GroqResult> analyze(ServerProfile profile, String targetLine, List<ChatEntry> context,
                                                 String apiKey, String model, String fallbackModel) {
        String systemPrompt = buildSystemPrompt(profile);
        String userPrompt = buildUserPrompt(targetLine, context);
        String primary = model == null || model.isBlank() ? "llama-3.3-70b-versatile" : model.trim();
        String fallback = fallbackModel == null ? "" : fallbackModel.trim();

        CompletableFuture<GroqResult> firstAttempt = this.requestCompletion(apiKey, primary, systemPrompt, userPrompt)
                .thenApply(GroqClient::parseResult);
        return firstAttempt.handle((result, error) -> {
            if (error == null) {
                return CompletableFuture.completedFuture(result);
            }
            if (!fallback.isEmpty() && !fallback.equals(primary)) {
                // Повторяем на запасной модели при любой ошибке: сеть, 429, 5xx, невалидный JSON.
                return this.requestCompletion(apiKey, fallback, systemPrompt, userPrompt)
                        .thenApply(GroqClient::parseResult);
            }
            return CompletableFuture.<GroqResult>failedFuture(unwrap(error));
        }).thenCompose(future -> future);
    }

    /** Проверка ключа: GET /models, замер задержки и наличия выбранной модели. */
    public CompletableFuture<KeyTestResult> testKey(String apiKey, String model) {
        long start = System.nanoTime();
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(MODELS_ENDPOINT))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer " + (apiKey == null ? "" : apiKey.trim()))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
        } catch (Exception e) {
            return CompletableFuture.completedFuture(new KeyTestResult(false, -1, 0L,
                    "Некорректный ключ: недопустимые символы", false));
        }
        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, error) -> {
                    long ms = (System.nanoTime() - start) / 1_000_000L;
                    if (error != null) {
                        return new KeyTestResult(false, -1, ms,
                                "Нет соединения с Groq: " + shorten(rootCause(error), 90), false);
                    }
                    int code = response.statusCode();
                    if (code == 200) {
                        String wanted = model == null ? "" : model.trim();
                        boolean modelMissing = false;
                        if (!wanted.isEmpty()) {
                            String body = response.body() == null ? "" : response.body();
                            modelMissing = !body.contains("\"" + wanted + "\"");
                        }
                        String message = "Ключ работает · " + ms + " мс"
                                + (modelMissing ? " · модель «" + wanted + "» не найдена в списке" : "");
                        return new KeyTestResult(true, 200, ms, message, modelMissing);
                    }
                    String detail = extractError(response.body());
                    String base = switch (code) {
                        case 401 -> "Неверный ключ (401)";
                        case 403 -> "Доступ запрещён (403)";
                        case 429 -> "Превышен лимит запросов (429)";
                        default -> "Ошибка HTTP " + code;
                    };
                    String message = base + (detail.isEmpty() ? "" : ": " + detail) + " · " + ms + " мс";
                    return new KeyTestResult(false, code, ms, message, false);
                });
    }

    private CompletableFuture<String> requestCompletion(String apiKey, String model, String systemPrompt, String userPrompt) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", 0.1);
        body.addProperty("max_tokens", 800);
        JsonObject responseFormat = new JsonObject();
        responseFormat.addProperty("type", "json_object");
        body.add("response_format", responseFormat);

        JsonArray messages = new JsonArray();
        messages.add(message("system", systemPrompt));
        messages.add(message("user", userPrompt));
        body.add("messages", messages);

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(ENDPOINT))
                    .timeout(Duration.ofSeconds(40))
                    .header("Authorization", "Bearer " + (apiKey == null ? "" : apiKey.trim()))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(this.gson.toJson(body), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new IllegalStateException("Некорректный API-ключ: проверь, что он скопирован без пробелов и переносов"));
        }

        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    int code = response.statusCode();
                    if (code != 200) {
                        throw new GroqHttpException(code, extractError(response.body()));
                    }
                    return parseContent(response.body());
                });
    }

    private static JsonObject message(String role, String content) {
        JsonObject obj = new JsonObject();
        obj.addProperty("role", role);
        obj.addProperty("content", content);
        return obj;
    }

    private static String parseContent(String responseBody) {
        try {
            JsonElement parsed = JsonParser.parseString(responseBody);
            if (!parsed.isJsonObject()) {
                throw new IllegalStateException("Ответ Groq имеет неожиданный формат");
            }
            JsonObject root = parsed.getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.isEmpty()) {
                throw new IllegalStateException("Пустой ответ Groq (нет choices)");
            }
            JsonObject choice = choices.get(0).getAsJsonObject();
            JsonElement messageElement = choice.get("message");
            if (messageElement == null || !messageElement.isJsonObject()) {
                throw new IllegalStateException("В ответе Groq нет message");
            }
            JsonElement content = messageElement.getAsJsonObject().get("content");
            if (content == null || content.isJsonNull()) {
                throw new IllegalStateException("Пустой ответ модели");
            }
            return content.getAsString();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Не удалось разобрать ответ Groq: " + e.getMessage());
        }
    }

    private static String extractError(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (parsed.isJsonObject()) {
                JsonElement error = parsed.getAsJsonObject().get("error");
                if (error != null && error.isJsonObject()) {
                    JsonElement message = error.getAsJsonObject().get("message");
                    if (message != null && message.isJsonPrimitive()) {
                        return shorten(message.getAsString(), 160);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return shorten(body, 120);
    }

    private static GroqResult parseResult(String content) {
        JsonObject root = extractJsonObject(content);
        if (root == null) {
            throw new IllegalStateException("Groq вернул не-JSON: " + shorten(content == null ? "" : content, 140));
        }
        if (!optBoolean(root, "violation")) {
            return GroqResult.clean();
        }
        String nick = optString(root, "nick");
        String type = optString(root, "type");
        String duration = optString(root, "duration");
        String rule = optString(root, "rule");
        List<String> triggers = optStringList(root, "triggers");
        String reason = optString(root, "reason");
        String command = optString(root, "command");
        if (reason.isEmpty()) {
            reason = "не указана";
        }
        return new GroqResult(true, nick, type, duration, rule, triggers, reason, command);
    }

    /** Достаёт JSON-объект из ответа модели, снимая markdown-обёртки ```json ... ```. */
    static JsonObject extractJsonObject(String content) {
        if (content == null) {
            return null;
        }
        String s = content.trim();
        int fenceStart = s.indexOf("```");
        if (fenceStart >= 0) {
            int lineEnd = s.indexOf('\n', fenceStart);
            int fenceEnd = s.indexOf("```", fenceStart + 3);
            if (lineEnd > 0 && fenceEnd > lineEnd) {
                s = s.substring(lineEnd + 1, fenceEnd).trim();
            } else if (s.startsWith("```") && lineEnd > 0) {
                s = s.substring(lineEnd + 1).trim();
            }
        }
        int first = s.indexOf('{');
        int last = s.lastIndexOf('}');
        if (first < 0 || last <= first) {
            return null;
        }
        String json = s.substring(first, last + 1);
        try {
            JsonElement element = JsonParser.parseString(json);
            return element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String optString(JsonObject obj, String key) {
        JsonElement element = obj.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return "";
        }
        return element.getAsString().trim();
    }

    private static boolean optBoolean(JsonObject obj, String key) {
        JsonElement element = obj.get(key);
        if (element == null || element.isJsonNull()) {
            return false;
        }
        try {
            if (element.isJsonPrimitive()) {
                if (element.getAsJsonPrimitive().isBoolean()) {
                    return element.getAsBoolean();
                }
                return "true".equalsIgnoreCase(element.getAsString().trim());
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static List<String> optStringList(JsonObject obj, String key) {
        List<String> result = new ArrayList<>();
        JsonElement element = obj.get(key);
        if (element == null || element.isJsonNull()) {
            return result;
        }
        if (element.isJsonArray()) {
            for (JsonElement item : element.getAsJsonArray()) {
                if (item != null && item.isJsonPrimitive()) {
                    String value = item.getAsString().trim();
                    if (!value.isEmpty()) {
                        result.add(value);
                    }
                }
            }
        } else if (element.isJsonPrimitive()) {
            String value = element.getAsString().trim();
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    private static String buildSystemPrompt(ServerProfile profile) {
        String name = profile.profileName == null ? "" : profile.profileName;
        String mute = blankTo(profile.muteCommand, "/tempmute {nick} {duration} {rule}");
        String ban = blankTo(profile.banCommand, "/tempban {nick} {duration} {rule}");
        String rules = profile.rulesText == null ? "" : profile.rulesText.trim();
        return """
                Ты — FastBan, помощник модератора сервера Minecraft. Ты проверяешь ОДНО сообщение чата на нарушение правил сервера "%s" с учётом последних сообщений как контекста.

                Правила сервера и сроки наказаний:
                %s

                Шаблоны команд сервера:
                - мут: %s
                - бан: %s

                Что считать нарушением:
                - прямые оскорбления, мат, угрозы, провокации, токсичность, реклама, спам, обман, разжигание конфликтов и всё, что запрещено правилами выше;
                - завуалированные нарушения: слова, разбитые пробелами, точками или символами ("д у р а к"), заменённые цифрами или латиницей ("мq", "xуй"), написанные с опечатками. Восстанавливай смысл и учитывай контекст переписки.

                Формат ответа — СТРОГО один валидный JSON-объект, без markdown, без ``` и без пояснений вокруг:
                {"violation": true, "nick": "НикИгрока", "type": "mute", "duration": "30m", "rule": "2.1", "triggers": ["точный кусок из сообщения", "ещё триггер"], "reason": "Короткое пояснение, почему это нарушает правило"}

                Требования к полям:
                - violation: true или false.
                - type: "mute" или "ban" — по правилам и срокам сервера.
                - duration: срок из правил в коротком виде: 10m, 30m, 1h, 2h, 7d, 14d, 30d, permanent.
                - rule: номер пункта правил (например "2.1").
                - triggers: ОБЯЗАТЕЛЬНО конкретные слова, словосочетания или фразы ПРЯМО ИЗ ПРОВЕРЯЕМОГО СООБЩЕНИЯ (включая искажённые и завуалированные куски вроде "д у р а к" или "мq"), из-за которых сработало правило. Если нарушение контекстное и одного конкретного слова нет — наиболее показательная фраза или ключевой оборот из сообщения. Не пересказывай и не придумывай слова, которых нет в сообщении.
                - reason: коротко по-русски, почему это нарушение.
                - nick: ник нарушителя из сообщения (до двоеточия или скобок), без префиксов.
                - Никаких дополнительных полей не добавляй: команду наказания мод соберёт сам по шаблонам сервера.

                Если нарушений нет — верни ровно: {"violation": false, "triggers": [], "reason": "Нарушений не обнаружено"}
                """.formatted(name, rules, mute, ban);
    }

    private static String buildUserPrompt(String targetLine, List<ChatEntry> context) {
        StringBuilder sb = new StringBuilder();
        sb.append("Проверяемое сообщение:\n").append(targetLine == null ? "" : targetLine).append("\n\n");
        if (context != null && !context.isEmpty()) {
            sb.append("Последние сообщения чата (контекст, от старых к новым):\n");
            int index = 1;
            for (ChatEntry entry : context) {
                sb.append(index++).append(". ").append(entry.formatted()).append('\n');
            }
        } else {
            sb.append("Контекста нет — это первое сообщение.\n");
        }
        sb.append("\nОпредели, есть ли нарушение правил, и верни только JSON.");
        return sb.toString();
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while ((current instanceof CompletionException || current.getClass().getName().endsWith("CompletionException"))
                && current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private static String rootCause(Throwable error) {
        Throwable current = unwrap(error);
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }

    private static String shorten(String text, int max) {
        if (text == null) {
            return "";
        }
        String oneLine = text.replace('\n', ' ').replace('\r', ' ').trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }

    /** HTTP-ошибка Groq с человекочитаемым описанием. */
    public static final class GroqHttpException extends RuntimeException {
        private final int statusCode;

        public GroqHttpException(int statusCode, String detail) {
            super(describe(statusCode, detail));
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return this.statusCode;
        }

        private static String describe(int code, String detail) {
            String base = switch (code) {
                case 400 -> "некорректный запрос (400)";
                case 401 -> "неверный API-ключ (401)";
                case 403 -> "доступ запрещён (403)";
                case 404 -> "модель недоступна (404)";
                case 413 -> "слишком длинный запрос (413)";
                case 429 -> "превышен лимит запросов (429)";
                case 500, 502, 503 -> "сервер Groq временно недоступен (" + code + ")";
                default -> "ошибка HTTP " + code;
            };
            return detail == null || detail.isBlank() ? base : base + ": " + detail;
        }
    }
}
