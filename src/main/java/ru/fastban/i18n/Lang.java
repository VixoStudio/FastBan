package ru.fastban.i18n;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.resource.language.I18n;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Локализация FastBan через языковые файлы Minecraft (assets/fastban/lang/en_us.json, ru_ru.json).
 * В коде передаётся русский текст-оригинал; если в текущем языке игры (например, английском)
 * есть перевод по ключу fastban.tr.&lt;hash&gt;, возвращается он, иначе русский оригинал.
 * Вне игры (тесты) просто возвращается русский текст.
 */
public final class Lang {
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static volatile String cachedLanguage = "";
    private static volatile long lastLanguageCheck = 0L;
    private static volatile boolean unavailable;

    private Lang() {
    }

    public static String tr(String ru) {
        if (ru == null || ru.isEmpty()) {
            return ru == null ? "" : ru;
        }
        if (unavailable) {
            return ru;
        }
        String result = ru;
        try {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null) {
                return ru;
            }
            long now = System.nanoTime();
            String language = cachedLanguage;
            if (now - lastLanguageCheck > 500_000_000L || language.isEmpty()) {
                if (client.getLanguageManager() == null) {
                    return ru; // язык ещё не загружен — не кэшируем
                }
                String detected = client.getLanguageManager().getLanguage();
                if (detected == null || detected.isEmpty()) {
                    return ru;
                }
                lastLanguageCheck = now;
                if (!detected.equals(cachedLanguage)) {
                    CACHE.clear();
                    cachedLanguage = detected;
                }
                language = detected;
            }
            String cached = CACHE.get(ru);
            if (cached != null) {
                return cached;
            }
            String key = key(ru);
            if (I18n.hasTranslation(key)) {
                String translated = I18n.translate(key);
                if (translated != null && !translated.isBlank() && !translated.equals(key)) {
                    result = translated;
                }
            }
        } catch (Throwable notInGame) {
            unavailable = true;
            return ru;
        }
        CACHE.put(ru, result);
        return result;
    }

    public static String key(String ru) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] hash = md.digest(ru.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("fastban.tr.");
            for (int i = 0; i < 8; i++) {
                sb.append(Character.forDigit((hash[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(hash[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return "fastban.tr." + Integer.toHexString(ru.hashCode());
        }
    }
}
