package ru.fastban.config;

/** Профиль сервера: config/fastban/profiles/&lt;profile&gt;.json */
public final class ServerProfile {
    public String profileName = "";
    public String serverAddress = "";
    public String muteCommand = "/tempmute {nick} {duration} {rule}";
    public String banCommand = "/tempban {nick} {duration} {rule}";
    public String rulesText = "";

    public ServerProfile() {
    }

    public ServerProfile(String profileName, String serverAddress, String muteCommand, String banCommand, String rulesText) {
        this.profileName = profileName;
        this.serverAddress = serverAddress;
        this.muteCommand = muteCommand;
        this.banCommand = banCommand;
        this.rulesText = rulesText;
    }

    public ServerProfile copy() {
        return new ServerProfile(this.profileName, this.serverAddress, this.muteCommand, this.banCommand, this.rulesText);
    }
}
