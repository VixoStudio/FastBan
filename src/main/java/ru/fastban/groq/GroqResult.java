package ru.fastban.groq;

import ru.fastban.command.CommandTemplate;
import ru.fastban.command.ReasonMode;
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
        String command,
        String explain
) {
    public GroqResult {
        nick = nick == null ? "" : nick;
        type = type == null ? "" : type;
        duration = duration == null ? "" : duration;
        rule = rule == null ? "" : rule;
        triggers = triggers == null ? List.of() : List.copyOf(triggers);
        reason = reason == null ? "" : reason;
        command = command == null ? "" : command;
        explain = explain == null ? "" : explain;
    }

    /** Совместимость со старыми вызовами без поля explain (пояснение). */
    public GroqResult(boolean violation, String nick, String type, String duration, String rule,
                      List<String> triggers, String reason, String command) {
        this(violation, nick, type, duration, rule, triggers, reason, command, "");
    }

    public static GroqResult clean() {
        return new GroqResult(false, "", "", "", "", List.of(), "Нарушений не обнаружено", "", "");
    }

    public String normalizedType() {
        String t = this.type.trim().toLowerCase(Locale.ROOT);
        String compact = t.replace("_", "").replace("-", "").replace(" ", "");
        if (compact.startsWith("ipban") || compact.startsWith("banip") || compact.contains("ipбан")
                || compact.contains("банпоip")) {
            return "ipban";
        }
        if (compact.startsWith("kick") || compact.contains("кик")) {
            return "kick";
        }
        if (compact.startsWith("warn") || compact.contains("варн") || compact.contains("предупрежд")) {
            return "warn";
        }
        if (compact.startsWith("ban") || compact.contains("бан")) {
            return "ban";
        }
        if (compact.startsWith("mute") || compact.startsWith("tempmute") || compact.contains("мут")) {
            return "mute";
        }
        return t.isEmpty() ? "mute" : t;
    }

    /**
     * Возвращает готовую команду наказания по шаблону профиля сервера.
     * Порядок аргументов и режим подстановки {reason} задаются в умной настройке профиля;
     * модель команду не придумывает. fallbackNick (уже проверенный ник из чата) важнее
     * ника из ответа модели, если он передан.
     */
    public String commandFor(ServerProfile profile, String fallbackNick) {
        String finalNick = fallbackNick == null || fallbackNick.isBlank()
                ? this.nick.trim() : fallbackNick.trim();
        if (finalNick.isBlank()) {
            finalNick = "НикИгрока";
        }
        String typeNorm = this.normalizedType();
        String defaultDuration = durationDefaultForProfile(profile, typeNorm);
        String finalDuration = this.duration.isBlank() ? defaultDuration : this.duration.trim();
        String finalRule = this.rule.isBlank() ? "-" : this.rule.trim();
        String finalReason = this.reason.isBlank() ? "не указана" : this.reason.trim();

        String template = CommandTemplate.templateForProfile(profile, typeNorm);
        if (template.isBlank() && !this.command.isBlank()) {
            template = this.command.trim();
        }
        if (template.isBlank()) {
            template = CommandTemplate.defaultTemplateFor(typeNorm);
        }
        ReasonMode mode = CommandTemplate.modeForProfile(profile, typeNorm);
        return CommandTemplate.render(template, mode, typeNorm, finalNick, finalDuration, finalRule, finalReason);
    }

    private static String durationDefaultForProfile(ServerProfile profile, String type) {
        if (profile != null) {
            String custom = switch (type) {
                case "ban" -> profile.defaultBanDuration;
                case "ipban" -> profile.defaultIpBanDuration;
                case "mute" -> profile.defaultMuteDuration;
                default -> "";
            };
            if (custom != null && !custom.isBlank()) {
                return custom.trim();
            }
        }
        return CommandTemplate.defaultDurationFor(type);
    }
}
