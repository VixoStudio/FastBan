package ru.fastban.groq;

/** Результат проверки API-ключа на экране ApiKeyScreen. */
public record KeyTestResult(boolean ok, int status, long latencyMs, String message, boolean modelMissing) {
}
