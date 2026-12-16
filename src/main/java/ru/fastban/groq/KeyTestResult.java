package ru.fastban.groq;

import java.util.List;

/**
 * Результат проверки API-ключа на экране ApiKeyScreen.
 * textModels — текстовые модели, доступные на ключе (для автоподстановки и пресетов).
 */
public record KeyTestResult(boolean ok, int status, long latencyMs, String message, boolean modelMissing,
                            List<String> textModels) {
    public KeyTestResult {
        textModels = textModels == null ? List.of() : List.copyOf(textModels);
    }

    /** Совместимость со старыми вызовами без списка моделей. */
    public KeyTestResult(boolean ok, int status, long latencyMs, String message, boolean modelMissing) {
        this(ok, status, latencyMs, message, modelMissing, List.of());
    }
}
