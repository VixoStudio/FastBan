package ru.fastban.chat;

import java.time.Instant;

/** Одно входящее сообщение чата, сохранённое для контекста проверки. */
public record ChatEntry(String sender, String text, Instant time) {
    public String formatted() {
        String who = this.sender == null || this.sender.isBlank() ? "?" : this.sender;
        return who + ": " + this.text;
    }
}
