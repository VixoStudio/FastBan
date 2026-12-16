package ru.fastban.config;

/**
 * Профиль сервера: config/fastban/profiles/&lt;profile&gt;.json.
 * Поддерживает все основные виды наказаний: мут, бан, IP-бан, кик и предупреждение —
 * у каждого вида свой шаблон команды и свой режим подстановки {reason}.
 */
public final class ServerProfile {
    public static final String DEFAULT_MUTE_COMMAND = "/tempmute {nick} {duration} {reason}";
    public static final String DEFAULT_BAN_COMMAND = "/tempban {nick} {duration} {reason}";
    public static final String DEFAULT_IPBAN_COMMAND = "/ipban {nick} {reason}";
    public static final String DEFAULT_KICK_COMMAND = "/kick {nick} {reason}";
    public static final String DEFAULT_WARN_COMMAND = "/warn {nick} {reason}";
    public static final String DEFAULT_MUTE_REASON_MODE = "both";
    public static final String DEFAULT_BAN_REASON_MODE = "explain";
    public static final String DEFAULT_IPBAN_REASON_MODE = "explain";
    public static final String DEFAULT_KICK_REASON_MODE = "both";
    public static final String DEFAULT_WARN_REASON_MODE = "both";
    public static final String DEFAULT_MUTE_DURATION = "30m";
    public static final String DEFAULT_BAN_DURATION = "7d";
    public static final String DEFAULT_IPBAN_DURATION = "permanent";
    public static final String DEFAULT_KICK_DURATION = "";
    public static final String DEFAULT_WARN_DURATION = "";

    public String profileName = "";
    public String serverAddress = "";
    public String muteCommand = DEFAULT_MUTE_COMMAND;
    public String banCommand = DEFAULT_BAN_COMMAND;
    public String ipBanCommand = DEFAULT_IPBAN_COMMAND;
    public String kickCommand = DEFAULT_KICK_COMMAND;
    public String warnCommand = DEFAULT_WARN_COMMAND;
    public String muteReasonMode = DEFAULT_MUTE_REASON_MODE;
    public String banReasonMode = DEFAULT_BAN_REASON_MODE;
    public String ipBanReasonMode = DEFAULT_IPBAN_REASON_MODE;
    public String kickReasonMode = DEFAULT_KICK_REASON_MODE;
    public String warnReasonMode = DEFAULT_WARN_REASON_MODE;
    /** Сроки по умолчанию, если модель не указала срок (подставляются в {duration}). */
    public String defaultMuteDuration = DEFAULT_MUTE_DURATION;
    public String defaultBanDuration = DEFAULT_BAN_DURATION;
    public String defaultIpBanDuration = DEFAULT_IPBAN_DURATION;
    public String rulesText = "";

    public ServerProfile() {
    }

    public ServerProfile(String profileName, String serverAddress, String muteCommand, String banCommand, String rulesText) {
        this(profileName, serverAddress, muteCommand, banCommand, DEFAULT_MUTE_REASON_MODE, DEFAULT_BAN_REASON_MODE, rulesText);
    }

    public ServerProfile(String profileName, String serverAddress, String muteCommand, String banCommand,
                         String muteReasonMode, String banReasonMode, String rulesText) {
        this.profileName = profileName;
        this.serverAddress = serverAddress;
        this.muteCommand = muteCommand;
        this.banCommand = banCommand;
        this.muteReasonMode = muteReasonMode;
        this.banReasonMode = banReasonMode;
        this.rulesText = rulesText;
    }

    public ServerProfile copy() {
        ServerProfile copy = new ServerProfile(this.profileName, this.serverAddress, this.muteCommand, this.banCommand,
                this.muteReasonMode, this.banReasonMode, this.rulesText);
        copy.ipBanCommand = this.ipBanCommand;
        copy.kickCommand = this.kickCommand;
        copy.warnCommand = this.warnCommand;
        copy.ipBanReasonMode = this.ipBanReasonMode;
        copy.kickReasonMode = this.kickReasonMode;
        copy.warnReasonMode = this.warnReasonMode;
        copy.defaultMuteDuration = this.defaultMuteDuration;
        copy.defaultBanDuration = this.defaultBanDuration;
        copy.defaultIpBanDuration = this.defaultIpBanDuration;
        return copy;
    }
}
