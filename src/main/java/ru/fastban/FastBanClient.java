package ru.fastban;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;
import ru.fastban.chat.ChatClickHandler;
import ru.fastban.chat.ChatEntry;
import ru.fastban.chat.ChatHistory;
import ru.fastban.chat.ChatOutput;
import ru.fastban.chat.PendingPunishment;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.LlmProvider;
import ru.fastban.config.ServerProfile;
import ru.fastban.groq.AiTurn;
import ru.fastban.groq.AskResult;
import ru.fastban.groq.GroqClient;
import ru.fastban.ui.ChatProfileDropdown;
import ru.fastban.ui.ConfirmPunishScreen;
import ru.fastban.ui.FastBanScreen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Точка входа FastBan: слушает чат, ловит клавишу открытия меню и команду /fastban,
 * автоматически переключает профиль при входе на сервер и запускает проверку сообщений.
 * Любая выдача наказания — только после явного подтверждения модератором.
 */
public final class FastBanClient implements ClientModInitializer {
    /** Служебный префикс кликабельных кнопок в чате; перехватывается ScreenClickMixin. */
    public static final String INTERNAL_CLICK_PREFIX = "fastban-internal:";

    private static FastBanClient instance;

    private ConfigManager configManager;
    private GroqClient groqClient;
    private ChatHistory chatHistory;
    private ChatClickHandler clickHandler;
    private ChatProfileDropdown chatDropdown;
    private KeyBinding openKey;
    private String lastServerAddress;
    /** Диалог «Вопрос по правилам» — общий для всех экранов (встроен в главное меню). */
    private final ru.fastban.ui.AskSession askSession = new ru.fastban.ui.AskSession();
    private final Map<String, PendingPunishment> pendingPunishments = new ConcurrentHashMap<>();
    /** Последний рабочий ключ провайдера: с него начинается следующая попытка. */
    private final Map<String, String> preferredKeys = new ConcurrentHashMap<>();

    public static FastBanClient getInstance() {
        return instance;
    }

    @Override
    public void onInitializeClient() {
        instance = this;
        this.configManager = new ConfigManager(FabricLoader.getInstance().getConfigDir());
        this.groqClient = new GroqClient();
        this.chatHistory = new ChatHistory();
        this.clickHandler = new ChatClickHandler();
        this.chatDropdown = new ChatProfileDropdown();

        // Чат сервера (подписанные сообщения с ником отправителя).
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
            String senderName = sender != null ? sender.name() : "";
            this.chatHistory.add(senderName, message.getString());
        });

        // Системные/игровые сообщения: многие серверы шлют и чат, и префиксы именно так.
        // overlay == true — это action bar / title, в историю чата их не берём.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) {
                this.chatHistory.add("", message.getString());
            }
        });

        // Клиентские команды: /fastban — меню, /fastban ask <вопрос> — вопрос по правилам.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("fastban")
                        .executes(context -> {
                            MinecraftClient client = MinecraftClient.getInstance();
                            client.execute(() -> client.setScreen(new FastBanScreen()));
                            return 1;
                        })
                        .then(ClientCommandManager.literal("ask")
                                .executes(context -> {
                                    MinecraftClient client = MinecraftClient.getInstance();
                                    client.execute(() -> client.setScreen(new FastBanScreen(null, true)));
                                    return 1;
                                })
                                .then(ClientCommandManager.argument("вопрос", StringArgumentType.greedyString())
                                        .executes(context -> {
                                            String question = StringArgumentType.getString(context, "вопрос");
                                            MinecraftClient client = MinecraftClient.getInstance();
                                            client.execute(() -> client.setScreen(new FastBanScreen(null, question)));
                                            return 1;
                                        }))))
        );

        this.openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.fastban.open",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT,
                KeyBinding.Category.create(Identifier.of("fastban", "main"))
        ));

        ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
    }

    private void onEndTick(MinecraftClient client) {
        try {
            while (this.openKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new FastBanScreen());
                }
            }

            if (client.player == null) {
                this.lastServerAddress = null;
                return;
            }

            ServerInfo info = client.getCurrentServerEntry();
            String address = info != null && info.address != null ? info.address : null;
            if (!Objects.equals(address, this.lastServerAddress)) {
                this.lastServerAddress = address;
                if (address != null) {
                    this.configManager.autoSwitchForServer(address);
                }
            }
        } catch (Throwable ignored) {
            // Ошибка фонового тика не должна ронять игру.
        }
    }

    public ConfigManager getConfigManager() {
        return this.configManager;
    }

    public GroqClient getGroqClient() {
        return this.groqClient;
    }

    public ChatHistory getChatHistory() {
        return this.chatHistory;
    }

    public ChatClickHandler getClickHandler() {
        return this.clickHandler;
    }

    public ChatProfileDropdown getChatDropdown() {
        return this.chatDropdown;
    }

    public ru.fastban.ui.AskSession getAskSession() {
        return this.askSession;
    }

    /** Локальное сообщение только для модератора (в его собственный чат). */
    public void addLocalMessage(Text text) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(text);
            }
        });
    }

    /** Запуск асинхронной проверки сообщения. Вызывается с потока рендера. */
    public void checkMessage(String targetLine, String senderHint) {
        FastBanConfig config = this.configManager.getConfig();
        ServerProfile profile = this.configManager.getActiveProfile();
        if (profile == null) {
            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                    .append(Text.literal("Профиль сервера не выбран. Открой меню (Right Shift).").formatted(Formatting.RED)));
            return;
        }

        List<Attempt> chain = this.failoverChain(config);
        if (chain.isEmpty()) {
            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                    .append(Text.literal("Не задан API-ключ (Right Shift → «API ключ»).").formatted(Formatting.RED)));
            return;
        }

        // Снимок профиля и выбранной модели: фоновые попытки не читают живые поля конфига.
        ServerProfile snapshot = profile.copy();
        ModelChoice choice = ModelChoice.of(config);
        List<ChatEntry> context = this.chatHistory.snapshotFor(targetLine);
        this.analyzeChain(snapshot, targetLine, context, choice, chain, 0, senderHint);
    }

    private record Attempt(LlmProvider provider, String key) {
    }

    /** Неизменяемый снимок выбранного провайдера и его моделей на время цепочки попыток. */
    private record ModelChoice(String providerId, String model, String fallbackModel) {
        static ModelChoice of(FastBanConfig config) {
            LlmProvider p = LlmProvider.fromId(config.provider);
            String model = config.model == null || config.model.isBlank() ? p.defaultModel : config.model.trim();
            String fallback = config.fallbackModel == null || config.fallbackModel.isBlank()
                    ? p.defaultFallbackModel : config.fallbackModel.trim();
            return new ModelChoice(p.id, model, fallback);
        }

        String modelFor(LlmProvider provider) {
            return provider.id.equals(this.providerId) && this.model != null && !this.model.isBlank()
                    ? this.model : provider.defaultModel;
        }

        String fallbackFor(LlmProvider provider) {
            return provider.id.equals(this.providerId) && this.fallbackModel != null && !this.fallbackModel.isBlank()
                    ? this.fallbackModel : provider.defaultFallbackModel;
        }
    }

    /** Регистрирует наказание, ожидающее подтверждения, и возвращает короткий токен для кнопки в чате. */
    public String registerPendingPunishment(PendingPunishment pending) {
        if (this.pendingPunishments.size() > 60) {
            this.pendingPunishments.clear();
        }
        String token = UUID.randomUUID().toString().substring(0, 8);
        this.pendingPunishments.put(token, pending);
        return token;
    }

    /** Обработка внутренних кликов из чата (перехвачены ScreenClickMixin, на сервер ничего не уходит). */
    public void handleInternalClick(String action) {
        if (action == null) {
            return;
        }
        if (action.startsWith("confirm:")) {
            String token = action.substring("confirm:".length());
            PendingPunishment pending = this.pendingPunishments.remove(token);
            MinecraftClient client = MinecraftClient.getInstance();
            if (pending == null) {
                this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                        .append(Text.literal("Это наказание уже неактуально — проверь сообщение заново.").formatted(Formatting.RED)));
                return;
            }
            Screen parent = client.currentScreen;
            client.setScreen(new ConfirmPunishScreen(parent, pending));
        }
    }

    /** Отправляет команду на сервер. Вызывается ТОЛЬКО из окна подтверждения по кнопке. */
    public void executePunishmentCommand(String command) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                    .append(Text.literal("Нельзя отправить команду: игрок не в мире.").formatted(Formatting.RED)));
            return;
        }
        String bare = ChatOutput.bareCommand(command);
        if (!bare.isEmpty()) {
            client.player.networkHandler.sendChatCommand(bare);
            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                    .append(Text.literal("Команда отправлена: /" + bare).formatted(Formatting.GRAY)));
        }
    }

    /**
     * Цепочка попыток: выбранный провайдер и все его ключи (рабочий — первым),
     * затем остальные провайдеры с сохранёнными ключами, затем бесплатные без ключа.
     */
    private List<Attempt> failoverChain(FastBanConfig config) {
        LlmProvider current = LlmProvider.fromId(config.provider);
        List<Attempt> chain = new ArrayList<>(12);
        if (!current.needsKey()) {
            chain.add(new Attempt(current, ""));
        } else {
            this.addProviderAttempts(chain, current, config);
        }
        for (LlmProvider p : LlmProvider.values()) {
            if (p != current && p.needsKey()) {
                this.addProviderAttempts(chain, p, config);
            }
        }
        for (LlmProvider p : LlmProvider.values()) {
            if (p != current && !p.needsKey()) {
                chain.add(new Attempt(p, ""));
            }
        }
        return chain;
    }

    private void addProviderAttempts(List<Attempt> chain, LlmProvider provider, FastBanConfig config) {
        List<String> keys = config.keysFor(provider);
        if (keys.isEmpty()) {
            return;
        }
        String preferred = this.preferredKeys.get(provider.id);
        if (preferred != null && keys.size() > 1 && keys.contains(preferred)) {
            chain.add(new Attempt(provider, preferred));
            for (String key : keys) {
                if (!preferred.equals(key)) {
                    chain.add(new Attempt(provider, key));
                }
            }
        } else {
            for (String key : keys) {
                chain.add(new Attempt(provider, key));
            }
        }
    }

    private void rememberWorkingKey(Attempt attempt) {
        LlmProvider provider = attempt.provider();
        String key = attempt.key();
        if (provider != null && provider.needsKey() && key != null && !key.isEmpty()) {
            this.preferredKeys.put(provider.id, key);
        }
    }

    /** Проверка сообщения по цепочке попыток: отказ одного ключа или провайдера тихо переводит на следующий. */
    private void analyzeChain(ServerProfile profile, String targetLine, List<ChatEntry> context,
                              ModelChoice choice, List<Attempt> chain, int index, String senderHint) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return;
        }
        Attempt attempt = chain.get(index);
        LlmProvider provider = attempt.provider();
        this.groqClient.analyze(profile, targetLine, context, attempt.key(),
                        choice.modelFor(provider), choice.fallbackFor(provider), provider)
                .whenComplete((result, error) -> client.execute(() -> {
                    try {
                        if (error != null) {
                            if (index + 1 < chain.size()) {
                                this.analyzeChain(profile, targetLine, context, choice, chain, index + 1, senderHint);
                                return;
                            }
                            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                                    .append(Text.literal("Ошибка: " + rootMessage(error)).formatted(Formatting.RED)));
                            return;
                        }
                        this.rememberWorkingKey(attempt);
                        ChatOutput.sendResult(this, profile, targetLine, senderHint, result);
                    } catch (Throwable t) {
                        this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                                .append(Text.literal("Не удалось показать результат: " + t.getClass().getSimpleName()).formatted(Formatting.RED)));
                    }
                }));
    }

    /** Вопрос по правилам по той же цепочке с тихим переключением ключей и провайдеров. */
    public CompletableFuture<AskResult> askWithFailover(ServerProfile profile, List<AiTurn> history, String question,
                                                        FastBanConfig config) {
        List<Attempt> chain = this.failoverChain(config);
        if (chain.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "Не задан API-ключ (Right Shift → «API ключ»)."));
        }
        ServerProfile snapshot = profile == null ? null : profile.copy();
        ModelChoice choice = ModelChoice.of(config);
        return this.askAttempt(snapshot, history, question, choice, chain, 0);
    }

    private CompletableFuture<AskResult> askAttempt(ServerProfile profile, List<AiTurn> history, String question,
                                                    ModelChoice choice, List<Attempt> chain, int index) {
        Attempt attempt = chain.get(index);
        LlmProvider provider = attempt.provider();
        CompletableFuture<AskResult> future = this.groqClient.ask(profile, history, question,
                attempt.key(), choice.modelFor(provider), choice.fallbackFor(provider), provider);
        if (index + 1 >= chain.size()) {
            return future.whenComplete((result, error) -> {
                if (error == null) {
                    this.rememberWorkingKey(attempt);
                }
            });
        }
        return future.handle((result, error) -> {
            if (error == null) {
                this.rememberWorkingKey(attempt);
                return CompletableFuture.completedFuture(result);
            }
            return this.askAttempt(profile, history, question, choice, chain, index + 1);
        }).thenCompose(inner -> inner);
    }

    /** Достаёт человекочитаемую причину из цепочки исключений CompletableFuture. */
    public static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while ((current instanceof CompletionException || current.getClass().getName().endsWith("CompletionException"))
                && current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
