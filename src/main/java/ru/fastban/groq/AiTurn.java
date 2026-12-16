package ru.fastban.groq;

/** Одна реплика в диалоге вопросов по правилам. role: "user" или "assistant". */
public record AiTurn(String role, String text) {
    public AiTurn {
        role = "assistant".equalsIgnoreCase(role) ? "assistant" : "user";
        text = text == null ? "" : text;
    }

    public boolean isUser() {
        return "user".equals(this.role);
    }
}
