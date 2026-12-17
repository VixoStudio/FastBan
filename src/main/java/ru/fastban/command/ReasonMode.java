package ru.fastban.command;

import java.util.Locale;
import ru.fastban.i18n.Lang;

/**
 * Режим подстановки плейсхолдера {reason} в команду наказания:
 * только пункт правил, только причина, пункт + причина или развёрнутое объяснение.
 */
public enum ReasonMode {
    RULE("rule", "Только пункт правил", "2.1"),
    REASON("reason", "Только причина", "Оскорбление игроков"),
    BOTH("both", "Пункт + причина", "п. 2.1 — Оскорбление игроков"),
    EXPLAIN("explain", "Подробно: за что наказание", "Причина: Оскорбление игроков (п. 2.1)");

    private final String key;
    private final String label;
    private final String example;

    ReasonMode(String key, String label, String example) {
        this.key = key;
        this.label = label;
        this.example = example;
    }

    public String key() {
        return this.key;
    }

    public String label() {
        return Lang.tr(this.label);
    }

    public String example() {
        return Lang.tr(this.example);
    }

    public static ReasonMode fromKey(String value) {
        if (value != null) {
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            for (ReasonMode mode : values()) {
                if (mode.key.equals(normalized) || mode.name().equalsIgnoreCase(normalized)) {
                    return mode;
                }
            }
        }
        return BOTH;
    }

    /** Раскрывает {reason} по правилу и краткой причине. */
    public String expand(String rule, String reason) {
        String r = rule == null || rule.isBlank() || "-".equals(rule.trim()) ? "" : rule.trim();
        String why = reason == null || reason.isBlank() ? "не указана" : reason.trim();
        return switch (this) {
            case RULE -> r.isEmpty() ? "правила" : r;
            case REASON -> why;
            case BOTH -> r.isEmpty() ? why : "п. " + r + " — " + why;
            case EXPLAIN -> r.isEmpty() ? "Причина: " + why : "Причина: " + why + " (п. " + r + ")";
        };
    }
}
