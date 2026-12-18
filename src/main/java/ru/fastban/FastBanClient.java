package ru.fastban;
import ru.fastban.i18n.Lang;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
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
import ru.fastban.groq.LlmOutcome;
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
    /** Сообщения, проверка которых сейчас выполняется (для индикатора «думает…»). */
    private final java.util.Set<String> pendingChecks = ConcurrentHashMap.newKeySet();

    public static FastBanClient getInstance() {
        return instance;
    }

    @Override
    public void onInitializeClient() {
        instance = this;
        this.configManager = new ConfigManager(FabricLoader.getInstance().getConfigDir());
        ru.fastban.ui.Colors.apply(this.configManager.getConfig().theme);
        this.groqClient = new GroqClient();
        this.chatHistory = new ChatHistory();
        this.clickHandler = new ChatClickHandler();
        this.chatDropdown = new ChatProfileDropdown();
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> this.renderPendingHud(drawContext));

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
                                .then(ClientCommandManager.argument(Lang.tr("вопрос"), StringArgumentType.greedyString())
                                        .executes(context -> {
                                            String question = StringArgumentType.getString(context, Lang.tr("вопрос"));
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
                FastBanConfig settings = this.configManager.getConfig();
                if (address != null && settings.autoSwitchProfile) {
                    String before = settings.activeProfile;
                    this.configManager.autoSwitchForServer(address, connectionHostPort(client));
                    String after = settings.activeProfile;
                    if (settings.notifyProfileSwitch && after != null && !after.isBlank() && !after.equals(before)) {
                        ChatOutput.sendNotice(this, Lang.tr("Профиль «") + after + Lang.tr("» — по адресу сервера"),
                                ru.fastban.ui.Colors.TEXT_DIM);
                    }
                }
            }
        } catch (Throwable ignored) {
            // Ошибка фонового тика не должна ронять игру.
        }
    }

    /** Реальный адрес подключения (IP:порт), если он известен — для автоподбора профиля. */
    private static String connectionHostPort(MinecraftClient client) {
        try {
            if (client.getNetworkHandler() == null || client.getNetworkHandler().getConnection() == null) {
                return null;
            }
            java.net.SocketAddress socketAddress = client.getNetworkHandler().getConnection().getAddress();
            if (socketAddress instanceof java.net.InetSocketAddress inet) {
                String host = inet.getAddress() != null
                        ? inet.getAddress().getHostAddress() : inet.getHostString();
                return host == null ? null : host + ":" + inet.getPort();
            }
        } catch (Throwable ignored) {
        }
        return null;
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
            ChatOutput.sendNotice(this, Lang.tr("Профиль сервера не выбран. Открой меню (Right Shift)."),
                    ru.fastban.ui.Colors.RED);
            return;
        }

        List<Attempt> chain = this.failoverChain(config);
        if (chain.isEmpty()) {
            ChatOutput.sendNotice(this, Lang.tr("Не задан API-ключ (Right Shift → «API ключ»)."),
                    ru.fastban.ui.Colors.RED);
            return;
        }

        // Снимок профиля и выбранной модели: фоновые попытки не читают живые поля конфига.
        String pendingKey = targetLine == null ? "" : targetLine;
        if (!this.pendingChecks.add(pendingKey)) {
            return; // эта же строка уже проверяется — не дублируем запрос
        }
        ChatOutput.sendNotice(this, Lang.tr("Думает…"), ru.fastban.ui.Colors.ACCENT);
        ServerProfile snapshot = profile.copy();
        ModelChoice choice = ModelChoice.of(config);
        List<ChatEntry> context = this.chatHistory.snapshotFor(targetLine, config.maxContextMessages);
        long startedNanos = System.nanoTime();
        this.analyzeChain(snapshot, targetLine, context, choice, chain, 0, senderHint, pendingKey, config,
                startedNanos);
    }

    /** Индикатор «думает…» в правом верхнем углу, пока идёт проверка или вопрос. */
    private void renderPendingHud(DrawContext context) {
        try {
            boolean askPending = this.askSession != null && this.askSession.isPending();
            if (this.pendingChecks.isEmpty() && !askPending) {
                return;
            }
            MinecraftClient client = MinecraftClient.getInstance();
            if (client == null || client.player == null || client.textRenderer == null) {
                return;
            }
            int dots = (int) ((System.currentTimeMillis() / 350L) % 4L);
            String text = Lang.tr("FastBan · думает") + ".".repeat(dots);
            if (this.pendingChecks.size() > 1) {
                text += " · " + this.pendingChecks.size();
            }
            int screenWidth = client.getWindow().getScaledWidth();
            int textWidth = client.textRenderer.getWidth(text);
            int x = Math.max(6, screenWidth - textWidth - 18);
            int y = 8;
            ru.fastban.ui.Draw.panel(context, x - 6, y - 3, textWidth + 12, 14,
                    ru.fastban.ui.Colors.PANEL_BG, ru.fastban.ui.Colors.ACCENT);
            context.drawText(client.textRenderer, text, x, y, ru.fastban.ui.Colors.TEXT, false);
        } catch (Throwable ignored) {
            // Ошибка отрисовки индикатора не должна ронять игру.
        }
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
                ChatOutput.sendNotice(this, Lang.tr("Это наказание уже неактуально — проверь сообщение заново."),
                        ru.fastban.ui.Colors.RED);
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
            ChatOutput.sendNotice(this, Lang.tr("Нельзя отправить команду: игрок не в мире."),
                    ru.fastban.ui.Colors.RED);
            return;
        }
        String bare = ChatOutput.bareCommand(command);
        if (!bare.isEmpty()) {
            client.player.networkHandler.sendChatCommand(bare);
            ChatOutput.sendNotice(this, Lang.tr("Команда отправлена: /") + bare, ru.fastban.ui.Colors.TEXT_DIM);
        }
    }

    /**
     * Цепочка попыток: выбранный провайдер и все его ключи (рабочий — первым),
     * затем остальные провайдеры с сохранёнными ключами, затем бесплатные без ключа.
     */
    private List<Attempt> failoverChain(FastBanConfig config) {
        LlmProvider current = LlmProvider.fromId(config.provider);
        List<Attempt> chain = new ArrayList<>(16);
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
            // Локальные серверы (127.0.0.1) не перебираем автоматически: если пользователь выбрал
            // локальный провайдер, он уже добавлен первым выше; иначе это лишь лишние ConnectException.
            if (p != current && !p.needsKey() && !p.isLocal()) {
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
                              ModelChoice choice, List<Attempt> chain, int index, String senderHint,
                              String pendingKey, FastBanConfig settings, long startedNanos) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            this.pendingChecks.remove(pendingKey);
            return;
        }
        Attempt attempt = chain.get(index);
        LlmProvider provider = attempt.provider();
        this.groqClient.analyze(profile, targetLine, context, attempt.key(),
                        choice.modelFor(provider), choice.fallbackFor(provider), provider, settings)
                .whenComplete((outcome, error) -> client.execute(() -> {
                    try {
                        if (error != null) {
                            if (index + 1 < chain.size()) {
                                this.analyzeChain(profile, targetLine, context, choice, chain, index + 1,
                                        senderHint, pendingKey, settings, startedNanos);
                                return;
                            }
                            this.pendingChecks.remove(pendingKey);
                            ChatOutput.sendNotice(this, Lang.tr("Ошибка: ") + rootMessage(error), ru.fastban.ui.Colors.RED);
                            return;
                        }
                        this.pendingChecks.remove(pendingKey);
                        this.rememberWorkingKey(attempt);
                        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
                        ChatOutput.sendResult(this, profile, targetLine, senderHint, outcome.value(),
                                this.configManager.getConfig(), outcome.caption(elapsedMs));
                    } catch (Throwable t) {
                        this.pendingChecks.remove(pendingKey);
                        ChatOutput.sendNotice(this, Lang.tr("Не удалось показать результат: ") + t.getClass().getSimpleName(),
                                ru.fastban.ui.Colors.RED);
                    }
                }));
    }

    /** Вопрос по правилам по той же цепочке с тихим переключением ключей и провайдеров. */
    public CompletableFuture<LlmOutcome<AskResult>> askWithFailover(ServerProfile profile, List<AiTurn> history,
                                                                    String question, FastBanConfig config) {
        List<Attempt> chain = this.failoverChain(config);
        if (chain.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    Lang.tr("Не задан API-ключ (Right Shift → «API ключ»).")));
        }
        ServerProfile snapshot = profile == null ? null : profile.copy();
        ModelChoice choice = ModelChoice.of(config);
        return this.askAttempt(snapshot, history, question, choice, chain, 0, config);
    }

    private CompletableFuture<LlmOutcome<AskResult>> askAttempt(ServerProfile profile, List<AiTurn> history,
                                                                String question, ModelChoice choice,
                                                                List<Attempt> chain, int index,
                                                                FastBanConfig settings) {
        Attempt attempt = chain.get(index);
        LlmProvider provider = attempt.provider();
        CompletableFuture<LlmOutcome<AskResult>> future = this.groqClient.ask(profile, history, question,
                attempt.key(), choice.modelFor(provider), choice.fallbackFor(provider), provider, settings);
        if (index + 1 >= chain.size()) {
            return future.whenComplete((outcome, error) -> {
                if (error == null) {
                    this.rememberWorkingKey(attempt);
                }
            });
        }
        return future.handle((outcome, error) -> {
            if (error == null) {
                this.rememberWorkingKey(attempt);
                return CompletableFuture.completedFuture(outcome);
            }
            return this.askAttempt(profile, history, question, choice, chain, index + 1, settings);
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
