package ru.fastban.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import ru.fastban.command.CommandTemplate;
import ru.fastban.command.ReasonMode;
import ru.fastban.config.LlmProvider;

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
 *
 * Профиль создаётся «с нуля»: только название и сводка правил, без
 * предзаполненных чужих правил. Команды наказаний настраиваются отдельно
 * в окне умной настройки.
 */
public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path baseDir;
    private final Path configPath;
    private final Path profilesDir;
    private final List<ServerProfile> profiles = new ArrayList<>();
    private FastBanConfig config = new FastBanConfig();
    /** Версия списка профилей: меняется при загрузке, создании, удалении и сохранении. */
    private int profilesRevision;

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
            ServerProfile blank = blankProfile("Мой сервер");
            this.profiles.add(blank);
            this.writeProfile(blank);
        }

        this.sortProfiles();
        this.profilesRevision++;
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
            writeAtomic(this.configPath, GSON.toJson(this.config));
        } catch (IOException ignored) {
        }
    }

    /** Атомарная запись: сначала во временный файл, затем переименование. */
    private static void writeAtomic(Path target, String content) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName().toString() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException atomicFailed) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public FastBanConfig getConfig() {
        return this.config;
    }

    public List<ServerProfile> getProfiles() {
        return Collections.unmodifiableList(this.profiles);
    }

    public int getProfilesRevision() {
        return this.profilesRevision;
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
        this.profilesRevision++;
        if (this.findProfile(this.config.activeProfile) == null) {
            this.config.activeProfile = newName;
        }
        this.saveConfig();
    }

    /** Создаёт новый пустой профиль: без чужих правил и примеров. */
    public synchronized ServerProfile createProfile() {
        String base = "Новый профиль";
        String name = base;
        int counter = 2;
        while (this.findProfile(name) != null) {
            name = base + " " + counter;
            counter++;
        }
        ServerProfile profile = blankProfile(name);
        this.profiles.add(profile);
        this.writeProfile(profile);
        this.sortProfiles();
        this.profilesRevision++;
        return profile;
    }

    public synchronized boolean deleteProfile(ServerProfile profile) {
        if (profile == null || this.profiles.size() <= 1) {
            return false;
        }
        this.profiles.remove(profile);
        this.profilesRevision++;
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
        return this.autoSwitchForServer(address, null);
    }

    /**
     * Автопереключение профиля по адресу сервера. Профиль может хранить один адрес
     * или несколько через запятую/пробел; порт в адресе профиля необязателен.
     * Совпадает точный адрес, поддомен указанного домена или IP-адрес подключения.
     */
    public synchronized ServerProfile autoSwitchForServer(String address, String connectionAddress) {
        HostPort primary = HostPort.parse(address);
        HostPort secondary = HostPort.parse(connectionAddress);
        if (primary == null && secondary == null) {
            return null;
        }
        for (ServerProfile profile : this.profiles) {
            for (String rawToken : addressTokens(profile.serverAddress)) {
                HostPort token = HostPort.parse(rawToken);
                if (token == null) {
                    continue;
                }
                if (token.matches(primary) || token.matches(secondary)) {
                    if (!profile.profileName.equals(this.config.activeProfile)) {
                        this.config.activeProfile = profile.profileName;
                        this.saveConfig();
                    }
                    return profile;
                }
            }
        }
        return null;
    }

    /** Адреса профиля: один или несколько через пробел, запятую или точку с запятой. */
    private static List<String> addressTokens(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[\\s,;]+")) {
            String token = part.trim();
            if (!token.isEmpty()) {
                out.add(token);
            }
        }
        return out;
    }

    /** Адрес вида host, host:port или [ipv6]:port. */
    private static final class HostPort {
        final String host;
        final String port;

        private HostPort(String host, String port) {
            this.host = host;
            this.port = port;
        }

        static HostPort parse(String raw) {
            if (raw == null) {
                return null;
            }
            String value = raw.trim().toLowerCase(Locale.ROOT);
            if (value.isEmpty()) {
                return null;
            }
            if (value.startsWith("[") && value.contains("]")) {
                // IPv6 в квадратных скобках: [::1]:25565.
                int end = value.indexOf(']');
                String host = value.substring(1, end);
                String rest = value.substring(end + 1);
                String port = rest.startsWith(":") && rest.length() > 1 ? rest.substring(1) : null;
                return new HostPort(host, port);
            }
            int colon = value.indexOf(':');
            if (colon > 0 && value.indexOf(':', colon + 1) < 0
                    && value.length() > colon + 1 && value.substring(colon + 1).matches("\\d{1,5}")) {
                return new HostPort(value.substring(0, colon), value.substring(colon + 1));
            }
            return new HostPort(value, null);
        }

        /** Точный адрес или поддомен; порт учитывается, только если указан в обоих адресах. */
        boolean matches(HostPort other) {
            if (other == null || this.host.isEmpty() || other.host.isEmpty()) {
                return false;
            }
            if (!other.host.equals(this.host) && !other.host.endsWith("." + this.host)) {
                return false;
            }
            return this.port == null || other.port == null || this.port.equals(other.port);
        }
    }

    private void normalizeConfig() {
        if (this.config == null) {
            this.config = new FastBanConfig();
        }
        if (this.config.apiKey == null) {
            this.config.apiKey = "";
        }
        String rawProvider = this.config.provider == null ? "" : this.config.provider.trim().toLowerCase(Locale.ROOT);
        // Старый конфиг без provider или с удалённым Pollinations переводится на OVH AI.
        boolean wasPollinations = rawProvider.isEmpty() || "pollinations".equals(rawProvider);
        LlmProvider p = LlmProvider.fromId(rawProvider.isEmpty() ? "ovh" : rawProvider);
        boolean changed = !p.id.equals(this.config.provider);
        this.config.provider = p.id;
        if (this.config.providerKeys == null) {
            this.config.providerKeys = new java.util.HashMap<>();
            changed = true;
        }
        if (this.config.providerKeyPools == null) {
            this.config.providerKeyPools = new java.util.HashMap<>();
            changed = true;
        }

        // Чистим старую карту одиночных ключей.
        java.util.Iterator<java.util.Map.Entry<String, String>> legacyIter = this.config.providerKeys.entrySet().iterator();
        while (legacyIter.hasNext()) {
            java.util.Map.Entry<String, String> entry = legacyIter.next();
            String clean = FastBanConfig.sanitizeKey(entry.getValue());
            if (entry.getKey() == null || entry.getKey().isBlank() || clean.isEmpty() || !isKnownProviderId(entry.getKey())) {
                legacyIter.remove();
                changed = true;
            } else if (!clean.equals(entry.getValue())) {
                entry.setValue(clean);
                changed = true;
            }
        }

        // Синхронизируем пулы ключей и первое значение в providerKeys.
        for (LlmProvider provider : LlmProvider.values()) {
            java.util.LinkedHashSet<String> keys = new java.util.LinkedHashSet<>();
            java.util.List<String> pool = this.config.providerKeyPools.get(provider.id);
            if (pool != null) {
                for (String raw : pool) {
                    String clean = FastBanConfig.sanitizeKey(raw);
                    if (!clean.isEmpty()) {
                        keys.add(clean);
                    }
                }
            }
            String single = FastBanConfig.sanitizeKey(this.config.providerKeys.get(provider.id));
            if (!single.isEmpty()) {
                keys.add(single);
            }
            if (keys.isEmpty()) {
                if (this.config.providerKeyPools.remove(provider.id) != null) {
                    changed = true;
                }
                if (this.config.providerKeys.remove(provider.id) != null) {
                    changed = true;
                }
            } else {
                java.util.List<String> cleaned = new java.util.ArrayList<>(keys);
                if (!cleaned.equals(this.config.providerKeyPools.get(provider.id))) {
                    this.config.providerKeyPools.put(provider.id, cleaned);
                    changed = true;
                }
                if (!keys.iterator().next().equals(this.config.providerKeys.get(provider.id))) {
                    this.config.providerKeys.put(provider.id, keys.iterator().next());
                    changed = true;
                }
            }
        }
        // Чистим пулы неизвестных id, оставшиеся от старых сборок.
        java.util.Iterator<java.util.Map.Entry<String, java.util.List<String>>> poolIter =
                this.config.providerKeyPools.entrySet().iterator();
        while (poolIter.hasNext()) {
            java.util.Map.Entry<String, java.util.List<String>> entry = poolIter.next();
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()
                    || !isKnownProviderId(entry.getKey())) {
                poolIter.remove();
                changed = true;
            }
        }

        // Ключ из старого общего поля apiKey переносим текущему провайдеру,
        // если у него ещё нет сохранённого ключа в картах.
        String currentKey = FastBanConfig.sanitizeKey(this.config.apiKey);
        java.util.List<String> storedPool = this.config.providerKeyPools.get(p.id);
        String storedSingle = FastBanConfig.sanitizeKey(this.config.providerKeys.get(p.id));
        boolean hasStored = (storedPool != null && !storedPool.isEmpty()) || !storedSingle.isEmpty();
        if (wasPollinations && !currentKey.isEmpty() && !hasStored) {
            // Очень старый конфиг: один apiKey (Groq) и не было поля provider.
            java.util.List<String> groqPool = this.config.providerKeyPools.get(LlmProvider.GROQ.id);
            String groqSingle = FastBanConfig.sanitizeKey(this.config.providerKeys.get(LlmProvider.GROQ.id));
            boolean groqHas = (groqPool != null && !groqPool.isEmpty()) || !groqSingle.isEmpty();
            if (!groqHas) {
                p = LlmProvider.GROQ;
                this.config.provider = p.id;
                if (this.config.model == null || this.config.model.isBlank()
                        || FastBanConfig.isLegacyModel(this.config.model)) {
                    this.config.model = p.defaultModel;
                }
                if (this.config.fallbackModel == null || this.config.fallbackModel.isBlank()
                        || FastBanConfig.isLegacyModel(this.config.fallbackModel)) {
                    this.config.fallbackModel = p.defaultFallbackModel;
                }
                changed = true;
            }
        }
        if (!hasStored && p.needsKey() && !currentKey.isEmpty()) {
            this.config.setKeysFor(p, java.util.List.of(currentKey));
            changed = true;
        }
        String primary = this.config.keyFor(p);
        if (!primary.equals(this.config.apiKey)) {
            this.config.apiKey = primary;
            changed = true;
        }

        // Старые модели (в том числе Pollinations openai-fast) заменяем на актуальные.
        if (this.config.model == null || this.config.model.isBlank() || isForeignModel(this.config.model, p)) {
            this.config.model = p.defaultModel;
            changed = true;
        }
        if (this.config.fallbackModel == null || this.config.fallbackModel.isBlank()
                || isForeignModel(this.config.fallbackModel, p)) {
            this.config.fallbackModel = p.defaultFallbackModel;
            changed = true;
        }
        if (this.config.activeProfile == null) {
            this.config.activeProfile = "";
        }
        if (this.config.theme == null) {
            this.config.theme = new ThemeConfig();
            changed = true;
        }
        if (this.config.theme.normalize()) {
            changed = true;
        }
        if (CheckTrigger.enforceInvariant(this.config)) {
            changed = true;
        }
        if (this.config.maxContextMessages < 0 || this.config.maxContextMessages > 8) {
            this.config.maxContextMessages = Math.max(0, Math.min(8, this.config.maxContextMessages));
            changed = true;
        }
        if (changed) {
            this.saveConfig();
        }
    }

    /** Модель от удалённого/чужого провайдера, которую пора заменить дефолтом текущего. */
    private static boolean isForeignModel(String model, LlmProvider p) {
        if (model == null || model.isBlank()) {
            return false;
        }
        if (FastBanConfig.isLegacyModel(model)) {
            return true;
        }
        // «Qwen/...» — след удалённого SiliconFlow/Groq.
        return model.contains("/") && p == LlmProvider.OVH;
    }

    private void normalizeProfile(ServerProfile profile, String fallbackName) {
        if (profile.profileName == null || profile.profileName.isBlank()) {
            profile.profileName = normalizeName(fallbackName);
        }
        if (profile.serverAddress == null) {
            profile.serverAddress = "";
        }
        if (profile.rulesText == null) {
            profile.rulesText = "";
        }
        for (String type : CommandTemplate.TYPES) {
            CommandTemplate.setTemplateForProfile(profile, type, CommandTemplate.templateForProfile(profile, type));
            CommandTemplate.setModeForProfile(profile, type, CommandTemplate.modeForProfile(profile, type).key());
        }
        profile.defaultMuteDuration = normalizeDuration(profile.defaultMuteDuration, ServerProfile.DEFAULT_MUTE_DURATION);
        profile.defaultBanDuration = normalizeDuration(profile.defaultBanDuration, ServerProfile.DEFAULT_BAN_DURATION);
        profile.defaultIpBanDuration = normalizeDuration(profile.defaultIpBanDuration, ServerProfile.DEFAULT_IPBAN_DURATION);
    }

    private static String normalizeDuration(String value, String fallback) {
        String clean = value == null ? "" : value.trim().replace(' ', '_');
        if (clean.isEmpty()) {
            clean = fallback;
        }
        return clean.length() > 24 ? clean.substring(0, 24) : clean;
    }

    private static ServerProfile blankProfile(String name) {
        ServerProfile profile = new ServerProfile();
        profile.profileName = normalizeName(name);
        profile.serverAddress = "";
        profile.muteCommand = ServerProfile.DEFAULT_MUTE_COMMAND;
        profile.banCommand = ServerProfile.DEFAULT_BAN_COMMAND;
        profile.muteReasonMode = ServerProfile.DEFAULT_MUTE_REASON_MODE;
        profile.banReasonMode = ServerProfile.DEFAULT_BAN_REASON_MODE;
        profile.rulesText = "";
        return profile;
    }

    private void sortProfiles() {
        this.profiles.sort(Comparator
                .comparing((ServerProfile p) -> p.profileName == null ? "" : p.profileName.toLowerCase(Locale.ROOT)));
    }

    private static boolean isKnownProviderId(String id) {
        for (LlmProvider provider : LlmProvider.values()) {
            if (provider.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    private void writeProfile(ServerProfile profile) {
        try {
            writeAtomic(this.profilePath(profile.profileName), GSON.toJson(profile));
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
}
