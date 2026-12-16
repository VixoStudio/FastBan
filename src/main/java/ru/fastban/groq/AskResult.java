package ru.fastban.groq;

/** Ответ на свободный вопрос по правилам сервера. */
public record AskResult(
        boolean needClarification,
        String question,
        String answer,
        String action,
        String duration,
        String rule,
        String reason
) {
    public AskResult {
        question = question == null ? "" : question;
        answer = answer == null ? "" : answer;
        action = action == null ? "none" : action;
        duration = duration == null ? "" : duration;
        rule = rule == null ? "" : rule;
        reason = reason == null ? "" : reason;
    }

    public boolean hasPunishment() {
        return "mute".equals(this.action) || "ban".equals(this.action)
                || "ipban".equals(this.action) || "kick".equals(this.action) || "warn".equals(this.action);
    }
}
