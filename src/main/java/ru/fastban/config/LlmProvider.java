package ru.fastban.config;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Поддерживаемые OpenAI-совместимые провайдеры FastBan. */
public enum LlmProvider {
    OVH("ovh", "OVH AI",
            "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions",
            "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models",
            "Meta-Llama-3_3-70B-Instruct", "Qwen3.8-27B",
            "", "https://endpoints.ai.cloud.ovh.net/",
            "без ключа"),

    LLM7("llm7", "LLM7",
            "https://api.llm7.io/v1/chat/completions",
            "",
            "default", "default",
            "", "https://llm7.io",
            "без ключа"),

    OLLAMA("ollama", "Ollama",
            "http://127.0.0.1:11434/v1/chat/completions",
            "http://127.0.0.1:11434/v1/models",
            "llama3.2", "qwen2.5:3b",
            "", "https://ollama.com",
            "локально"),

    LMSTUDIO("lmstudio", "LM Studio",
            "http://127.0.0.1:1234/v1/chat/completions",
            "http://127.0.0.1:1234/v1/models",
            "local-model", "local-model",
            "", "https://lmstudio.ai",
            "локально"),

    KOBOLDCPP("koboldcpp", "KoboldCpp",
            "http://127.0.0.1:5001/v1/chat/completions",
            "http://127.0.0.1:5001/v1/models",
            "koboldcpp", "local-model",
            "", "https://github.com/LostRuins/koboldcpp",
            "локально"),

    AIHORDE("aihorde", "AI Horde",
            "https://aihorde.net/api/v2/generate/text/async",
            "https://aihorde.net/api/v2/status/models?type=text",
            "koboldcpp/Llama-3.2-3B-Instruct", "koboldcpp/Apertus-v1.5-8B",
            "", "https://aihorde.net",
            "без ключа"),

    LLAMACPP("llamacpp", "llama.cpp",
            "http://127.0.0.1:8080/v1/chat/completions",
            "http://127.0.0.1:8080/v1/models",
            "gpt-3.5-turbo", "local-model",
            "", "https://llama.cpp",
            "локально"),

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
            "ключ OpenRouter"),

    CEREBRAS("cerebras", "Cerebras",
            "https://api.cerebras.ai/v1/chat/completions",
            "https://api.cerebras.ai/v1/models",
            "llama3.1-8b", "gpt-oss-120b",
            "csk-...", "https://cloud.cerebras.ai/platform/apikeys",
            "ключ Cerebras"),

    NVIDIA("nvidia", "NVIDIA NIM",
            "https://integrate.api.nvidia.com/v1/chat/completions",
            "https://integrate.api.nvidia.com/v1/models",
            "meta/llama-3.1-8b-instruct", "meta/llama-3.3-70b-instruct",
            "nvapi-...", "https://build.nvidia.com/settings/api-keys",
            "ключ nvapi-..."),

    GITHUB("github", "GitHub Models",
            "https://models.github.ai/inference/chat/completions",
            "https://models.github.ai/catalog/models",
            "openai/gpt-4.1-mini", "openai/gpt-4o-mini",
            "токен GitHub", "https://github.com/settings/personal-access-tokens/new",
            "токен GitHub (PAT)"),

    TOGETHER("together", "Together AI",
            "https://api.together.xyz/v1/chat/completions",
            "https://api.together.xyz/v1/models",
            "meta-llama/Llama-3.3-70B-Instruct-Turbo-Free", "Qwen/Qwen2.5-7B-Instruct-Turbo",
            "ключ Together", "https://api.together.ai/settings/api-keys",
            "ключ Together"),

    FIREWORKS("fireworks", "Fireworks AI",
            "https://api.fireworks.ai/inference/v1/chat/completions",
            "https://api.fireworks.ai/inference/v1/models",
            "accounts/fireworks/models/llama-v3p1-8b-instruct", "accounts/fireworks/models/llama-v3p1-70b-instruct",
            "ключ Fireworks", "https://fireworks.ai/account/api-keys",
            "ключ Fireworks"),

    DEEPINFRA("deepinfra", "DeepInfra",
            "https://api.deepinfra.com/v1/openai/chat/completions",
            "https://api.deepinfra.com/v1/openai/models",
            "meta-llama/Meta-Llama-3.1-8B-Instruct", "Qwen/Qwen2.5-7B-Instruct",
            "ключ DeepInfra", "https://deepinfra.com/dash/api_keys",
            "ключ DeepInfra"),

    CHUTES("chutes", "Chutes",
            "https://llm.chutes.ai/v1/chat/completions",
            "https://llm.chutes.ai/v1/models",
            "deepseek-ai/DeepSeek-V3", "Qwen/Qwen3-32B",
            "ключ Chutes", "https://chutes.ai/app/api-keys",
            "ключ Chutes"),

    VENICE("venice", "Venice AI",
            "https://api.venice.ai/api/v1/chat/completions",
            "https://api.venice.ai/api/v1/models",
            "llama-3.1-8b", "qwen-2.5-7b",
            "ключ Venice", "https://venice.ai/settings/api",
            "ключ Venice"),

    HYPERBOLIC("hyperbolic", "Hyperbolic",
            "https://api.hyperbolic.xyz/v1/chat/completions",
            "https://api.hyperbolic.xyz/v1/models",
            "meta-llama/Meta-Llama-3.1-8B-Instruct", "Qwen/Qwen2.5-72B-Instruct",
            "ключ Hyperbolic", "https://app.hyperbolic.xyz/settings",
            "ключ Hyperbolic"),

    NOVITA("novita", "Novita AI",
            "https://api.novita.ai/v3/openai/chat/completions",
            "https://api.novita.ai/v3/openai/models",
            "meta-llama/llama-3.1-8b-instruct", "qwen/qwen-2.5-7b-instruct",
            "ключ Novita", "https://novita.ai/settings/key-management",
            "ключ Novita"),

    SCALEWAY("scaleway", "Scaleway",
            "https://api.scaleway.ai/v1/chat/completions",
            "https://api.scaleway.ai/v1/models",
            "llama-3.1-8b-instruct", "gemma-2-9b-it",
            "ключ Scaleway", "https://console.scaleway.com/generative-api/api-keys",
            "ключ Scaleway"),

    AIMLAPI("aimlapi", "AI/ML API",
            "https://api.aimlapi.com/v1/chat/completions",
            "https://api.aimlapi.com/v1/models",
            "gpt-4o-mini", "meta-llama/Llama-3.2-3B-Instruct",
            "ключ AI/ML API", "https://aimlapi.com/app/keys",
            "ключ AI/ML API"),

    COHERE("cohere", "Cohere",
            "https://api.cohere.ai/compatibility/v1/chat/completions",
            "https://api.cohere.ai/compatibility/v1/models",
            "command-r7b-12-2024", "command-r-plus-08-2024",
            "ключ Cohere", "https://dashboard.cohere.com/api-keys",
            "ключ Cohere"),

    AIRFORCE("airforce", "Airforce",
            "https://api.airforce/v1/chat/completions",
            "https://api.airforce/v1/models",
            "open-mistral-nemo", "gpt-oss-20b",
            "ключ api.airforce", "https://api.airforce/dashboard",
            "ключ api.airforce"),

    NEBIUS("nebius", "Nebius",
            "https://api.studio.nebius.ai/v1/chat/completions",
            "https://api.studio.nebius.ai/v1/models",
            "meta-llama/Meta-Llama-3.1-8B-Instruct", "Qwen/Qwen3-30B-A3B",
            "ключ Nebius", "https://studio.nebius.ai/",
            "ключ Nebius");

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
            return OVH;
        }
        LlmProvider found = BY_ID.get(value.trim().toLowerCase(Locale.ROOT));
        return found == null ? OVH : found;
    }

    public boolean needsKey() {
        return !this.keyHint.isEmpty();
    }

    /** Скрытый автоматический провайдер без ключа: в списке «API ключ» не показывается, но участвует в цепочке. */
    public boolean autoFree() {
        return !this.needsKey();
    }

    /** Локальный сервер на этом компьютере (Ollama/LM Studio/KoboldCpp/llama.cpp); не участвует в облачном авто-фейловере. */
    public boolean isLocal() {
        return this.chatUrl.contains("127.0.0.1") || this.chatUrl.contains("localhost");
    }

    /** Провайдеры, которым нужен API-ключ (их показываем в окне «API ключ»). */
    public static java.util.List<LlmProvider> keyedProviders() {
        java.util.List<LlmProvider> out = new java.util.ArrayList<>();
        for (LlmProvider provider : values()) {
            if (provider.needsKey()) {
                out.add(provider);
            }
        }
        return out;
    }

    /** Скрытые бесплатные провайдеры без ключа (работают автоматически в цепочке). */
    public static java.util.List<LlmProvider> autoFreeProviders() {
        java.util.List<LlmProvider> out = new java.util.ArrayList<>();
        for (LlmProvider provider : values()) {
            if (provider.autoFree()) {
                out.add(provider);
            }
        }
        return out;
    }
}
