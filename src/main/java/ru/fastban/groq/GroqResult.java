package ru.fastban.groq;
import ru.fastban.i18n.Lang;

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
        return new GroqResult(false, "", "", "", "", List.of(), Lang.tr("Нарушений не обнаружено"), "", "");
    }

    public String normalizedType() {
        String t = this.type.trim().toLowerCase(Locale.ROOT);
        String compact = t.replace("_", "").replace("-", "").replace(" ", "");
        if (compact.startsWith("ipban") || compact.startsWith("banip") || compact.contains(Lang.tr("ipбан"))
                || compact.contains(Lang.tr("банпоip"))) {
            return "ipban";
        }
        if (compact.startsWith("kick") || compact.contains(Lang.tr("кик"))) {
            return "kick";
        }
        if (compact.startsWith("warn") || compact.contains(Lang.tr("варн")) || compact.contains(Lang.tr("предупрежд"))) {
            return "warn";
        }
        if (compact.startsWith("ban") || compact.contains(Lang.tr("бан"))) {
            return "ban";
        }
        if (compact.startsWith("mute") || compact.startsWith("tempmute") || compact.contains(Lang.tr("мут"))) {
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
            finalNick = Lang.tr("НикИгрока");
        }
        String typeNorm = this.normalizedType();
        String finalDuration = durationFor(profile, typeNorm, this.duration);
        String finalRule = this.rule.isBlank() ? "-" : this.rule.trim();
        String finalReason = this.reason.isBlank() ? Lang.tr("не указана") : this.reason.trim();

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

    /** Итоговый срок: из ответа модели, иначе срок по умолчанию из профиля (или общий). */
    public static String durationFor(ServerProfile profile, String type, String rawDuration) {
        String normalizedType = CommandTemplate.normalizeType(type);
        if (rawDuration != null && !rawDuration.isBlank()) {
            return rawDuration.trim();
        }
        return durationDefaultForProfile(profile, normalizedType);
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
