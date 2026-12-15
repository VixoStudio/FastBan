package ru.fastban.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Загрузка и сохранение config/fastban/config.json и профилей серверов
 * в config/fastban/profiles/&lt;profile&gt;.json.
 */
public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path baseDir;
    private final Path configPath;
    private final Path profilesDir;
    private final List<ServerProfile> profiles = new ArrayList<>();
    private FastBanConfig config = new FastBanConfig();

    public ConfigManager(Path configDir) {
        this.baseDir = configDir.resolve("fastban");
        this.configPath = this.baseDir.resolve("config.json");
        this.profilesDir = this.baseDir.resolve("profiles");
        this.load();
    }

    public Path getBaseDir() {
        return this.baseDir;
    }

    public synchronized void load() {
        try {
            Files.createDirectories(this.profilesDir);
        } catch (IOException ignored) {
        }

        this.config = readJson(this.configPath, FastBanConfig.class, new FastBanConfig());
        this.normalizeConfig();

        this.profiles.clear();
        if (Files.isDirectory(this.profilesDir)) {
            try (Stream<Path> stream = Files.list(this.profilesDir)) {
                stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                        .sorted()
                        .forEach(path -> {
                            ServerProfile profile = readJson(path, ServerProfile.class, null);
                            if (profile != null) {
                                this.normalizeProfile(profile, stripExtension(path.getFileName().toString()));
                                this.profiles.add(profile);
                            }
                        });
            } catch (IOException ignored) {
            }
        }

        if (this.profiles.isEmpty()) {
            ServerProfile funTime = defaultFunTime();
            ServerProfile bixLand = defaultBixLand();
            this.profiles.add(funTime);
            this.profiles.add(bixLand);
            this.writeProfile(funTime);
            this.writeProfile(bixLand);
        }

        this.sortProfiles();
        if (this.findProfile(this.config.activeProfile) == null) {
            this.config.activeProfile = this.profiles.get(0).profileName;
            this.saveConfig();
        }
        // Создаём config.json сразу при первом запуске, чтобы все поля были видны и редактируемы.
        if (!Files.exists(this.configPath)) {
            this.saveConfig();
        }
    }

    public synchronized void saveConfig() {
        try {
            Files.createDirectories(this.baseDir);
            Files.writeString(this.configPath, GSON.toJson(this.config), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    public FastBanConfig getConfig() {
        return this.config;
    }

    public List<ServerProfile> getProfiles() {
        return Collections.unmodifiableList(this.profiles);
    }

    public ServerProfile findProfile(String name) {
        if (name == null) {
            return null;
        }
        for (ServerProfile profile : this.profiles) {
            if (name.equalsIgnoreCase(profile.profileName)) {
                return profile;
            }
        }
        return null;
    }

    public ServerProfile getActiveProfile() {
        ServerProfile profile = this.findProfile(this.config.activeProfile);
        if (profile != null) {
            return profile;
        }
        return this.profiles.isEmpty() ? null : this.profiles.get(0);
    }

    public synchronized void setActiveProfile(String name) {
        ServerProfile profile = this.findProfile(name);
        if (profile != null && !profile.profileName.equals(this.config.activeProfile)) {
            this.config.activeProfile = profile.profileName;
            this.saveConfig();
        }
    }

    /**
     * Сохраняет профиль. Если имя изменилось (originalName != profile.profileName),
     * старый файл удаляется, активный профиль переназначается на новое имя.
     */
    public synchronized void saveProfile(String originalName, ServerProfile profile) {
        String newName = normalizeName(profile.profileName);
        profile.profileName = newName;
        this.normalizeProfile(profile, newName);

        if (originalName != null && !originalName.equals(newName)) {
            try {
                Files.deleteIfExists(this.profilePath(originalName));
            } catch (IOException ignored) {
            }
            if (originalName.equalsIgnoreCase(this.config.activeProfile)) {
                this.config.activeProfile = newName;
            }
            ServerProfile duplicate = this.findProfile(newName);
            if (duplicate != null && duplicate != profile) {
                this.profiles.remove(duplicate);
            }
        }

        if (this.findProfile(newName) == null) {
            this.profiles.add(profile);
        }
        this.writeProfile(profile);
        this.sortProfiles();
        if (this.findProfile(this.config.activeProfile) == null) {
            this.config.activeProfile = newName;
        }
        this.saveConfig();
    }

    public synchronized ServerProfile createProfile() {
        String base = "Новый профиль";
        String name = base;
        int counter = 2;
        while (this.findProfile(name) != null) {
            name = base + " " + counter;
            counter++;
        }
        ServerProfile profile = new ServerProfile(
                name,
                "",
                "/tempmute {nick} {duration} {rule}",
                "/tempban {nick} {duration} {rule}",
                "Правила сервера (впиши сюда пункты и сроки наказаний):\n1.1 Пример пункта — мут 30m\n1.2 Пример пункта — бан 7d"
        );
        this.profiles.add(profile);
        this.writeProfile(profile);
        this.sortProfiles();
        return profile;
    }

    public synchronized boolean deleteProfile(ServerProfile profile) {
        if (profile == null || this.profiles.size() <= 1) {
            return false;
        }
        this.profiles.remove(profile);
        try {
            Files.deleteIfExists(this.profilePath(profile.profileName));
        } catch (IOException ignored) {
        }
        if (profile.profileName.equalsIgnoreCase(this.config.activeProfile)) {
            this.config.activeProfile = this.profiles.get(0).profileName;
            this.saveConfig();
        }
        return true;
    }

    /** Автопереключение активного профиля по адресу сервера при входе в игру. */
    public synchronized ServerProfile autoSwitchForServer(String address) {
        if (address == null || address.isBlank()) {
            return null;
        }
        String addr = address.trim().toLowerCase(Locale.ROOT);
        for (ServerProfile profile : this.profiles) {
            String host = profile.serverAddress == null ? "" : profile.serverAddress.trim().toLowerCase(Locale.ROOT);
            if (host.isEmpty()) {
                continue;
            }
            if (addr.equals(host) || addr.contains(host)) {
                if (!profile.profileName.equals(this.config.activeProfile)) {
                    this.config.activeProfile = profile.profileName;
                    this.saveConfig();
                }
                return profile;
            }
        }
        return null;
    }

    private void normalizeConfig() {
        if (this.config == null) {
            this.config = new FastBanConfig();
        }
        if (this.config.apiKey == null) {
            this.config.apiKey = "";
        }
        if (this.config.model == null || this.config.model.isBlank()) {
            this.config.model = FastBanConfig.DEFAULT_MODEL;
        }
        if (this.config.fallbackModel == null || this.config.fallbackModel.isBlank()) {
            this.config.fallbackModel = FastBanConfig.DEFAULT_FALLBACK_MODEL;
        }
        if (this.config.activeProfile == null) {
            this.config.activeProfile = "";
        }
    }

    private void normalizeProfile(ServerProfile profile, String fallbackName) {
        if (profile.profileName == null || profile.profileName.isBlank()) {
            profile.profileName = normalizeName(fallbackName);
        }
        if (profile.serverAddress == null) {
            profile.serverAddress = "";
        }
        if (profile.muteCommand == null) {
            profile.muteCommand = "";
        }
        if (profile.banCommand == null) {
            profile.banCommand = "";
        }
        if (profile.rulesText == null) {
            profile.rulesText = "";
        }
    }

    private void sortProfiles() {
        this.profiles.sort(Comparator
                .comparingInt((ServerProfile p) -> {
                    if ("FunTime".equalsIgnoreCase(p.profileName)) {
                        return 0;
                    }
                    if ("BixLand".equalsIgnoreCase(p.profileName)) {
                        return 1;
                    }
                    return 2;
                })
                .thenComparing(p -> p.profileName == null ? "" : p.profileName.toLowerCase(Locale.ROOT))
                .thenComparingInt(System::identityHashCode));
    }

    private void writeProfile(ServerProfile profile) {
        try {
            Files.createDirectories(this.profilesDir);
            Files.writeString(this.profilePath(profile.profileName), GSON.toJson(profile), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }

    private Path profilePath(String name) {
        return this.profilesDir.resolve(safeFileName(name) + ".json");
    }

    private static String normalizeName(String name) {
        String result = name == null ? "" : name.trim();
        return result.isEmpty() ? "profile" : result;
    }

    private static String safeFileName(String name) {
        String result = normalizeName(name).replaceAll("[\\\\/:*?\"<>|]", "_");
        return result.isEmpty() ? "profile" : result;
    }

    private static String stripExtension(String fileName) {
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return fileName.substring(0, fileName.length() - 5);
        }
        return fileName;
    }

    private static <T> T readJson(Path path, Class<T> type, T fallback) {
        if (!Files.exists(path)) {
            return fallback;
        }
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            T value = GSON.fromJson(raw, type);
            return value != null ? value : fallback;
        } catch (Exception e) {
            try {
                Files.copy(path, path.resolveSibling(path.getFileName().toString() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
            }
            return fallback;
        }
    }

    private static ServerProfile defaultFunTime() {
        return new ServerProfile(
                "FunTime",
                "funtime.su",
                "/tempmute {nick} {duration} {rule}",
                "/tempban {nick} {duration} {rule}",
                """
                Правила чата FunTime (пример — отредактируй под актуальные правила сервера)

                2.1 Оскорбление игроков и их родственников — мут 30m, при повторе 2h.
                2.2 Нецензурная лексика, в том числе завуалированная (разбитая символами, цифрами, опечатками) — мут 15m.
                2.3 Реклама других серверов и сторонних ресурсов — бан 7d.
                2.4 Спам и флуд одинаковыми сообщениями — мут 10m.
                2.5 Провокации и разжигание конфликтов — мут 1h.
                2.6 Обман и мошенничество в сделках — бан 14d.
                2.7 Продажа игровых ценностей за реальные деньги — бан 30d.
                2.8 Разглашение личных данных других игроков — бан permanent.
                """
        );
    }

    private static ServerProfile defaultBixLand() {
        return new ServerProfile(
                "BixLand",
                "bixland.ru",
                "/mute {nick} {duration} {rule}",
                "/ban {nick} {duration} {rule}",
                """
                Правила чата BixLand (пример — отредактируй под актуальные правила сервера)

                1.1 Неуважение к игрокам и администрации — мут 1h.
                1.2 Нецензурная лексика, в том числе замаскированная — мут 30m.
                1.3 Реклама сторонних серверов и сайтов — бан 30d.
                1.4 Флуд и спам — мут 20m.
                1.5 Попытка обхода мута с другого аккаунта — бан 7d.
                1.6 Токсичное поведение и провокации — мут 2h.
                1.7 Продажа аккаунтов и вещей за реальные деньги — бан permanent.
                """
        );
    }
}
