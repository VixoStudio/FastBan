package ru.fastban;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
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
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.ServerProfile;
import ru.fastban.groq.GroqClient;
import ru.fastban.ui.FastBanScreen;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionException;

/**
 * Точка входа FastBan: слушает чат, ловит клавишу открытия меню и команду /fastban,
 * автоматически переключает профиль при входе на сервер и запускает проверку сообщений.
 */
public final class FastBanClient implements ClientModInitializer {
    private static FastBanClient instance;

    private ConfigManager configManager;
    private GroqClient groqClient;
    private ChatHistory chatHistory;
    private ChatClickHandler clickHandler;
    private KeyBinding openKey;
    private String lastServerAddress;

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

        // Клиентская команда /fastban — открывает меню.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("fastban").executes(context -> {
                    MinecraftClient client = MinecraftClient.getInstance();
                    client.execute(() -> client.setScreen(new FastBanScreen()));
                    return 1;
                }))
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

    /** Локальное сообщение только для модератора (в его собственный чат). */
    public void addLocalMessage(Text text) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(text);
            }
        });
    }

    /** Запуск асинхронной проверки сообщения через Groq. Вызывается с потока рендера. */
    public void checkMessage(String targetLine, String senderHint) {
        MinecraftClient client = MinecraftClient.getInstance();
        FastBanConfig config = this.configManager.getConfig();
        ServerProfile profile = this.configManager.getActiveProfile();
        if (profile == null) {
            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                    .append(Text.literal("Профиль сервера не выбран. Открой меню (Right Shift).").formatted(Formatting.RED)));
            return;
        }

        String profileName = profile.profileName == null || profile.profileName.isBlank() ? "без названия" : profile.profileName;
        this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                .append(Text.literal("Проверяю сообщение по профилю " + profileName + "...").formatted(Formatting.GRAY)));

        String apiKey = config.apiKey == null ? "" : config.apiKey.trim();
        if (apiKey.isEmpty()) {
            this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                    .append(Text.literal("API-ключ Groq не задан. Открой меню (Right Shift) → «API ключ».").formatted(Formatting.RED)));
            return;
        }

        String model = config.model == null || config.model.isBlank() ? FastBanConfig.DEFAULT_MODEL : config.model.trim();
        String fallback = config.fallbackModel == null || config.fallbackModel.isBlank() ? FastBanConfig.DEFAULT_FALLBACK_MODEL : config.fallbackModel.trim();
        List<ChatEntry> context = this.chatHistory.snapshotFor(targetLine);

        this.groqClient.analyze(profile, targetLine, context, apiKey, model, fallback).whenComplete((result, error) -> client.execute(() -> {
            if (error != null) {
                this.addLocalMessage(Text.literal("[FastBan] ").formatted(Formatting.AQUA)
                        .append(Text.literal("Ошибка проверки: " + rootMessage(error)).formatted(Formatting.RED)));
                return;
            }
            ChatOutput.sendResult(this, profile, targetLine, senderHint, result, config.autoSendCommand);
        }));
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
