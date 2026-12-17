package ru.fastban.groq;

import ru.fastban.config.LlmProvider;

import java.util.Locale;

/**
 * Ответ провайдера вместе с источником: какой провайдер и какая модель реально ответили.
 * Используется для нижней строки «провайдер | модель · время ответа» в вердикте и ответах.
 */
public record LlmOutcome<T>(T value, LlmProvider provider, String model) {
    public String source() {
        String providerLabel = this.provider == null ? "?" : this.provider.label;
        String modelName = this.model == null || this.model.isBlank() ? "?" : this.model.trim();
        return providerLabel + " | " + modelName;
    }

    /** Итоговая подпись для нижней строки: «провайдер | модель · 1.2 с». */
    public String caption(long elapsedMs) {
        String base = this.source();
        String elapsed = formatElapsed(elapsedMs);
        return elapsed.isEmpty() ? base : base + " · " + elapsed;
    }

    public static String formatElapsed(long elapsedMs) {
        if (elapsedMs < 0L) {
            return "";
        }
        if (elapsedMs < 1000L) {
            return Math.max(1L, elapsedMs) + ru.fastban.i18n.Lang.tr(" мс");
        }
        return String.format(Locale.ROOT, "%.1f", elapsedMs / 1000.0D) + ru.fastban.i18n.Lang.tr(" с");
    }
}
