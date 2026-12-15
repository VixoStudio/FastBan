package ru.fastban.config;

/** Глобальные настройки мода: config/fastban/config.json */
public final class FastBanConfig {
    public static final String DEFAULT_MODEL = "llama-3.3-70b-versatile";
    public static final String DEFAULT_FALLBACK_MODEL = "llama-3.1-8b-instant";

    public String apiKey = "";
    public String model = DEFAULT_MODEL;
    public String fallbackModel = DEFAULT_FALLBACK_MODEL;
    public String activeProfile = "FunTime";
    public boolean autoSendCommand = false;
}
