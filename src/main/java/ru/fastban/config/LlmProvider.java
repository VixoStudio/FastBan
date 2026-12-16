package ru.fastban.config;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Поддерживаемые OpenAI-совместимые провайдеры FastBan. */
public enum LlmProvider {
    POLLINATIONS("pollinations", "Pollinations",
            "https://text.pollinations.ai/openai",
            "https://text.pollinations.ai/models",
            "openai-fast", "openai-fast",
            "", "https://pollinations.ai",
            "без ключа"),

    OVH("ovh", "OVH AI",
            "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions",
            "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models",
            "DeepSeek-V4.1-Flash-1017", "gpt-oss-120b",
            "", "https://endpoints.ai.cloud.ovh.net/",
            "без ключа"),

    GLM("glm", "GLM",
            "https://api.z.ai/api/paas/v4/chat/completions",
            "https://api.z.ai/api/paas/v4/models",
            "glm-4.5-flash", "glm-4.7",
            "ключ z.ai", "https://z.ai/manage-apikey/apikey-list",
            "ключ z.ai"),

    GEMINI("gemini", "Gemini",
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            "https://generativelanguage.googleapis.com/v1beta/models",
            "gemini-2.5-flash", "gemini-2.5-flash-lite",
            "AIza...", "https://aistudio.google.com/apikey",
            "Google AI Studio"),

    HUGGINGFACE("huggingface", "HuggingFace",
            "https://router.huggingface.co/v1/chat/completions",
            "https://router.huggingface.co/v1/models",
            "meta-llama/Llama-3.1-8B-Instruct", "Qwen/Qwen3.5-9B",
            "hf_...", "https://huggingface.co/settings/tokens",
            "токен hf_..."),

    MISTRAL("mistral", "Mistral",
            "https://api.mistral.ai/v1/chat/completions",
            "https://api.mistral.ai/v1/models",
            "mistral-small-latest", "open-mistral-nemo",
            "ключ Mistral", "https://console.mistral.ai/api-keys",
            "ключ Mistral"),

    SAMBANOVA("sambanova", "SambaNova",
            "https://api.sambanova.ai/v1/chat/completions",
            "https://api.sambanova.ai/v1/models",
            "MiniMax-M3.1-Flash", "gemma-4-31B-it",
            "ключ SambaNova", "https://cloud.sambanova.ai/apis",
            "ключ SambaNova"),

    GROQ("groq", "Groq",
            "https://api.groq.com/openai/v1/chat/completions",
            "https://api.groq.com/openai/v1/models",
            "openai/gpt-oss-20b", "openai/gpt-oss-120b",
            "gsk_...", "https://console.groq.com/keys",
            "ключ Groq"),

    OPENROUTER("openrouter", "OpenRouter",
            "https://openrouter.ai/api/v1/chat/completions",
            "https://openrouter.ai/api/v1/models",
            "deepseek/deepseek-chat-v3-0324:free", "meta-llama/llama-3.3-70b-instruct:free",
            "sk-or-...", "https://openrouter.ai/keys",
            "ключ OpenRouter");

    public final String id;
    public final String label;
    public final String chatUrl;
    public final String modelsUrl;
    /** Рабочая модель по умолчанию (лёгкая и быстрая). */
    public final String defaultModel;
    public final String defaultFallbackModel;
    public final String keyHint;
    public final String keysUrl;
    /** Короткая подпись провайдера в интерфейсе. */
    public final String note;

    private static final Map<String, LlmProvider> BY_ID = new HashMap<>();

    static {
        for (LlmProvider provider : values()) {
            BY_ID.put(provider.id, provider);
        }
    }

    LlmProvider(String id, String label, String chatUrl, String modelsUrl,
                String defaultModel, String defaultFallbackModel, String keyHint, String keysUrl, String note) {
        this.id = id;
        this.label = label;
        this.chatUrl = chatUrl;
        this.modelsUrl = modelsUrl;
        this.defaultModel = defaultModel;
        this.defaultFallbackModel = defaultFallbackModel;
        this.keyHint = keyHint;
        this.keysUrl = keysUrl;
        this.note = note;
    }

    public static LlmProvider fromId(String value) {
        if (value == null) {
            return POLLINATIONS;
        }
        LlmProvider found = BY_ID.get(value.trim().toLowerCase(Locale.ROOT));
        return found == null ? POLLINATIONS : found;
    }

    public boolean needsKey() {
        return !this.keyHint.isEmpty();
    }
}
