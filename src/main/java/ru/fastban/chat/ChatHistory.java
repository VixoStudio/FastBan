package ru.fastban.chat;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** История последних 10 входящих сообщений чата для передачи контекста нейросети. */
public final class ChatHistory {
    private static final int MAX_ENTRIES = 10;
    private static final int MAX_CONTEXT = 8;

    private final Deque<ChatEntry> entries = new ArrayDeque<>();

    public synchronized void add(String senderHint, String rawText) {
        String clean = ChatParser.stripFormatting(rawText).trim();
        if (clean.isEmpty()) {
            return;
        }
        String sender = senderHint == null ? "" : senderHint.trim();
        if (sender.isEmpty()) {
            sender = ChatParser.extractSender(clean);
        }
        this.entries.addLast(new ChatEntry(sender, clean, Instant.now()));
        while (this.entries.size() > MAX_ENTRIES) {
            this.entries.removeFirst();
        }
    }

    /** Снимок истории без проверяемого сообщения: последние до 8 сообщений до него. */
    public synchronized List<ChatEntry> snapshotFor(String targetLine) {
        return this.snapshotFor(targetLine, MAX_CONTEXT);
    }

    /** Снимок истории без проверяемого сообщения: последние до maxContext сообщений до него (0–8). */
    public synchronized List<ChatEntry> snapshotFor(String targetLine, int maxContext) {
        int limit = Math.max(0, Math.min(MAX_CONTEXT, maxContext));
        List<ChatEntry> list = new ArrayList<>(this.entries);
        String targetClean = ChatParser.stripFormatting(targetLine).trim();
        String targetJoined = ChatParser.collapseWhitespace(targetClean);
        for (int i = list.size() - 1; i >= 0; i--) {
            ChatEntry entry = list.get(i);
            String text = entry.text().trim();
            String joined = (entry.sender() == null || entry.sender().isBlank()
                    ? text
                    : entry.sender().trim() + ": " + text);
            if (text.equals(targetClean)
                    || ChatParser.collapseWhitespace(text).equals(targetJoined)
                    || ChatParser.collapseWhitespace(joined).equals(targetJoined)) {
                list.remove(i);
                break;
            }
        }
        if (limit == 0) {
            return List.of();
        }
        if (list.size() > limit) {
            list = new ArrayList<>(list.subList(list.size() - limit, list.size()));
        }
        return list;
    }

    public synchronized void clear() {
        this.entries.clear();
    }
}
