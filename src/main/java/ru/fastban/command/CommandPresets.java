package ru.fastban.command;
import ru.fastban.i18n.Lang;

import java.util.List;

/** Сборник типовых команд наказаний для умной настройки профиля: мут, бан, IP-бан, кик, варн. */
public final class CommandPresets {
    public record Preset(String label, String template) {
    }

    private static final List<Preset> MUTE = List.of(
            new Preset(Lang.tr("/tempmute ник срок причина"), "/tempmute {nick} {duration} {reason}"),
            new Preset(Lang.tr("/tempmute ник причина срок"), "/tempmute {nick} {reason} {duration}"),
            new Preset(Lang.tr("/mute ник срок причина"), "/mute {nick} {duration} {reason}"),
            new Preset(Lang.tr("/mute ник причина срок"), "/mute {nick} {reason} {duration}"),
            new Preset(Lang.tr("/mute ник причина"), "/mute {nick} {reason}"),
            new Preset(Lang.tr("/tempmute ник срок пункт"), "/tempmute {nick} {duration} {rule}")
    );

    private static final List<Preset> BAN = List.of(
            new Preset(Lang.tr("/tempban ник срок причина"), "/tempban {nick} {duration} {reason}"),
            new Preset(Lang.tr("/tempban ник причина срок"), "/tempban {nick} {reason} {duration}"),
            new Preset(Lang.tr("/ban ник причина"), "/ban {nick} {reason}"),
            new Preset(Lang.tr("/ban ник срок причина"), "/ban {nick} {duration} {reason}"),
            new Preset(Lang.tr("/ban ник причина срок"), "/ban {nick} {reason} {duration}"),
            new Preset(Lang.tr("/tempban ник срок пункт"), "/tempban {nick} {duration} {rule}")
    );

    private static final List<Preset> IPBAN = List.of(
            new Preset(Lang.tr("/ipban ник причина"), "/ipban {nick} {reason}"),
            new Preset(Lang.tr("/banip ник причина"), "/banip {nick} {reason}"),
            new Preset(Lang.tr("/ipban ник причина срок"), "/ipban {nick} {reason} {duration}"),
            new Preset(Lang.tr("/banip ник срок причина"), "/banip {nick} {duration} {reason}"),
            new Preset(Lang.tr("/ipban ник срок пункт"), "/ipban {nick} {duration} {rule}"),
            new Preset(Lang.tr("/ipban ник"), "/ipban {nick}")
    );

    private static final List<Preset> KICK = List.of(
            new Preset(Lang.tr("/kick ник причина"), "/kick {nick} {reason}"),
            new Preset(Lang.tr("/kick ник причина пункт"), "/kick {nick} {reason} {rule}"),
            new Preset(Lang.tr("/kick ник"), "/kick {nick}"),
            new Preset(Lang.tr("/kick ник пункт причина"), "/kick {nick} {rule} {reason}")
    );

    private static final List<Preset> WARN = List.of(
            new Preset(Lang.tr("/warn ник причина"), "/warn {nick} {reason}"),
            new Preset(Lang.tr("/warn ник причина пункт"), "/warn {nick} {reason} {rule}"),
            new Preset(Lang.tr("/warn ник"), "/warn {nick}"),
            new Preset(Lang.tr("/warnings add ник причина"), "/warnings add {nick} {reason}")
    );

    private CommandPresets() {
    }

    public static List<Preset> forType(String type) {
        return switch (CommandTemplate.normalizeType(type)) {
            case "ban" -> BAN;
            case "ipban" -> IPBAN;
            case "kick" -> KICK;
            case "warn" -> WARN;
            default -> MUTE;
        };
    }
}
