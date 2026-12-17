package ru.fastban.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Глобальные настройки мода: config/fastban/config.json */
public final class FastBanConfig {
    public static final String DEFAULT_MODEL = "DeepSeek-V4.1-Flash-1017";
    public static final String DEFAULT_FALLBACK_MODEL = "gpt-oss-120b";
    public static final List<String> LEGACY_MODELS = List.of(
            "llama-3.3-70b-versatile", "llama-3.1-8b-instant", "openai-fast",
            "mistral-small-latest", "open-mistral-nemo");

    public String apiKey = "";
    public String model = DEFAULT_MODEL;
    public String fallbackModel = DEFAULT_FALLBACK_MODEL;
    public String activeProfile = "";
    /** id активного провайдера (см. LlmProvider). */
    /** Провайдер по умолчанию (пустое значение при загрузке нормализуется в OVH AI). */
    public String provider = "";
    /** Первый ключ провайдера. Оставлено для совместимости со старыми конфигами. */
    public Map<String, String> providerKeys = new HashMap<>();
    /** Все ключи провайдера по порядку: id провайдера -> список ключей. */
    public Map<String, List<String>> providerKeyPools = new HashMap<>();

    // ---- Общие настройки (окно «Настройки») ----
    /** Тема интерфейса: цвета и градиент. */
    public ThemeConfig theme = new ThemeConfig();
    /** Модификатор проверки сообщения: shift | ctrl | alt | none. */
    public String checkModifier = CheckTrigger.MOD_SHIFT;
    /** Дополнительная привязка: "" | "key:<GLFW-код>" | "mouse:<кнопка>". */
    public String checkKey = "";
    /** Проверка сообщения двойным кликом ЛКМ (в дополнение к сочетанию). */
    public boolean checkDoubleClick = true;
    public boolean autoSwitchProfile = true;
    public boolean notifyProfileSwitch = true;
    public boolean showTriggersInChat = true;
    public boolean showExplainInChat = true;
    public boolean showCommandInChat = true;
    /** Если сообщение нарушает несколько пунктов — писать их вместе (3.1+3.2) и учитывать все. */
    public boolean combineMultiRules = true;
    /** При нескольких нарушениях складывать сроки наказаний (4h + 4h = 8h). */
    public boolean sumViolationDurations = true;
    /** При нескольких нарушениях брать самый строгий тип (бан строже мута и т. п.). */
    public boolean strictestViolationType = true;
    /** Сколько предыдущих сообщений чата отправлять в контекст (0–8). */
    public int maxContextMessages = 8;

    /** Убирает пробелы, переносы строк, BOM, маску и невидимые символы из ключа. */
    public static String sanitizeKey(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c <= 0x20 || c == 0x7F || c == '\uFEFF' || c == '\u200B' || c == '\u200C'
                    || c == '\u200D' || c == '\u2060' || c == '\u00A0' || c == '\u2022') {
                continue;
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }

    /** Похож ли токен на API-ключ: печатный ASCII без пробелов, длина 8–512. */
    public static boolean isPlausibleKey(String key) {
        if (key == null || key.length() < 8 || key.length() > 512) {
            return false;
        }
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < 0x21 || c > 0x7E) {
                return false;
            }
        }
        return true;
    }

    /** Разбирает вставленный текст на ключи: несколько ключей через пробел, запятую, точку с запятой или перенос строки. */
    public static List<String> splitKeys(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String[] parts = raw.split("[\\s,;]+");
        Set<String> out = new LinkedHashSet<>();
        for (String part : parts) {
            String key = sanitizeKey(part);
            if (isPlausibleKey(key)) {
                out.add(key);
            }
        }
        return out.isEmpty() ? List.of() : new ArrayList<>(out);
    }

    /** Маска ключа для списка в интерфейсе: начало, многоточие и конец. */
    public static String maskKey(String key) {
        String clean = sanitizeKey(key);
        if (clean.isEmpty()) {
            return "";
        }
        if (clean.length() <= 10) {
            return "•".repeat(clean.length());
        }
        return clean.substring(0, 4) + "…" + clean.substring(clean.length() - 4);
    }

    /** Все сохранённые ключи провайдера (без дублей, в порядке добавления). */
    public List<String> keysFor(LlmProvider provider) {
        if (provider == null) {
            return List.of();
        }
        Set<String> out = new LinkedHashSet<>();
        if (this.providerKeyPools != null) {
            List<String> pool = this.providerKeyPools.get(provider.id);
            if (pool != null) {
                for (String raw : pool) {
                    String key = sanitizeKey(raw);
                    if (!key.isEmpty()) {
                        out.add(key);
                    }
                }
            }
        }
        if (this.providerKeys != null) {
            String single = sanitizeKey(this.providerKeys.get(provider.id));
            if (!single.isEmpty()) {
                out.add(single);
            }
        }
        boolean noStored = out.isEmpty()
                && (this.providerKeys == null || this.providerKeys.isEmpty())
                && (this.providerKeyPools == null || this.providerKeyPools.isEmpty());
        if (noStored && provider == LlmProvider.fromId(this.provider)) {
            String legacy = sanitizeKey(this.apiKey);
            if (!legacy.isEmpty()) {
                out.add(legacy);
            }
        }
        return out.isEmpty() ? List.of() : List.copyOf(out);
    }

    /** Основной (первый) ключ провайдера или пустая строка. */
    public String keyFor(LlmProvider provider) {
        List<String> keys = this.keysFor(provider);
        return keys.isEmpty() ? "" : keys.get(0);
    }

    /** Есть ли у провайдера хотя бы один ключ (без создания промежуточных списков). */
    public boolean hasAnyKey(LlmProvider provider) {
        if (provider == null) {
            return false;
        }
        if (this.providerKeyPools != null) {
            List<String> pool = this.providerKeyPools.get(provider.id);
            if (pool != null) {
                for (String raw : pool) {
                    if (!sanitizeKey(raw).isEmpty()) {
                        return true;
                    }
                }
            }
        }
        if (this.providerKeys != null) {
            String single = sanitizeKey(this.providerKeys.get(provider.id));
            if (!single.isEmpty()) {
                return true;
            }
        }
        boolean noStored = (this.providerKeys == null || this.providerKeys.isEmpty())
                && (this.providerKeyPools == null || this.providerKeyPools.isEmpty());
        return noStored && provider == LlmProvider.fromId(this.provider) && !sanitizeKey(this.apiKey).isEmpty();
    }

    /** Заменяет весь список ключей провайдера. */
    public void setKeysFor(LlmProvider provider, List<String> keys) {
        if (provider == null) {
            return;
        }
        Set<String> clean = new LinkedHashSet<>();
        if (keys != null) {
            for (String raw : keys) {
                String key = sanitizeKey(raw);
                if (!key.isEmpty()) {
                    clean.add(key);
                }
            }
        }
        if (this.providerKeyPools == null) {
            this.providerKeyPools = new HashMap<>();
        }
        if (this.providerKeys == null) {
            this.providerKeys = new HashMap<>();
        }
        if (clean.isEmpty()) {
            this.providerKeyPools.remove(provider.id);
            this.providerKeys.remove(provider.id);
        } else {
            List<String> list = new ArrayList<>(clean);
            this.providerKeyPools.put(provider.id, list);
            this.providerKeys.put(provider.id, list.get(0));
        }
        if (provider == LlmProvider.fromId(this.provider)) {
            this.apiKey = clean.isEmpty() ? "" : clean.iterator().next();
        }
    }

    /** Запоминает один ключ провайдера (заменяет прежний список). */
    public void setKeyFor(LlmProvider provider, String key) {
        String clean = sanitizeKey(key);
        this.setKeysFor(provider, clean.isEmpty() ? List.of() : List.of(clean));
    }

    /** Добавляет ключи в конец списка провайдера; возвращает число реально добавленных. */
    public int addKeysFor(LlmProvider provider, List<String> keys) {
        if (provider == null || keys == null || keys.isEmpty()) {
            return 0;
        }
        Set<String> merged = new LinkedHashSet<>(this.keysFor(provider));
        int before = merged.size();
        for (String raw : keys) {
            String key = sanitizeKey(raw);
            if (!key.isEmpty()) {
                merged.add(key);
            }
        }
        if (merged.size() == before) {
            return 0;
        }
        this.setKeysFor(provider, new ArrayList<>(merged));
        return merged.size() - before;
    }

    /** Добавляет один ключ; true, если ключ новый. */
    public boolean addKeyFor(LlmProvider provider, String key) {
        String clean = sanitizeKey(key);
        return !clean.isEmpty() && this.addKeysFor(provider, List.of(clean)) > 0;
    }

    /** Удаляет конкретный ключ у провайдера. */
    public boolean removeKeyFor(LlmProvider provider, String key) {
        String clean = sanitizeKey(key);
        if (provider == null || clean.isEmpty()) {
            return false;
        }
        List<String> current = new ArrayList<>(this.keysFor(provider));
        if (!current.remove(clean)) {
            return false;
        }
        this.setKeysFor(provider, current);
        return true;
    }

    public static boolean isLegacyModel(String model) {
        return model != null && LEGACY_MODELS.contains(model.trim().toLowerCase(Locale.ROOT));
    }
}
