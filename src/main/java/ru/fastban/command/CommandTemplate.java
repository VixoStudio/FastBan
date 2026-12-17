package ru.fastban.command;

import ru.fastban.config.ServerProfile;
import ru.fastban.i18n.Lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбор и сборка шаблонов команд наказания.
 * Шаблон — это команда и аргументы через пробел, например:
 *   /tempmute {nick} {duration} {reason}
 *   /mute {nick} {reason} {duration}
 * Поддерживаемые виды наказаний: mute, ban, ipban, kick, warn.
 * Порядок аргументов можно менять, а {reason} раскрывается по выбранному ReasonMode.
 */
public final class CommandTemplate {
    public static final String PLACEHOLDER_NICK = "{nick}";
    public static final String PLACEHOLDER_DURATION = "{duration}";
    public static final String PLACEHOLDER_REASON = "{reason}";
    public static final String PLACEHOLDER_RULE = "{rule}";

    /** Все виды наказаний, для которых в профиле есть свой шаблон и режим причины. */
    public static final List<String> TYPES = List.of("mute", "ban", "ipban", "kick", "warn");

    public static final List<String> CORE_PLACEHOLDERS = List.of(
            PLACEHOLDER_NICK, PLACEHOLDER_DURATION, PLACEHOLDER_REASON, PLACEHOLDER_RULE
    );

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Zа-яА-Я_]+)}");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private CommandTemplate() {
    }

    /** Приводит вид наказания к каноническому ключу (mute|ban|ipban|kick|warn). */
    public static String normalizeType(String type) {
        String t = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        t = t.replace("_", "").replace("-", "").replace(" ", "");
        return switch (t) {
            case "ipban", "banip", "ipbanned", "банпоip", "ipбан" -> "ipban";
            case "ban", "бан" -> "ban";
            case "kick", "кик" -> "kick";
            case "warn", "warning", "варн", "предупреждение" -> "warn";
            case "mute", "tempmute", "мут" -> "mute";
            default -> "mute";
        };
    }

    public static String labelRu(String type) {
        return switch (normalizeType(type)) {
            case "ban" -> Lang.tr("бан");
            case "ipban" -> Lang.tr("IP-бан");
            case "kick" -> Lang.tr("кик");
            case "warn" -> Lang.tr("предупреждение");
            default -> Lang.tr("мут");
        };
    }

    public static String defaultTemplateFor(String type) {
        return switch (normalizeType(type)) {
            case "ban" -> ServerProfile.DEFAULT_BAN_COMMAND;
            case "ipban" -> ServerProfile.DEFAULT_IPBAN_COMMAND;
            case "kick" -> ServerProfile.DEFAULT_KICK_COMMAND;
            case "warn" -> ServerProfile.DEFAULT_WARN_COMMAND;
            default -> ServerProfile.DEFAULT_MUTE_COMMAND;
        };
    }

    public static String defaultModeFor(String type) {
        return switch (normalizeType(type)) {
            case "ban" -> ServerProfile.DEFAULT_BAN_REASON_MODE;
            case "ipban" -> ServerProfile.DEFAULT_IPBAN_REASON_MODE;
            case "kick" -> ServerProfile.DEFAULT_KICK_REASON_MODE;
            case "warn" -> ServerProfile.DEFAULT_WARN_REASON_MODE;
            default -> ServerProfile.DEFAULT_MUTE_REASON_MODE;
        };
    }

    public static String defaultDurationFor(String type) {
        return switch (normalizeType(type)) {
            case "ban" -> ServerProfile.DEFAULT_BAN_DURATION;
            case "ipban" -> ServerProfile.DEFAULT_IPBAN_DURATION;
            case "kick" -> ServerProfile.DEFAULT_KICK_DURATION;
            case "warn" -> ServerProfile.DEFAULT_WARN_DURATION;
            default -> ServerProfile.DEFAULT_MUTE_DURATION;
        };
    }

    /** Приводит шаблон к виду "/команда арг1 арг2": ведущий слэш, одиночные пробелы. */
    public static String normalize(String raw, String fallback) {
        String value = raw == null ? "" : SPACES.matcher(raw.trim()).replaceAll(" ");
        if (value.isEmpty()) {
            value = fallback == null ? "" : SPACES.matcher(fallback.trim()).replaceAll(" ");
        }
        if (value.isEmpty()) {
            return "";
        }
        if (!value.startsWith("/")) {
            value = "/" + value;
        }
        return "/".equals(value) && fallback != null && !fallback.isBlank()
                ? normalize(fallback, "")
                : value;
    }

    public static String base(String template) {
        String value = normalize(template, "");
        if (value.isEmpty()) {
            return "";
        }
        int space = value.indexOf(' ');
        return space < 0 ? value : value.substring(0, space);
    }

    public static List<String> args(String template) {
        String value = normalize(template, "");
        if (value.isEmpty()) {
            return new ArrayList<>();
        }
        String[] parts = value.split(" ");
        if (parts.length <= 1) {
            return new ArrayList<>();
        }
        return new ArrayList<>(Arrays.asList(parts).subList(1, parts.length));
    }

    public static String build(String baseCommand, List<String> args) {
        String base = baseCommand == null ? "" : baseCommand.trim();
        if (!base.isEmpty() && !base.startsWith("/")) {
            base = "/" + base;
        }
        if (args == null || args.isEmpty()) {
            return base;
        }
        List<String> clean = new ArrayList<>();
        for (String arg : args) {
            if (arg != null && !arg.isBlank()) {
                clean.add(SPACES.matcher(arg.trim()).replaceAll(" "));
            }
        }
        if (clean.isEmpty()) {
            return base;
        }
        return base.isEmpty() ? String.join(" ", clean) : base + " " + String.join(" ", clean);
    }

    /** Меняет местами аргумент index с соседним (delta = -1 влево, +1 вправо). */
    public static String moveArg(String template, int index, int delta) {
        String value = normalize(template, "");
        List<String> args = args(value);
        int target = index + delta;
        if (index < 0 || index >= args.size() || target < 0 || target >= args.size()) {
            return value;
        }
        String tmp = args.get(index);
        args.set(index, args.get(target));
        args.set(target, tmp);
        return build(base(value), args);
    }

    /** Добавляет плейсхолдер в конец шаблона, если его там ещё нет. */
    public static String appendArg(String template, String placeholder) {
        String value = normalize(template, "");
        String token = placeholder == null ? "" : placeholder.trim();
        if (token.isEmpty()) {
            return value;
        }
        List<String> args = args(value);
        for (String arg : args) {
            if (arg.equalsIgnoreCase(token)) {
                return value;
            }
        }
        args.add(token);
        String baseCommand = base(value);
        if (baseCommand.isEmpty()) {
            baseCommand = "/mute";
        }
        return build(baseCommand, args);
    }

    public static boolean hasPlaceholder(String template, String placeholder) {
        return template != null && placeholder != null && template.toLowerCase(Locale.ROOT)
                .contains(placeholder.toLowerCase(Locale.ROOT));
    }

    /** Собирает готовую команду по шаблону. */
    public static String render(String template, ReasonMode mode, String type, String nick, String duration,
                                String rule, String reason) {
        String tpl = normalize(template, "");
        if (tpl.isEmpty()) {
            return "";
        }
        String typeValue = normalizeType(type);
        ReasonMode reasonMode = mode == null ? ReasonMode.BOTH : mode;
        String nickValue = cleanValue(nick, "НикИгрока", 32).replace(' ', '_');
        String durationFallback = defaultDurationFor(typeValue);
        String durationValue = cleanValue(duration, durationFallback, 24).replace(' ', '_');
        String ruleValue = cleanValue(rule, "-", 24).replace(' ', '_');
        String reasonText = cleanValue(reason, "не указана", 80);
        String reasonValue = cleanValue(reasonMode.expand(ruleValue, reasonText), "не указана", 140);

        String[] tokens = tpl.split(" ");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < tokens.length; i++) {
            String expanded = replacePlaceholders(tokens[i], typeValue, nickValue, durationValue, ruleValue,
                    reasonText, reasonValue);
            expanded = expanded.trim();
            if (expanded.isEmpty()) {
                continue;
            }
            // Если плейсхолдер с пробелами стоит не последним — склеиваем пробелы подчёркиваниями,
            // чтобы не сломать порядок аргументов команды.
            if (i < tokens.length - 1) {
                expanded = SPACES.matcher(expanded).replaceAll("_");
            }
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(expanded);
        }
        String result = out.toString().trim();
        if (result.isEmpty()) {
            return "";
        }
        return result.startsWith("/") ? result : "/" + result;
    }

    public static String renderForProfile(ServerProfile profile, String type, String nick, String duration,
                                          String rule, String reason) {
        String normalizedType = normalizeType(type);
        String template = templateForProfile(profile, normalizedType);
        ReasonMode mode = modeForProfile(profile, normalizedType);
        return render(template, mode, normalizedType, nick, duration, rule, reason);
    }

    public static String templateForProfile(ServerProfile profile, String type) {
        String normalizedType = normalizeType(type);
        if (profile == null) {
            return defaultTemplateFor(normalizedType);
        }
        String template = switch (normalizedType) {
            case "ban" -> profile.banCommand;
            case "ipban" -> profile.ipBanCommand;
            case "kick" -> profile.kickCommand;
            case "warn" -> profile.warnCommand;
            default -> profile.muteCommand;
        };
        String fallback = defaultTemplateFor(normalizedType);
        if (template == null || template.isBlank()) {
            template = fallback;
        }
        return normalize(template, fallback);
    }

    public static void setTemplateForProfile(ServerProfile profile, String type, String template) {
        if (profile == null) {
            return;
        }
        String normalizedType = normalizeType(type);
        String value = normalize(template, defaultTemplateFor(normalizedType));
        switch (normalizedType) {
            case "ban" -> profile.banCommand = value;
            case "ipban" -> profile.ipBanCommand = value;
            case "kick" -> profile.kickCommand = value;
            case "warn" -> profile.warnCommand = value;
            default -> profile.muteCommand = value;
        }
    }

    public static ReasonMode modeForProfile(ServerProfile profile, String type) {
        String normalizedType = normalizeType(type);
        if (profile == null) {
            return ReasonMode.fromKey(defaultModeFor(normalizedType));
        }
        String mode = switch (normalizedType) {
            case "ban" -> profile.banReasonMode;
            case "ipban" -> profile.ipBanReasonMode;
            case "kick" -> profile.kickReasonMode;
            case "warn" -> profile.warnReasonMode;
            default -> profile.muteReasonMode;
        };
        return ReasonMode.fromKey(mode == null || mode.isBlank() ? defaultModeFor(normalizedType) : mode);
    }

    public static void setModeForProfile(ServerProfile profile, String type, String modeKey) {
        if (profile == null) {
            return;
        }
        String normalizedType = normalizeType(type);
        String key = ReasonMode.fromKey(modeKey == null || modeKey.isBlank() ? defaultModeFor(normalizedType) : modeKey).key();
        switch (normalizedType) {
            case "ban" -> profile.banReasonMode = key;
            case "ipban" -> profile.ipBanReasonMode = key;
            case "kick" -> profile.kickReasonMode = key;
            case "warn" -> profile.warnReasonMode = key;
            default -> profile.muteReasonMode = key;
        }
    }

    /** Пример команды для предпросмотра в окне умной настройки. */
    public static String preview(String template, ReasonMode mode) {
        return render(template, mode, "mute", "Alex", "30m", "2.1", "Оскорбление игроков");
    }

    public static String preview(String template, ReasonMode mode, String type) {
        String normalizedType = normalizeType(type);
        String duration = switch (normalizedType) {
            case "ban" -> "7d";
            case "ipban" -> "permanent";
            case "kick", "warn" -> "";
            default -> "30m";
        };
        return render(template, mode, normalizedType, "Alex", duration, "2.1", "Оскорбление игроков");
    }

    private static String replacePlaceholders(String token, String type, String nick, String duration,
                                              String rule, String reasonText, String reasonValue) {
        Matcher matcher = PLACEHOLDER.matcher(token);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1).toLowerCase(Locale.ROOT);
            String replacement = switch (key) {
                case "nick", "player" -> nick;
                case "duration", "time" -> duration;
                case "rule" -> rule;
                case "reason" -> reasonValue;
                case "reasontext", "reason_text" -> reasonText;
                case "type" -> type;
                case "punishment" -> labelRu(type);
                default -> matcher.group(0);
            };
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String cleanValue(String raw, String fallback, int maxLength) {
        String value = raw == null ? "" : SPACES.matcher(raw.replace('\n', ' ').replace('\r', ' ').trim()).replaceAll(" ");
        if (value.isEmpty()) {
            value = fallback == null ? "" : fallback;
        }
        if (value.length() > maxLength) {
            value = value.substring(0, maxLength).trim();
        }
        return value;
    }
}
