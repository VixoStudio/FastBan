package ru.fastban.chat;

import java.util.List;

/** Наказание, ожидающее явного подтверждения модератором в отдельном окне. */
public record PendingPunishment(
        String command,
        String nick,
        String type,
        String duration,
        String rule,
        String reason,
        String profileName,
        List<String> triggers,
        String explain
) {
    public PendingPunishment {
        command = command == null ? "" : command;
        nick = nick == null ? "" : nick;
        type = type == null ? "" : type;
        duration = duration == null ? "" : duration;
        rule = rule == null ? "" : rule;
        reason = reason == null ? "" : reason;
        profileName = profileName == null ? "" : profileName;
        triggers = triggers == null ? List.of() : List.copyOf(triggers);
        explain = explain == null ? "" : explain;
    }

    /** Совместимость со старыми вызовами без пояснения. */
    public PendingPunishment(String command, String nick, String type, String duration, String rule,
                             String reason, String profileName, List<String> triggers) {
        this(command, nick, type, duration, rule, reason, profileName, triggers, "");
    }
}
