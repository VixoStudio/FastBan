package ru.fastban.groq;

import ru.fastban.config.ServerProfile;

import java.util.List;
import java.util.Locale;

/** Разобранный ответ модели FastBan. */
public record GroqResult(
        boolean violation,
        String nick,
        String type,
        String duration,
        String rule,
        List<String> triggers,
        String reason,
        String command
) {
    public GroqResult {
        nick = nick == null ? "" : nick;
        type = type == null ? "" : type;
        duration = duration == null ? "" : duration;
        rule = rule == null ? "" : rule;
        triggers = triggers == null ? List.of() : List.copyOf(triggers);
        reason = reason == null ? "" : reason;
        command = command == null ? "" : command;
    }

    public static GroqResult clean() {
        return new GroqResult(false, "", "", "", "", List.of(), "Нарушений не обнаружено", "");
    }

    public String normalizedType() {
        String t = this.type.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("ban") || t.contains("бан")) {
            return "ban";
        }
        if (t.startsWith("mute") || t.startsWith("tempmute") || t.contains("мут")) {
            return "mute";
        }
        return t.isEmpty() ? "mute" : t;
    }

    /**
     * Возвращает готовую команду наказания. Основной источник — шаблон команды
     * из профиля сервера (muteCommand / banCommand): так команда всегда соответствует
     * настройкам сервера, а не догадкам модели. Если шаблон пуст, используется
     * команда от модели или стандартный шаблон.
     */
    public String commandFor(ServerProfile profile, String fallbackNick) {
        String finalNick = this.nick.isBlank() ? (fallbackNick == null ? "" : fallbackNick.trim()) : this.nick.trim();
        if (finalNick.isBlank()) {
            finalNick = "НикИгрока";
        }
        String typeNorm = this.normalizedType();
        String finalDuration = this.duration.isBlank() ? (typeNorm.equals("ban") ? "7d" : "30m") : this.duration.trim();
        String finalRule = this.rule.isBlank() ? "-" : this.rule.trim();

        String template = typeNorm.equals("ban") ? profile.banCommand : profile.muteCommand;
        if (template == null || template.isBlank()) {
            template = this.command;
        }
        if (template == null || template.isBlank()) {
            template = typeNorm.equals("ban")
                    ? "/tempban {nick} {duration} {rule}"
                    : "/tempmute {nick} {duration} {rule}";
        }
        String cmd = template.trim()
                .replace("{nick}", finalNick)
                .replace("{duration}", finalDuration)
                .replace("{rule}", finalRule)
                .replace("{type}", typeNorm);
        return cmd.startsWith("/") ? cmd : "/" + cmd;
    }
}
