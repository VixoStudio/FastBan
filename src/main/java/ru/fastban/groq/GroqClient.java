package ru.fastban.groq;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ru.fastban.chat.ChatEntry;
import ru.fastban.command.CommandTemplate;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.LlmProvider;
import ru.fastban.config.ServerProfile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * Асинхронный клиент Groq API (OpenAI-совместимый chat/completions).
 * Основная модель и запасная задаются в настройках; при устаревшей модели
 * мод подсказывает доступную из GET /models прямо в окне API-ключа.
 */
public final class GroqClient {
    public static final String ENDPOINT = "https://api.groq.com/openai/v1/chat/completions";
    public static final String MODELS_ENDPOINT = "https://api.groq.com/openai/v1/models";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    private final Gson gson = new Gson();

    public CompletableFuture<LlmOutcome<GroqResult>> analyze(ServerProfile profile, String targetLine,
                                                              List<ChatEntry> context,
                                                              String apiKey, String model, String fallbackModel,
                                                              LlmProvider provider, FastBanConfig settings) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        String systemPrompt = buildSystemPromptCached(profile, p);
        String userPrompt = buildUserPrompt(targetLine, context);
        String primary = model == null || model.isBlank() ? p.defaultModel : model.trim();
        String fallback = fallbackModel == null || fallbackModel.isBlank() ? p.defaultFallbackModel : fallbackModel.trim();
        List<String> candidates = candidates(primary, fallback, p);

        return this.requestParsed(apiKey, candidates, systemPrompt, userPrompt,
                0.1, 800, p, GroqClient::parseResult)
                .thenApply(outcome -> new LlmOutcome<>(
                        RuleMatcher.applyAnalysis(outcome.value(), profile, targetLine,
                                RuleMatcher.Options.from(settings)),
                        outcome.provider(), outcome.model()));
    }

    /**
     * Свободный вопрос по правилам профиля с многоходовым диалогом.
     * Модель сама решает, нужен ли уточняющий вопрос (например, «какие именно читы?»),
     * и только потом оценивает срок и пункт правил.
     */
    public CompletableFuture<LlmOutcome<AskResult>> ask(ServerProfile profile, List<AiTurn> history, String question,
                                                        String apiKey, String model, String fallbackModel,
                                                        LlmProvider provider, FastBanConfig settings) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        String systemPrompt = buildAskSystemPromptCached(profile, p);
        String userPrompt = buildAskUserPrompt(history, question);
        String primary = model == null || model.isBlank() ? p.defaultModel : model.trim();
        String fallback = fallbackModel == null || fallbackModel.isBlank() ? p.defaultFallbackModel : fallbackModel.trim();
        List<String> candidates = candidates(primary, fallback, p);

        return this.requestParsed(apiKey, candidates, systemPrompt, userPrompt,
                0.2, 900, p, GroqClient::parseAskResult)
                .thenApply(outcome -> new LlmOutcome<>(
                        RuleMatcher.applyAsk(outcome.value(), profile, history, question,
                                RuleMatcher.Options.from(settings)),
                        outcome.provider(), outcome.model()));
    }

    /**
     * Порядок моделей внутри одного провайдера: основная из конфига → запасная →
     * бесплатная/лёгкая по умолчанию → запасная по умолчанию. Это лечит конфиги,
     * где сохранена старая или платная модель (например, glm-5.3-flashx), молча
     * переходя к рабочей бесплатной без отказа всего провайдера.
     */
    private static List<String> candidates(String primary, String fallback, LlmProvider p) {
        if (p == LlmProvider.AIHORDE) {
            String only = primary == null || primary.isBlank() ? p.defaultModel : primary.trim();
            return List.of(only);
        }
        List<String> out = new ArrayList<>();
        // У OVH часть популярных моделей часто отдаёт 429, поэтому перебираем несколько
        // заведомо рабочих бесплатных моделей, а не только одну основную/запасную.
        String[] raw = p == LlmProvider.OVH
                ? new String[]{primary, fallback, "Meta-Llama-3_3-70B-Instruct", "Qwen3.8-27B",
                        "nemotron3-nano-30b", "laguna-xs-2.1", p.defaultModel, p.defaultFallbackModel}
                : new String[]{primary, fallback, p.defaultModel, p.defaultFallbackModel};
        for (String value : raw) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String trimmed = value.trim();
            boolean duplicate = false;
            for (String existing : out) {
                if (existing.equalsIgnoreCase(trimmed)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                out.add(trimmed);
            }
        }
        return out;
    }

    /** Перебирает модели одного провайдера, пока одна не ответит валидным JSON. */
    private <T> CompletableFuture<LlmOutcome<T>> requestParsed(String apiKey, List<String> candidates,
                                                                String systemPrompt, String userPrompt,
                                                                double temperature, int maxTokens, LlmProvider p,
                                                                java.util.function.Function<String, T> parser) {
        return this.requestCandidate(apiKey, candidates, 0, systemPrompt, userPrompt, temperature, maxTokens, p, parser);
    }

    private <T> CompletableFuture<LlmOutcome<T>> requestCandidate(String apiKey, List<String> candidates, int index,
                                                                  String systemPrompt, String userPrompt,
                                                                  double temperature, int maxTokens, LlmProvider p,
                                                                  java.util.function.Function<String, T> parser) {
        if (index >= candidates.size()) {
            return CompletableFuture.failedFuture(new IllegalStateException("Нет доступных моделей у " + p.label));
        }
        String model = candidates.get(index);
        return this.requestJson(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens, p)
                .thenApply(completion -> {
                    T parsed = parser.apply(completion.content());
                    String actualModel = completion.model() == null || completion.model().isBlank()
                            ? model : completion.model();
                    return new LlmOutcome<>(parsed, p, actualModel);
                })
                .handle((result, error) -> {
                    if (error == null) {
                        return CompletableFuture.completedFuture(result);
                    }
                    if (index + 1 < candidates.size()) {
                        return this.requestCandidate(apiKey, candidates, index + 1, systemPrompt, userPrompt,
                                temperature, maxTokens, p, parser);
                    }
                    return CompletableFuture.<LlmOutcome<T>>failedFuture(unwrap(error));
                })
                .thenCompose(future -> future);
    }

    /**
     * Строгий JSON-режим с автопереключателем: если модель не приняла response_format=json_object
     * или max_tokens (400 с упоминанием поля), повторяем тот же запрос без этого поля.
     */
    private CompletableFuture<Completion> requestJson(String apiKey, String model, String systemPrompt, String userPrompt,
                                                      double temperature, int maxTokens, LlmProvider provider) {
        return this.requestJson(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens, provider, true, true);
    }

    private CompletableFuture<Completion> requestJson(String apiKey, String model, String systemPrompt,
                                                      String userPrompt, double temperature, int maxTokens,
                                                      LlmProvider provider, boolean jsonMode, boolean includeMaxTokens) {
        return this.requestCompletion(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens,
                        jsonMode, includeMaxTokens, provider)
                .handle((content, error) -> {
                    if (error == null) {
                        return CompletableFuture.completedFuture(content);
                    }
                    Throwable cause = unwrap(error);
                    String message = cause.getMessage() == null ? "" : cause.getMessage().toLowerCase(Locale.ROOT);
                    if (cause instanceof GroqHttpException http && http.statusCode() == 400 && jsonMode) {
                        if (includeMaxTokens && (message.contains("max_tokens") || message.contains("max_completion_tokens"))) {
                            return this.requestJson(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens,
                                    provider, jsonMode, false);
                        }
                        if (provider != LlmProvider.AIHORDE
                                && (message.contains("response_format") || message.contains("json"))) {
                            // Модель не поддерживает JSON-режим — повторяем без него.
                            return this.requestJson(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens,
                                    provider, false, includeMaxTokens);
                        }
                    }
                    if (cause instanceof GroqHttpException http && http.statusCode() == 400
                            && includeMaxTokens && (message.contains("max_tokens") || message.contains("max_completion_tokens"))) {
                        return this.requestJson(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens,
                                provider, jsonMode, false);
                    }
                    if (cause instanceof GroqHttpException http && http.statusCode() == 429
                            && provider == LlmProvider.LLM7) {
                        int waitSeconds = http.retryAfterSeconds();
                        if (waitSeconds >= 0 && waitSeconds <= 3) {
                            // LLM7 при коротком бёрсте отвечает «Too many requests, retry in 1 seconds» —
                            // ждём retry_after и один раз повторяем тот же запрос.
                            return CompletableFuture.supplyAsync(() -> "",
                                            CompletableFuture.delayedExecutor(waitSeconds + 1, TimeUnit.SECONDS))
                                    .thenCompose(ignored -> this.requestCompletion(apiKey, model, systemPrompt,
                                            userPrompt, temperature, maxTokens, jsonMode, includeMaxTokens, provider));
                        }
                    }
                    if (!(cause instanceof GroqHttpException)
                            && (message.contains("no bytes") || message.contains("connection reset")
                            || message.contains("broken") || message.isEmpty())) {
                        // Обрыв соединения без ответа (например «header parser received no bytes» у GLM) —
                        // повторяем тот же запрос один раз: серверы иногда рвут первое соединение.
                        return this.requestCompletion(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens,
                                jsonMode, includeMaxTokens, provider);
                    }
                    return CompletableFuture.<Completion>failedFuture(cause);
                })
                .thenCompose(future -> future);
    }

    /** Проверка ключа/соединения: GET /models провайдера, замер задержки и списка доступных текстовых моделей. */
    public CompletableFuture<KeyTestResult> testKey(String apiKey, String model, LlmProvider provider) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        long start = System.nanoTime();
        String key = cleanKey(apiKey);
        if (p == LlmProvider.LLM7) {
            // У LLM7 нет быстрого каталога /models: проверяем живым мини-запросом.
            return this.probeModel(key, p.defaultModel, p).thenApply(probeCode -> {
                long ms = (System.nanoTime() - start) / 1_000_000L;
                if (probeCode == 200) {
                    return new KeyTestResult(true, 200, ms,
                            "Сервис доступен · " + ms + " мс", false, List.of(p.defaultModel));
                }
                return new KeyTestResult(false, probeCode, ms,
                        describeHttpError(probeCode, p) + " · " + ms + " мс", false);
            });
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(p.modelsUrl))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .GET();
        if (!key.isEmpty()) {
            if (p == LlmProvider.GEMINI) {
                // Нативный каталог Google понимает только свой заголовок (не Bearer).
                builder.header("x-goog-api-key", key);
            } else {
                builder.header("Authorization", "Bearer " + key);
            }
        }
        HttpRequest request;
        try {
            request = builder.build();
        } catch (Exception e) {
            return CompletableFuture.completedFuture(new KeyTestResult(false, -1, 0L,
                    "Некорректный ключ: недопустимые символы", false));
        }
        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, error) -> {
                    long ms = (System.nanoTime() - start) / 1_000_000L;
                    if (error != null) {
                        return CompletableFuture.completedFuture(new KeyTestResult(false, -1, ms,
                                "Нет соединения с " + p.label + ": " + shorten(rootCause(error), 90), false));
                    }
                    int code = response.statusCode();
                    if (code == 200) {
                        List<String> textModels = p == LlmProvider.GEMINI
                                ? extractGeminiModels(response.body())
                                : extractTextModels(response.body(), p);
                        String wanted = model == null ? "" : model.trim();
                        boolean modelMissing = !wanted.isEmpty()
                                && (!textModels.isEmpty()
                                ? !textModels.contains(wanted)
                                : response.body() == null || !response.body().contains("\"" + wanted + "\""));
                        String message = (p.needsKey() ? "Ключ работает" : "Сервис доступен") + " · " + ms + " мс"
                                + (modelMissing ? " · модель «" + wanted + "» недоступна — подставлю доступную" : "");
                        if (p == LlmProvider.SAMBANOVA) {
                            // У SambaNova каталог /models отдаётся без авторизации, поэтому ключ
                            // проверяем живым мини-запросом к chat/completions.
                            return this.probeModel(key, p.defaultModel, p).thenApply(probeCode -> {
                                if (probeCode == 200) {
                                    return new KeyTestResult(true, 200, ms, message, modelMissing, textModels);
                                }
                                String base = describeHttpError(probeCode, p);
                                return new KeyTestResult(false, probeCode, ms, base + " · " + ms + " мс", false);
                            });
                        }
                        return CompletableFuture.completedFuture(
                                new KeyTestResult(true, 200, ms, message, modelMissing, textModels));
                    }
                    String detail = extractError(response.body());
                    String base = describeHttpError(code, p);
                    String message = base + (detail.isEmpty() ? "" : ": " + detail) + " · " + ms + " мс";
                    return CompletableFuture.completedFuture(new KeyTestResult(false, code, ms, message, false));
                })
                .thenCompose(future -> future);
    }

    /**
     * Авто-проба модели: отправляет крошечный запрос и возвращает HTTP-код.
     * 200 — модель рабочая; используется для автоподбора «чем легче, тем больше лимитов».
     */
    public CompletableFuture<Integer> probeModel(String apiKey, String model, LlmProvider provider) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        if (p == LlmProvider.AIHORDE) {
            try {
                HttpRequest ping = HttpRequest.newBuilder(URI.create(p.modelsUrl))
                        .timeout(Duration.ofSeconds(15))
                        .header("Accept", "application/json")
                        .header("apikey", "0000000000")
                        .header("Client-Agent", "FastBan:1.1.0:local")
                        .GET().build();
                return this.http.sendAsync(ping, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                        .handle((response, error) -> error != null ? -1 : response.statusCode());
            } catch (Exception e) {
                return CompletableFuture.completedFuture(-1);
            }
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", 0);
        if (!"glm".equals(p.id)) {
            body.addProperty("max_tokens", 8);
        } else if (model.startsWith("glm-4.5") || model.startsWith("glm-5")) {
            JsonObject thinking = new JsonObject();
            thinking.addProperty("type", "disabled");
            body.add("thinking", thinking);
        }
        JsonArray messages = new JsonArray();
        messages.add(message("user", "ping"));
        body.add("messages", messages);

        HttpRequest request;
        try {
            // У GLM бесплатная модель отвечает 30–65 секунд даже на «ping» — обычного
            // 20-секундного таймаута не хватает, и тест ошибочно считал её нерабочей.
            int probeTimeoutSec = "glm".equals(p.id) ? 130 : 20;
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(p.chatUrl))
                    .timeout(Duration.ofSeconds(probeTimeoutSec))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json");
            String key = cleanKey(apiKey);
            if (!key.isEmpty()) {
                builder.header("Authorization", "Bearer " + key);
            }
            request = builder.POST(HttpRequest.BodyPublishers.ofString(this.gson.toJson(body), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            return CompletableFuture.completedFuture(-1);
        }
        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, error) -> error != null ? -1 : response.statusCode());
    }

    /** Последовательная проба списка моделей: первой пробуется дефолтная (часто бесплатная и не всегда в списке),
     *  затем модели списка — возвращает первую, ответившую 200. */
    public CompletableFuture<String> probeFirstWorking(String apiKey, List<String> models, LlmProvider provider) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        if (p == LlmProvider.AIHORDE || p == LlmProvider.LLM7) {
            // AI Horde идёт через очередь, у LLM7 каталог недоступен: не тратим время на пробы.
            return CompletableFuture.completedFuture(p.defaultModel);
        }
        List<String> candidates = new ArrayList<>();
        if (p.defaultModel != null && !p.defaultModel.isBlank()) {
            candidates.add(p.defaultModel);
        }
        if (p.defaultFallbackModel != null && !p.defaultFallbackModel.isBlank()
                && !candidates.contains(p.defaultFallbackModel)) {
            candidates.add(p.defaultFallbackModel);
        }
        if (models != null) {
            for (String m : models) {
                if (!candidates.contains(m)) {
                    candidates.add(m);
                }
            }
        }
        return probeAt(apiKey, candidates.subList(0, Math.min(candidates.size(), 8)), 0, p);
    }

    private CompletableFuture<String> probeAt(String apiKey, List<String> candidates, int index, LlmProvider provider) {
        if (index >= candidates.size()) {
            return CompletableFuture.completedFuture(null);
        }
        return this.probeModel(apiKey, candidates.get(index), provider)
                .thenCompose(code -> code == 200
                        ? CompletableFuture.completedFuture(candidates.get(index))
                        : probeAt(apiKey, candidates, index + 1, provider));
    }

    /** Человекочитаемое описание HTTP-ошибки провайдера с подсказкой что делать. */
    static String describeHttpError(int code, LlmProvider provider) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        return switch (code) {
            case 401 -> p.needsKey()
                    ? "Неверный ключ (401) для " + p.label
                    : "Сервис " + p.label + " требует ключ (401)";
            case 403 -> "Доступ запрещён (403): " + p.label + " недоступен из этой сети";
            case 402 -> "Лимит " + p.label + " исчерпан (402)";
            case 404 -> "Модель или адрес недоступны (404)";
            case 429 -> "Лимит запросов (429)";
            default -> "Ошибка HTTP " + code;
        };
    }

    /** ID текстовых моделей из ответа GET /models провайдера (форматы data/models и корневой массив с name). */
    static List<String> extractTextModels(String body, LlmProvider provider) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            JsonArray items;
            if (parsed.isJsonObject()) {
                com.google.gson.JsonObject root = parsed.getAsJsonObject();
                items = root.getAsJsonArray("data");
                if (items == null) {
                    // Каталог GitHub Models и некоторые шлюзы отдают список в поле models.
                    items = root.getAsJsonArray("models");
                }
            } else if (parsed.isJsonArray()) {
                // AI Horde и некоторые шлюзы: корневой массив объектов с полем name.
                items = parsed.getAsJsonArray();
            } else {
                return List.of();
            }
            if (items == null || items.isEmpty()) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (JsonElement element : items) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                JsonElement id = obj.get("id");
                if (id == null || !id.isJsonPrimitive()) {
                    id = obj.get("name");
                }
                if (id == null || !id.isJsonPrimitive()) {
                    continue;
                }
                String name = id.getAsString();
                if (isTextModel(name)) {
                    out.add(name);
                }
            }
            out.sort((a, b) -> {
                int fa = freeRank(a);
                int fb = freeRank(b);
                if (fa != fb) {
                    return Integer.compare(fa, fb);
                }
                int ra = lightnessRank(a);
                int rb = lightnessRank(b);
                if (ra != rb) {
                    return Integer.compare(ra, rb);
                }
                return String.CASE_INSENSITIVE_ORDER.compare(a, b);
            });
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * Модели из нативного каталога Google Gemini: {"models":[{"name":"models/gemini-2.5-flash",
     * "supportedGenerationMethods":["generateContent", ...]}]}.
     */
    static List<String> extractGeminiModels(String body) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            if (!parsed.isJsonObject()) {
                return List.of();
            }
            JsonArray items = parsed.getAsJsonObject().getAsJsonArray("models");
            if (items == null || items.isEmpty()) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (JsonElement element : items) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                JsonElement nameEl = obj.get("name");
                if (nameEl == null || !nameEl.isJsonPrimitive()) {
                    continue;
                }
                String name = nameEl.getAsString();
                if (name.startsWith("models/")) {
                    name = name.substring("models/".length());
                }
                JsonElement methods = obj.get("supportedGenerationMethods");
                if (methods != null && methods.isJsonArray()) {
                    boolean canGenerate = false;
                    for (JsonElement m : methods.getAsJsonArray()) {
                        if (m != null && m.isJsonPrimitive() && "generateContent".equals(m.getAsString())) {
                            canGenerate = true;
                            break;
                        }
                    }
                    if (!canGenerate) {
                        continue;
                    }
                }
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.contains("embedding") || lower.contains("aqa") || lower.contains("imagen")
                        || lower.contains("veo") || lower.contains("tts") || lower.contains("audio")
                        || lower.contains("live") || lower.contains("learnlm")) {
                    continue;
                }
                out.add(name);
            }
            out.sort((a, b) -> {
                int ra = lightnessRank(a);
                int rb = lightnessRank(b);
                if (ra != rb) {
                    return Integer.compare(ra, rb);
                }
                return String.CASE_INSENSITIVE_ORDER.compare(a, b);
            });
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static int freeRank(String id) {
        // У OpenRouter бесплатные модели помечены суффиксом :free — их пробуем первыми.
        return id != null && id.toLowerCase(Locale.ROOT).endsWith(":free") ? 0 : 1;
    }

    private static boolean isTextModel(String id) {
        String lower = id == null ? "" : id.toLowerCase(Locale.ROOT);
        for (String excluded : new String[]{"whisper", "tts", "orpheus", "guard", "safety", "embed", "distil",
                "vision", "bge-", "-vl", "vl-", "transcribe", "speech", "translate", "summarise", "stable-diffusion",
                "solaria", "rerank", "olala",
                // Служебные модели NVIDIA NIM и каталога GitHub Models.
                "retriev", "moderation", "dall-e", "image", "video", "ocr", "caption", "clip", "cosmos",
                "sdxl", "sana", "flux", "lora", "bria", "usd", "nemoretriever"}) {
            if (lower.contains(excluded)) {
                return false;
            }
        }
        return true;
    }

    /**
     * «Лёгкость» модели для автоподбора: 0 — лёгкая/быстрая (mini/flash/fast/lite/small/младшие размеры),
     * 1 — остальные. Лёгкие идут первыми в списке автоподстановки: быстрее и экономнее по лимитам.
     */
    private static int lightnessRank(String id) {
        String lower = id == null ? "" : id.toLowerCase(Locale.ROOT);
        for (String light : new String[]{"mini", "flash", "fast", "lite", "small", "tiny", "air", "-7b", "-8b", "-9b", "-4b", "-3b", "nano", "instant"}) {
            if (lower.contains(light)) {
                return 0;
            }
        }
        return 1;
    }

    /** Содержимое ответа модели и фактическое имя модели, которая его вернула. */
    private record Completion(String content, String model) {
    }

    private CompletableFuture<Completion> requestCompletion(String apiKey, String model, String systemPrompt,
                                                             String userPrompt, double temperature, int maxTokens,
                                                             boolean jsonMode, boolean includeMaxTokens,
                                                             LlmProvider provider) {
        LlmProvider p = provider == null ? LlmProvider.GROQ : provider;
        if (p == LlmProvider.AIHORDE) {
            return this.requestAiHorde(apiKey, model, systemPrompt, userPrompt, temperature, maxTokens);
        }
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", temperature);
        if (!"glm".equals(p.id) && includeMaxTokens) {
            body.addProperty("max_tokens", maxTokens);
        }
        if ("glm".equals(p.id) && model != null && (model.startsWith("glm-4.5") || model.startsWith("glm-5"))) {
            // GLM 4.5+/5.x думает перед ответом - отключаем размышления для быстрых вердиктов.
            JsonObject thinking = new JsonObject();
            thinking.addProperty("type", "disabled");
            body.add("thinking", thinking);
        }
        if (jsonMode) {
            // Если модель/провайдер не принимает response_format, requestJson повторит запрос без него.
            JsonObject responseFormat = new JsonObject();
            responseFormat.addProperty("type", "json_object");
            body.add("response_format", responseFormat);
        }

        JsonArray messages = new JsonArray();
        messages.add(message("system", systemPrompt));
        messages.add(message("user", userPrompt));
        body.add("messages", messages);

        HttpRequest request;
        try {
            int completionTimeoutSec = "glm".equals(p.id) ? 150 : 60;
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(p.chatUrl))
                    .timeout(Duration.ofSeconds(completionTimeoutSec))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json");
            String key = cleanKey(apiKey);
            if (!key.isEmpty()) {
                builder.header("Authorization", "Bearer " + key);
            }
            request = builder.POST(HttpRequest.BodyPublishers.ofString(this.gson.toJson(body), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new IllegalStateException("Некорректный API-ключ: проверь, что он скопирован без пробелов и переносов"));
        }

        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    int code = response.statusCode();
                    if (code != 200) {
                        throw new GroqHttpException(code, extractError(response.body()),
                                code == 429 ? parseRetryAfterSeconds(response.body()) : -1);
                    }
                    return new Completion(parseContent(response.body()), model);
                });
    }

    /** Чистит ключ от пробелов, переносов, BOM и невидимых символов. */
    static String cleanKey(String apiKey) {
        return FastBanConfig.sanitizeKey(apiKey);
    }

    private static final String AI_HORDE_STATUS_URL = "https://aihorde.net/api/v2/generate/text/status/";
    private static final String AI_HORDE_AGENT = "FastBan:1.1.0:local";
    private static final int AI_HORDE_MAX_POLLS = 100;

    /** Асинхронная генерация AI Horde: POST задачи, затем опрос статуса до готовности. */
    private CompletableFuture<Completion> requestAiHorde(String apiKey, String model, String systemPrompt,
                                                         String userPrompt, double temperature, int maxTokens) {
        JsonObject params = new JsonObject();
        params.addProperty("max_length", Math.max(64, maxTokens));
        params.addProperty("max_context_length", 8192);
        params.addProperty("temperature", temperature);
        JsonArray stop = new JsonArray();
        stop.add("### Instruction:");
        stop.add("### Response:");
        stop.add("\n###");
        params.add("stop", stop);

        // Пустой список моделей = AI Horde сам выбирает любого доступного воркера.
        // Зашитые имена вроде koboldcpp/gemma-4-12B-it устаревают и оставляют задачу без воркера.
        JsonArray models = new JsonArray();

        JsonObject body = new JsonObject();
        body.addProperty("prompt", "### System:\n" + systemPrompt + "\n\n### Instruction:\n" + userPrompt
                + "\n\n### Response:\n");
        body.add("params", params);
        body.add("models", models);
        body.addProperty("trusted_workers", false);
        body.addProperty("slow_workers", true);

        String key = cleanKey(apiKey);
        if (key.isEmpty()) {
            key = "0000000000";
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(LlmProvider.AIHORDE.chatUrl))
                    .timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("apikey", key)
                    .header("Client-Agent", AI_HORDE_AGENT)
                    .POST(HttpRequest.BodyPublishers.ofString(this.gson.toJson(body), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new IllegalStateException("Некорректный запрос к AI Horde"));
        }
        String finalKey = key;
        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenCompose(response -> {
                    int code = response.statusCode();
                    if (code != 200 && code != 202) {
                        return CompletableFuture.failedFuture(new GroqHttpException(code, extractError(response.body())));
                    }
                    String id = parseAiHordeId(response.body());
                    if (id.isBlank()) {
                        return CompletableFuture.failedFuture(new IllegalStateException("AI Horde не вернул id задачи"));
                    }
                    return this.pollAiHorde(id, finalKey, model, 0);
                });
    }

    private static void addHordeModel(JsonArray models, String model) {
        if (model == null || model.isBlank()) {
            return;
        }
        String clean = model.trim();
        for (JsonElement existing : models) {
            if (existing != null && existing.isJsonPrimitive()
                    && existing.getAsString().equalsIgnoreCase(clean)) {
                return;
            }
        }
        models.add(clean);
    }

    private CompletableFuture<Completion> pollAiHorde(String id, String key, String requestedModel, int attempt) {
        if (attempt >= AI_HORDE_MAX_POLLS) {
            return CompletableFuture.failedFuture(new IllegalStateException("AI Horde: превышено время ожидания"));
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(AI_HORDE_STATUS_URL + id))
                    .timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/json")
                    .header("apikey", key)
                    .header("Client-Agent", AI_HORDE_AGENT)
                    .GET()
                    .build();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new IllegalStateException("AI Horde: некорректный id задачи"));
        }
        return this.http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenCompose(response -> {
                    int code = response.statusCode();
                    if (code != 200) {
                        return CompletableFuture.failedFuture(new GroqHttpException(code, extractError(response.body())));
                    }
                    String raw = response.body();
                    if (parseAiHordeFaulted(raw)) {
                        String message = parseAiHordeMessage(raw);
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "AI Horde: " + (message.isBlank() ? "задача не выполнена" : message)));
                    }
                    String text = parseAiHordeText(raw);
                    if (!text.isBlank()) {
                        String actualModel = parseAiHordeModel(raw);
                        if (actualModel.isBlank()) {
                            actualModel = requestedModel;
                        }
                        return CompletableFuture.completedFuture(new Completion(text, actualModel));
                    }
                    int next = attempt + 1;
                    String fallbackRequested = requestedModel;
                    return CompletableFuture.supplyAsync(() -> "",
                                    CompletableFuture.delayedExecutor(1500, TimeUnit.MILLISECONDS))
                            .thenCompose(ignored -> this.pollAiHorde(id, key, fallbackRequested, next));
                });
    }

    /** id задачи из ответа POST /generate/text/async. */
    static String parseAiHordeId(String body) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            if (parsed.isJsonObject()) {
                JsonElement id = parsed.getAsJsonObject().get("id");
                if (id != null && id.isJsonPrimitive()) {
                    return id.getAsString();
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    /** Готовый текст из ответа статуса AI Horde (generations[0].text), пусто — ещё не готово. */
    static String parseAiHordeText(String body) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            if (!parsed.isJsonObject()) {
                return "";
            }
            JsonObject root = parsed.getAsJsonObject();
            JsonElement done = root.get("done");
            if (done != null && done.isJsonPrimitive() && done.getAsJsonPrimitive().isBoolean() && !done.getAsBoolean()) {
                return "";
            }
            JsonElement gens = root.get("generations");
            if (gens != null && gens.isJsonArray() && !gens.getAsJsonArray().isEmpty()) {
                JsonElement first = gens.getAsJsonArray().get(0);
                if (first != null && first.isJsonObject()) {
                    JsonElement text = first.getAsJsonObject().get("text");
                    if (text != null && text.isJsonPrimitive()) {
                        return text.getAsString().trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    /** Имя модели, которая реально сгенерировала ответ AI Horde (generations[0].model). */
    static String parseAiHordeModel(String body) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            if (!parsed.isJsonObject()) {
                return "";
            }
            JsonElement gens = parsed.getAsJsonObject().get("generations");
            if (gens != null && gens.isJsonArray() && !gens.getAsJsonArray().isEmpty()) {
                JsonElement first = gens.getAsJsonArray().get(0);
                if (first != null && first.isJsonObject()) {
                    JsonElement model = first.getAsJsonObject().get("model");
                    if (model != null && model.isJsonPrimitive()) {
                        return model.getAsString().trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    static boolean parseAiHordeFaulted(String body) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            if (parsed.isJsonObject()) {
                JsonElement faulted = parsed.getAsJsonObject().get("faulted");
                return faulted != null && faulted.isJsonPrimitive() && faulted.getAsBoolean();
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    static String parseAiHordeMessage(String body) {
        try {
            JsonElement parsed = JsonParser.parseString(body == null ? "" : body);
            if (parsed.isJsonObject()) {
                JsonElement msg = parsed.getAsJsonObject().get("message");
                if (msg != null && msg.isJsonPrimitive()) {
                    return shorten(msg.getAsString(), 120);
                }
            }
        } catch (Exception ignored) {
        }
        return "";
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
                JsonObject root = parsed.getAsJsonObject();
                JsonElement error = root.get("error");
                if (error != null && error.isJsonObject()) {
                    JsonElement message = error.getAsJsonObject().get("message");
                    if (message != null && message.isJsonPrimitive()) {
                        return shorten(message.getAsString(), 160);
                    }
                }
                if (error != null && error.isJsonPrimitive()) {
                    return shorten(error.getAsString(), 160);
                }
                JsonElement message = root.get("message");
                if (message != null && message.isJsonPrimitive()) {
                    return shorten(message.getAsString(), 160);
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
        String explain = optString(root, "explain");
        if (explain.isEmpty()) {
            explain = optString(root, "assessment");
        }
        if (explain.isEmpty()) {
            explain = optString(root, "evaluation");
        }
        if (explain.isEmpty()) {
            explain = optString(root, "explanation");
        }
        if (reason.isEmpty()) {
            reason = "не указана";
        }
        return new GroqResult(true, nick, type, duration, rule, triggers, reason, command, explain);
    }

    static AskResult parseAskResult(String content) {
        JsonObject root = extractJsonObject(content);
        if (root == null) {
            throw new IllegalStateException("Groq вернул не-JSON: " + shorten(content == null ? "" : content, 140));
        }
        boolean needClarification = optBoolean(root, "needClarification");
        String question = optString(root, "question");
        String answer = optString(root, "answer");
        String actionRaw = optString(root, "action").toLowerCase(java.util.Locale.ROOT);
        String duration = optString(root, "duration");
        String rule = optString(root, "rule");
        String reason = optString(root, "reason");

        if (needClarification) {
            if (question.isEmpty()) {
                question = "Уточни, пожалуйста, детали вопроса.";
            }
            return new AskResult(true, question, "", "none", "", "", "");
        }
        if (answer.isEmpty()) {
            if (!question.isEmpty()) {
                return new AskResult(true, question, "", "none", "", "", "");
            }
            throw new IllegalStateException("Groq вернул пустой ответ на вопрос");
        }
        String action;
        String compactAction = actionRaw.replace("_", "").replace("-", "").replace(" ", "");
        if (compactAction.startsWith("ipban") || compactAction.startsWith("banip")
                || compactAction.contains("ipбан") || compactAction.contains("банпоip")) {
            action = "ipban";
        } else if (compactAction.startsWith("kick") || compactAction.contains("кик")) {
            action = "kick";
        } else if (compactAction.startsWith("warn") || compactAction.contains("варн")
                || compactAction.contains("предупрежд")) {
            action = "warn";
        } else if (compactAction.startsWith("ban") || compactAction.contains("бан")) {
            action = "ban";
        } else if (compactAction.startsWith("mute") || compactAction.startsWith("tempmute")
                || compactAction.contains("мут")) {
            action = "mute";
        } else {
            action = "none";
        }
        return new AskResult(false, "", answer, action, duration, rule, reason);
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

    /**
     * Максимум символов правил в системном промпте: длинные правила (например, 17k у крупного
     * сервера) раздувают запрос и упираются в лимиты провайдеров. Лишнее аккуратно сокращаем.
     */
    static final int MAX_RULES_CHARS = 9000;

    /**
     * Сокращает слишком длинные правила до maxChars: оставляет начало (большую часть)
     * и конец, вырезая середину по границам строк, с пометкой о сокращении.
     */
    static String limitRules(String rules, int maxChars) {
        if (rules == null) {
            return "";
        }
        String clean = rules.trim();
        if (maxChars <= 0 || clean.length() <= maxChars) {
            return clean;
        }
        String marker = "\n[…часть правил пропущена, чтобы уложиться в лимит провайдера; при сомнении выбирай более строгую квалификацию…]\n";
        int budget = maxChars - marker.length();
        if (budget < 40) {
            return clean.substring(0, Math.min(clean.length(), maxChars));
        }
        int headTarget = (int) (budget * 0.7D);
        int headEnd = clean.lastIndexOf('\n', Math.min(clean.length(), headTarget));
        if (headEnd < headTarget / 2) {
            headEnd = headTarget;
        }
        int tailStart = headEnd + (budget - headEnd);
        int newline = clean.indexOf('\n', Math.max(headEnd, clean.length() - (budget - headEnd)));
        if (newline > 0 && newline < clean.length() - 20) {
            tailStart = newline + 1;
        } else {
            tailStart = Math.max(headEnd, clean.length() - (budget - headEnd));
        }
        String head = clean.substring(0, headEnd).stripTrailing();
        String tail = clean.substring(Math.min(tailStart, clean.length())).stripLeading();
        return head + marker + tail;
    }

    /** Кэш системных промптов последнего профиля: не пересобираем большой текст правил на каждый запрос. */
    private static String cachedAnalyzeKey = "";
    private static String cachedAnalyzePrompt = "";
    private static String cachedAskKey = "";
    private static String cachedAskPrompt = "";

    /** Стабильный ключ содержимого профиля без копирования больших строк. */
    private static String promptKey(ServerProfile profile) {
        if (profile == null) {
            return "null";
        }
        String name = profile.profileName == null ? "" : profile.profileName;
        String rules = profile.rulesText == null ? "" : profile.rulesText;
        StringBuilder sb = new StringBuilder(128);
        sb.append(name.length()).append(':').append(name.hashCode()).append('|')
                .append(rules.length()).append(':').append(rules.hashCode());
        for (String type : CommandTemplate.TYPES) {
            String template = CommandTemplate.templateForProfile(profile, type);
            sb.append('|').append(template.length()).append(':').append(template.hashCode());
        }
        return sb.toString();
    }

    private static synchronized String buildSystemPromptCached(ServerProfile profile, LlmProvider provider) {
        String key = promptKey(profile);
        if (!key.equals(cachedAnalyzeKey)) {
            cachedAnalyzePrompt = buildSystemPrompt(profile, provider);
            cachedAnalyzeKey = key;
        }
        return cachedAnalyzePrompt;
    }

    private static synchronized String buildAskSystemPromptCached(ServerProfile profile, LlmProvider provider) {
        String key = promptKey(profile);
        if (!key.equals(cachedAskKey)) {
            cachedAskPrompt = buildAskSystemPrompt(profile, provider);
            cachedAskKey = key;
        }
        return cachedAskPrompt;
    }

    private static String buildSystemPrompt(ServerProfile profile, LlmProvider provider) {
        String name = profile == null || profile.profileName == null ? "" : profile.profileName;
        String mute = CommandTemplate.templateForProfile(profile, "mute");
        String ban = CommandTemplate.templateForProfile(profile, "ban");
        String ipban = CommandTemplate.templateForProfile(profile, "ipban");
        String kick = CommandTemplate.templateForProfile(profile, "kick");
        String warn = CommandTemplate.templateForProfile(profile, "warn");
        String rules = profile == null || profile.rulesText == null ? "" : profile.rulesText.trim();
        boolean rulesEmpty = rules.isEmpty();
        return """
                Ты — FastBan, строгий помощник модератора сервера Minecraft. Ты проверяешь ОДНО сообщение чата на нарушение правил сервера "%s" с учётом последних сообщений как контекста.

                Правила сервера и сроки наказаний:
                %s

                Шаблоны команд сервера (нужны только для ориентира, команду мод соберёт сам):
                - мут (type="mute"): %s
                - бан (type="ban"): %s
                - IP-бан (type="ipban"): %s
                - кик (type="kick"): %s
                - предупреждение (type="warn"): %s

                Что считать нарушением:
                - прямые оскорбления, мат, угрозы, провокации, токсичность, реклама, спам, обман, разжигание конфликтов и всё, что запрещено правилами выше;
                - завуалированные нарушения: слова, разбитые пробелами, точками или символами ("д у р а к"), заменённые цифрами или латиницей ("мq", "xуй"), написанные с опечатками. Восстанавливай смысл и учитывай контекст переписки.
                - Контекст — Minecraft (Java Edition), а не CS2/CS:GO, Roblox, Dota или реальная жизнь. Названия вроде "No Mining Cooldown", "KillAura", "Fly", "X-Ray", "Reach", "автокликер" — это обычно читы/моды/стороннее ПО; если правило запрещает читы или моды либо прямо называет такой термин — это нарушение.
                - Если сообщение нарушает несколько пунктов правил — выбери основной (самый строгий) пункт и короткую причину; мод сам объединит пункты (например 3.1+3.2) и сложит сроки.

                Как оценивать и выбирать наказание — СТРОГО, БЕЗ ПОБЛАЖЕК:
                - Явное нарушение — violation=true. Сомнительные случаи, которые правила запрещают, толкуй в пользу более строгой квалификации; не оправдывай нарушителя контекстом, если правила не делают исключения.
                - type: "ipban" — если правила предусматривают IP-бан (обход бана, читы, реклама/слив, особо злостные нарушения); "ban" — если правилами предусмотрен бан; "mute" — если правилами предусмотрен только мут или нарушение совсем лёгкое; "kick" и "warn" — только если правила прямо предусматривают кик/предупреждение. Если правила допускают и мут, и бан — выбирай более строгий допустимый вариант.
                - duration (срок): строго по срокам из правил. Если правила задают диапазон/вилку — бери нижнюю границу диапазона (например, при 30d–90d это 30d, при 6h–12h это 6h). Максимальный срок (30d, permanent) выбирай редко — только при особо злостных, повторных или опасных нарушениях (угрозы, оскорбления родных, обход бана, читы, реклама/слив). Наказание должно быть ощутимо строгим: не занижай срок и не смягчай тип без причины из правил. Для kick/warn duration оставь пустой строкой. Пиши срок компактно: 30m, 8h, 30d, permanent (не огромным числом минут вроде 86445m).
                - rule: номер пункта правил (например "2.1"). Бери номер СТРОГО из списка правил выше — только существующий пункт, который действительно подходит к нарушению; не придумывай номер и не путай пункты. Тип (type) и срок (duration) бери строго из этого же пункта правил.
                - triggers: ОБЯЗАТЕЛЬНО конкретные слова, словосочетания или фразы ПРЯМО ИЗ ПРОВЕРЯЕМОГО СООБЩЕНИЯ (включая искажённые и завуалированные куски вроде "д у р а к" или "мq"), из-за которых сработало правило. Если нарушение контекстное и одного конкретного слова нет — наиболее показательная фраза или ключевой оборот из сообщения. Не пересказывай и не придумывай слова, которых нет в сообщении.
                - reason: короткая причина по-русски (2–5 слов), почему это нарушение; она подставляется в команду наказания.
                - explain: 1–2 предложения по-русски о том, как ты оценил сообщение: что именно увидел, почему это нарушение, по какому пункту правил и почему выбрал именно такой тип и срок. explain должен относиться только к выбранному пункту, типу и сроку: не упоминай другие пункты правил и не называй один тип наказания другим.
                - nick: ник нарушителя точно как в сообщении (до двоеточия, » или скобок), без префиксов и рангов. Копируй ВСЕ символы ника, включая подчёркивания в начале, середине и конце: «_v1x0_» и «v1x0» — разные ники; не убирай и не добавляй «_», буквы и цифры. Если сомневаешься — возьми текст до первого «:», «»» или «>».
                - Никаких дополнительных полей не добавляй: команду наказания мод соберёт сам по шаблонам сервера.

                Формат ответа — СТРОГО один валидный JSON-объект, без markdown, без ``` и без пояснений вокруг:
                {"violation": true, "nick": "НикИгрока", "type": "mute", "duration": "30m", "rule": "2.1", "triggers": ["точный кусок из сообщения", "ещё триггер"], "reason": "Короткая причина", "explain": "Как оценено сообщение и почему выбран такой тип и срок"}

                Если правила сервера пустые — верни ровно: {"violation": false, "triggers": [], "reason": "Правила профиля не заполнены"}
                Если нарушений нет — верни ровно: {"violation": false, "triggers": [], "reason": "Нарушений не обнаружено"}
                """.formatted(name, rulesEmpty ? "(правила профиля пока не заполнены)" : limitRules(rules, MAX_RULES_CHARS),
                mute, ban, ipban, kick, warn);
    }

    private static String buildAskSystemPrompt(ServerProfile profile, LlmProvider provider) {
        String name = profile == null || profile.profileName == null ? "" : profile.profileName;
        String mute = CommandTemplate.templateForProfile(profile, "mute");
        String ban = CommandTemplate.templateForProfile(profile, "ban");
        String ipban = CommandTemplate.templateForProfile(profile, "ipban");
        String kick = CommandTemplate.templateForProfile(profile, "kick");
        String warn = CommandTemplate.templateForProfile(profile, "warn");
        String rules = profile == null || profile.rulesText == null ? "" : profile.rulesText.trim();
        boolean rulesEmpty = rules.isEmpty();
        return """
                Ты — FastBan, помощник модератора Minecraft-сервера "%s". Ты отвечаешь на свободные вопросы модератора о правилах и наказаниях.
                Ты только советуешь: ничего не отправляешь и не выдаёшь сам, за тебя этого не делает и мод без подтверждения.
                Контекст — Minecraft (Java Edition), а не CS2/CS:GO, Roblox, Dota или реальная жизнь. Названия вроде "No Mining Cooldown", "KillAura", "Fly", "X-Ray", "автокликер" — это обычно читы/моды/стороннее ПО; если такое название или термин прямо указан в правилах как запрещённый, это уже готовый ответ.

                Правила сервера и сроки наказаний:
                %s

                Шаблоны команд сервера (для справки):
                - мут (action="mute"): %s
                - бан (action="ban"): %s
                - IP-бан (action="ipban"): %s
                - кик (action="kick"): %s
                - предупреждение (action="warn"): %s

                Как отвечать (строго и без поблажек):
                1. Если правила профиля пустые — скажи, что правила не заполнены, и попроси заполнить сводку правил в меню FastBan (Right Shift). Не придумывай сроки.
                2. ВАЖНО: уточняющий вопрос задавай ТОЛЬКО если в правилах действительно нет однозначного ответа и предмет вопроса никак не назван в правилах. Если в правилах прямо написано «No Mining Cooldown», «KillAura», «читы», «реклама», «спам» и т. п. — НЕ спрашивай уточнение, сразу отвечай по этому пункту. Если модератор уже написал «в первый раз» или «первое нарушение» — не спрашивай про предыдущий опыт, сразу отвечай. Если вопрос действительно общий и правила не называют конкретный вид — задай один короткий уточняющий вопрос и верни needClarification=true, question="...", answer="".
                3. Если в истории диалога уже есть твой уточняющий вопрос и модератор ответил — оцени ситуацию по правилам сервера и назови конкретный срок и пункт правила.
                4. Если вопрос конкретный — сразу дай ответ: needClarification=false, question="", answer="краткий понятный ответ по-русски: как оценено нарушение (что увидел и почему это нарушение по пункту правил) и почему такой тип/срок", action="mute"|"ban"|"ipban"|"kick"|"warn"|"none", duration="срок из правил компактно: 30m, 8h, 30d, permanent, или пустая строка", rule="пункт правил или пустая строка", reason="короткая причина или пустая строка". Пункт rule бери СТРОГО из списка правил выше: только существующий номер, который реально подходит под ситуацию; тип и срок — строго из этого пункта.
                5. Выбирай наказание строго по правилам: если правилами предусмотрен диапазон срока — бери нижнюю границу диапазона (например, 30d при 30d–90d); максимальный срок (30d, permanent) — редко, только при особо злостных, повторных или опасных нарушениях (угрозы, оскорбления родных, обход бана, читы, реклама/слив). Наказание должно быть ощутимо строгим: не занижай срок и не смягчай тип. Если правилами предусмотрен IP-бан (обход бана, читы, реклама/слив) — action="ipban"; если бан — "ban"; если только мут — "mute". В answer и reason указывай только выбранный пункт, тип и срок, не называй мут баном и не упоминай другие пункты.
                6. Если правила не дают точного ответа — честно скажи об этом, не выдумывай пункт и срок.

                Формат ответа — СТРОГО один валидный JSON-объект, без markdown, без ``` и без пояснений вокруг:
                {"needClarification": true, "question": "Уточни, какие именно читы имеются в виду: X-ray, fly, killaura или другие?", "answer": "", "action": "none", "duration": "", "rule": "", "reason": ""}
                или
                {"needClarification": false, "question": "", "answer": "За X-ray по правилам сервера положен бан на 30 дней.", "action": "ban", "duration": "30d", "rule": "3.2", "reason": "X-ray"}
                """.formatted(name, rulesEmpty ? "(правила профиля пока не заполнены)" : limitRules(rules, MAX_RULES_CHARS),
                mute, ban, ipban, kick, warn);
    }

    private static String buildAskUserPrompt(List<AiTurn> history, String question) {
        StringBuilder sb = new StringBuilder();
        if (history != null && !history.isEmpty()) {
            sb.append("История диалога (от старых к новым):\n");
            for (AiTurn turn : history) {
                if (turn == null || turn.text().isBlank()) {
                    continue;
                }
                sb.append(turn.isUser() ? "Модератор: " : "FastBan: ").append(turn.text().trim()).append('\n');
            }
            sb.append('\n');
        } else {
            sb.append("Это первый вопрос модератора в диалоге.\n\n");
        }
        sb.append("Новый вопрос модератора:\n").append(question == null ? "" : question.trim()).append("\n\n");
        sb.append("Верни только JSON по правилам выше.");
        return sb.toString();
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

    /** Секунды из retry_after / «retry in N seconds» в теле 429-ответа; -1, если не указано. */
    static int parseRetryAfterSeconds(String body) {
        if (body == null || body.isBlank()) {
            return -1;
        }
        try {
            JsonElement parsed = JsonParser.parseString(body);
            if (parsed.isJsonObject()) {
                JsonElement error = parsed.getAsJsonObject().get("error");
                if (error != null && error.isJsonObject()) {
                    JsonElement retryAfter = error.getAsJsonObject().get("retry_after");
                    if (retryAfter != null && retryAfter.isJsonPrimitive()) {
                        return (int) Math.ceil(Double.parseDouble(retryAfter.getAsString()));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("retry(?:\\s+in)?\\s+(\\d+)\\s*second", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(body);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (Exception ignored) {
            }
        }
        return -1;
    }

    /** HTTP-ошибка провайдера с человекочитаемым описанием. */
    public static final class GroqHttpException extends RuntimeException {
        private final int statusCode;
        private final int retryAfterSeconds;

        public GroqHttpException(int statusCode, String detail) {
            this(statusCode, detail, -1);
        }

        public GroqHttpException(int statusCode, String detail, int retryAfterSeconds) {
            super(describe(statusCode, detail));
            this.statusCode = statusCode;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public int statusCode() {
            return this.statusCode;
        }

        public int retryAfterSeconds() {
            return this.retryAfterSeconds;
        }

        private static String describe(int code, String detail) {
            String base = switch (code) {
                case 400 -> "некорректный запрос (400)";
                case 401 -> "неверный API-ключ (401)";
                case 402 -> "бесплатные запросы исчерпаны (402)";
                case 403 -> "доступ запрещён (403)";
                case 404 -> "модель недоступна (404)";
                case 413 -> "слишком длинный запрос (413)";
                case 429 -> "лимит запросов (429)";
                case 500, 502, 503 -> "сервис провайдера временно недоступен (" + code + ")";
                default -> "ошибка HTTP " + code;
            };
            return detail == null || detail.isBlank() ? base : base + ": " + detail;
        }
    }
}
