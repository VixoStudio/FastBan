package ru.fastban.ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;
import ru.fastban.FastBanClient;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.LlmProvider;
import ru.fastban.groq.GroqClient;
import ru.fastban.groq.KeyTestResult;

import java.util.ArrayList;
import java.util.List;

/** Настройки провайдера и пула API-ключей. Модель подбирается автоматически. */
public final class ApiKeyScreen extends Screen {
    private static final int GRID_COLS = 3;
    private static final int GRID_ROW_STEP = 17;
    private static final int KEY_ROW_HEIGHT = 15;

    private final Screen parent;

    private int panelX;
    private int panelWidth;
    private int infoY;
    private int keysLabelY;
    private int listTop;
    private int listBottom;
    private int listX;
    private int listWidth;
    private int inputY;
    private int statusY;
    private int bottomY;

    private TextFieldWidget keyField;
    private FlatButton addButton;
    private FlatButton openSiteButton;
    private FlatButton toggleVisibleButton;
    private FlatButton testButton;
    private FlatButton saveButton;
    private FlatButton backButton;
    private final FlatButton[] providerButtons = new FlatButton[LlmProvider.values().length];
    private final List<FlatButton> removeButtons = new ArrayList<>();

    private LlmProvider currentProvider;
    private String draftKey = "";
    private boolean showKeys = false;
    private int keyScroll = 0;
    private LlmProvider testingProvider;
    /** Номер текущей проверки: ответы от прежних запусков игнорируются. */
    private int testSeq;
    private String status = "";
    private int statusColor = Colors.TEXT_DIM;
    private String workingModel = "";

    public ApiKeyScreen(Screen parent) {
        super(Text.literal("FastBan — API ключ"));
        this.parent = parent;
    }

    private boolean isTesting() {
        return this.testingProvider == this.currentProvider;
    }

    private int visibleKeyRows() {
        return Math.max(1, (this.listBottom - this.listTop - 4) / KEY_ROW_HEIGHT);
    }

    @Override
    protected void init() {
        if (this.keyField != null) {
            this.draftKey = this.keyField.getText();
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        if (this.currentProvider == null) {
            this.currentProvider = LlmProvider.fromId(config.provider);
        }

        this.panelWidth = Math.min(440, this.width - 28);
        this.panelX = (this.width - this.panelWidth) / 2;
        int px = this.panelX;
        int fullWidth = this.panelWidth;

        // Переключатель провайдера.
        LlmProvider[] providers = LlmProvider.values();
        int gap = 4;
        int colW = (fullWidth - gap * (GRID_COLS - 1)) / GRID_COLS;
        int rows = (providers.length + GRID_COLS - 1) / GRID_COLS;
        int gridTop = 50;
        for (int i = 0; i < providers.length; i++) {
            LlmProvider p = providers[i];
            int col = i % GRID_COLS;
            int row = i / GRID_COLS;
            FlatButton b = new FlatButton(px + col * (colW + gap), gridTop + row * GRID_ROW_STEP, colW, 14, p.label,
                    () -> this.onSwitchProvider(p));
            if (p == this.currentProvider) {
                b.accent();
            }
            this.providerButtons[i] = b;
            this.addDrawableChild(b);
        }
        int gridBottom = gridTop + rows * GRID_ROW_STEP - 3;

        this.infoY = gridBottom + 4;
        this.keysLabelY = this.infoY + 14;
        this.bottomY = this.height - 14 - 20;
        this.statusY = this.bottomY - 13;
        this.inputY = this.statusY - 24;
        this.listTop = this.keysLabelY + 12;
        this.listBottom = Math.max(this.listTop + KEY_ROW_HEIGHT + 4, this.inputY - 6);
        this.listX = px;
        this.listWidth = fullWidth;

        boolean needsKey = this.currentProvider.needsKey();
        if (needsKey) {
            this.openSiteButton = new FlatButton(px + fullWidth - 118, this.keysLabelY - 3, 118, 14,
                    "Открыть сайт", this::onOpenProviderSite);
            this.addDrawableChild(this.openSiteButton);
            this.toggleVisibleButton = new FlatButton(px + fullWidth - 118 - 4 - 76, this.keysLabelY - 3, 76, 14,
                    this.showKeys ? "Скрыть" : "Показать", this::onToggleVisible);
            this.addDrawableChild(this.toggleVisibleButton);
        }

        // Строка добавления ключа.
        if (needsKey) {
            int addW = 78;
            int fieldW = fullWidth - addW - 6;
            this.keyField = new TextFieldWidget(this.textRenderer, px, this.inputY, fieldW, 18,
                    Text.literal(this.currentProvider.keyHint));
            this.keyField.setMaxLength(512);
            this.keyField.setPlaceholder(Text.literal(this.currentProvider.keyHint));
            this.keyField.setText(this.draftKey);
            this.addDrawableChild(this.keyField);
            this.addButton = new FlatButton(px + fieldW + 6, this.inputY, addW, 18, "Добавить", this::onAddKey);
            this.addDrawableChild(this.addButton);
            this.keyField.setFocused(true);
            this.setFocused(this.keyField);
        }

        // Список сохранённых ключей текущего провайдера.
        this.removeButtons.clear();
        if (needsKey) {
            List<String> keys = config.keysFor(this.currentProvider);
            int visible = this.visibleKeyRows();
            int maxScroll = Math.max(0, keys.size() - visible);
            if (this.keyScroll > maxScroll) {
                this.keyScroll = maxScroll;
            }
            if (this.keyScroll < 0) {
                this.keyScroll = 0;
            }
            for (int row = 0; row < visible; row++) {
                int index = this.keyScroll + row;
                if (index >= keys.size()) {
                    break;
                }
                int rowY = this.listTop + 2 + row * KEY_ROW_HEIGHT;
                FlatButton remove = new FlatButton(this.listX + this.listWidth - 20, rowY, 16, 13, "×",
                        () -> this.onRemoveKey(index)).danger();
                this.removeButtons.add(remove);
                this.addDrawableChild(remove);
            }
        }

        // Нижние кнопки.
        this.testButton = new FlatButton(px, this.bottomY, 110, 20, "Тест", this::onTestKey);
        this.addDrawableChild(this.testButton);
        this.backButton = new FlatButton(px + fullWidth - 80, this.bottomY, 80, 20, "Назад", this::onBack);
        this.addDrawableChild(this.backButton);
        this.saveButton = new FlatButton(px + fullWidth - 80 - 8 - 100, this.bottomY, 100, 20, "Сохранить",
                this::onSave).accent();
        this.addDrawableChild(this.saveButton);

        this.workingModel = resolveWorkingModel(config);
    }

    private String resolveWorkingModel(FastBanConfig config) {
        if (this.currentProvider == null) {
            return "";
        }
        boolean configured = this.currentProvider == LlmProvider.fromId(config.provider);
        if (configured && config.model != null && !config.model.isBlank()) {
            return config.model.trim();
        }
        return this.currentProvider.defaultModel;
    }

    private void syncDraft() {
        if (this.keyField != null) {
            this.draftKey = this.keyField.getText();
        }
    }

    /** Добавляет ключи из поля ввода в пул провайдера; возвращает число добавленных. */
    private int commitDraftKeys() {
        if (this.currentProvider == null || !this.currentProvider.needsKey()) {
            return 0;
        }
        String raw = this.keyField != null ? this.keyField.getText() : this.draftKey;
        List<String> keys = FastBanConfig.splitKeys(raw);
        if (keys.isEmpty()) {
            if (this.keyField != null) {
                this.keyField.setText("");
            }
            this.draftKey = "";
            return 0;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        int added = config.addKeysFor(this.currentProvider, keys);
        config.provider = this.currentProvider.id;
        manager.saveConfig();
        if (this.keyField != null) {
            this.keyField.setText("");
        }
        this.draftKey = "";
        return added;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        boolean ctrl = (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0
                || (input.modifiers() & GLFW.GLFW_MOD_SUPER) != 0;
        if (ctrl && input.key() == GLFW.GLFW_KEY_V && this.currentProvider != null
                && this.currentProvider.needsKey() && !this.isTesting()) {
            this.onPasteKeys();
            return true;
        }
        if (this.keyField != null && this.keyField.isFocused()
                && (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            this.onAddKey();
            return true;
        }
        return super.keyPressed(input);
    }

    private String readClipboard() {
        try {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client != null && client.keyboard != null) {
                return client.keyboard.getClipboard();
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    /** Вставка из буфера: сразу добавляет один или несколько ключей в пул. */
    private void onPasteKeys() {
        if (this.currentProvider == null || !this.currentProvider.needsKey()) {
            return;
        }
        String clip = this.readClipboard();
        List<String> keys = FastBanConfig.splitKeys(clip == null ? "" : clip.replace("•", ""));
        if (keys.isEmpty()) {
            String trimmed = clip == null ? "" : clip.trim();
            this.status = trimmed.isEmpty() ? "Буфер обмена пуст" : "В буфере нет ключа";
            this.statusColor = Colors.RED;
            return;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        int added = config.addKeysFor(this.currentProvider, keys);
        config.provider = this.currentProvider.id;
        manager.saveConfig();
        this.draftKey = "";
        this.status = added > 0 ? "Добавлено: " + added : "Ключ уже добавлен";
        this.statusColor = added > 0 ? Colors.GREEN : Colors.TEXT_DIM;
        this.clearAndInit();
    }

    private void onAddKey() {
        if (this.currentProvider == null || !this.currentProvider.needsKey() || this.isTesting()) {
            return;
        }
        String raw = this.keyField == null ? "" : this.keyField.getText();
        if (raw.trim().isEmpty()) {
            this.status = "Вставь ключ";
            this.statusColor = Colors.RED;
            return;
        }
        List<String> keys = FastBanConfig.splitKeys(raw);
        if (keys.isEmpty()) {
            this.status = "Некорректный ключ";
            this.statusColor = Colors.RED;
            return;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        int added = config.addKeysFor(this.currentProvider, keys);
        config.provider = this.currentProvider.id;
        manager.saveConfig();
        this.draftKey = "";
        if (this.keyField != null) {
            this.keyField.setText("");
        }
        this.status = added > 0 ? "Добавлено: " + added : "Ключ уже добавлен";
        this.statusColor = added > 0 ? Colors.GREEN : Colors.TEXT_DIM;
        this.clearAndInit();
    }

    private void onRemoveKey(int index) {
        if (this.currentProvider == null || !this.currentProvider.needsKey()) {
            return;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        List<String> keys = config.keysFor(this.currentProvider);
        if (index < 0 || index >= keys.size()) {
            return;
        }
        config.removeKeyFor(this.currentProvider, keys.get(index));
        manager.saveConfig();
        this.status = "Ключ удалён";
        this.statusColor = Colors.TEXT_DIM;
        this.syncDraft();
        this.clearAndInit();
    }

    private void onToggleVisible() {
        this.showKeys = !this.showKeys;
        this.syncDraft();
        this.clearAndInit();
    }

    private void onSwitchProvider(LlmProvider p) {
        if (p == this.currentProvider) {
            return;
        }
        // Сохраняем введённые ключи за прежним провайдером.
        this.commitDraftKeys();
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        this.currentProvider = p;
        config.provider = p.id;
        config.model = p.defaultModel;
        config.fallbackModel = p.defaultFallbackModel;
        config.apiKey = config.keyFor(p);
        manager.saveConfig();
        this.draftKey = "";
        this.showKeys = false;
        this.keyScroll = 0;
        this.status = "";
        this.statusColor = Colors.TEXT_DIM;
        this.testingProvider = null;
        this.testSeq++;
        this.clearAndInit();
    }

    private void onOpenProviderSite() {
        if (this.currentProvider == null) {
            return;
        }
        try {
            Util.getOperatingSystem().open(this.currentProvider.keysUrl);
            this.status = "";
        } catch (Exception e) {
            this.status = "Не удалось открыть браузер";
            this.statusColor = Colors.RED;
        }
    }

    private void onTestKey() {
        if (this.currentProvider == null || this.isTesting()) {
            return;
        }
        LlmProvider tested = this.currentProvider;
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        if (tested.needsKey()) {
            this.commitDraftKeys();
        }
        List<String> keys;
        if (tested.needsKey()) {
            keys = config.keysFor(tested);
            if (keys.isEmpty()) {
                this.status = "Добавь API-ключ";
                this.statusColor = Colors.RED;
                return;
            }
        } else {
            keys = List.of("");
        }
        this.testingProvider = tested;
        int seq = ++this.testSeq;
        this.status = "Проверка...";
        this.statusColor = Colors.TEXT_DIM;
        this.testNextKey(tested, keys, 0, seq);
    }

    /** Проверяет ключи по очереди; первый рабочий становится основным и проходит подбор модели. */
    private void testNextKey(LlmProvider tested, List<String> keys, int index, int seq) {
        if (seq != this.testSeq) {
            return;
        }
        if (index >= keys.size()) {
            if (this.testingProvider == tested) {
                this.testingProvider = null;
            }
            return;
        }
        String key = keys.get(index);
        GroqClient groq = FastBanClient.getInstance().getGroqClient();
        MinecraftClient client = MinecraftClient.getInstance();
        int currentIndex = index;
        groq.testKey(key, "", tested).whenComplete((result, error) -> client.execute(() -> {
            if (seq != this.testSeq) {
                return;
            }
            try {
                if (error != null) {
                    if (currentIndex + 1 < keys.size()) {
                        this.testNextKey(tested, keys, currentIndex + 1, seq);
                        return;
                    }
                    if (this.testingProvider == tested) {
                        this.testingProvider = null;
                    }
                    if (this.currentProvider == tested) {
                        this.status = FastBanClient.rootMessage(error);
                        this.statusColor = Colors.RED;
                    }
                    return;
                }
                if (result == null) {
                    if (this.testingProvider == tested) {
                        this.testingProvider = null;
                    }
                    return;
                }
                if (!result.ok()) {
                    if (currentIndex + 1 < keys.size()) {
                        this.testNextKey(tested, keys, currentIndex + 1, seq);
                        return;
                    }
                    if (this.testingProvider == tested) {
                        this.testingProvider = null;
                    }
                    if (this.currentProvider == tested) {
                        this.status = result.message();
                        this.statusColor = Colors.RED;
                    }
                    return;
                }
                if (this.testingProvider == tested) {
                    this.testingProvider = null;
                }
                this.applyTestResult(tested, result, key, keys, seq);
            } catch (Throwable t) {
                if (this.testingProvider == tested) {
                    this.testingProvider = null;
                }
                if (this.currentProvider == tested) {
                    this.status = FastBanClient.rootMessage(t);
                    this.statusColor = Colors.RED;
                }
            }
        }));
    }

    private void applyTestResult(LlmProvider tested, KeyTestResult result, String key, List<String> testedKeys, int seq) {
        if (seq != this.testSeq) {
            return;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        // Рабочий ключ поднимаем в начало списка провайдера.
        if (tested.needsKey() && testedKeys.size() > 1 && testedKeys.indexOf(key) > 0) {
            List<String> reordered = new ArrayList<>(config.keysFor(tested));
            if (reordered.remove(key)) {
                reordered.add(0, key);
                config.setKeysFor(tested, reordered);
                manager.saveConfig();
            }
        }
        if (this.currentProvider != tested) {
            return;
        }
        this.workingModel = tested.defaultModel;
        List<String> models = result.textModels();
        if (models.isEmpty()) {
            if (tested.id.equals(config.provider)) {
                config.model = tested.defaultModel;
                config.fallbackModel = tested.defaultFallbackModel;
                manager.saveConfig();
            }
            this.workingModel = tested.defaultModel;
            this.status = "Готово · " + this.workingModel;
            this.statusColor = result.modelMissing() ? Colors.YELLOW : Colors.GREEN;
            return;
        }
        this.status = "Подбор модели...";
        this.statusColor = Colors.TEXT_DIM;
        GroqClient groq = FastBanClient.getInstance().getGroqClient();
        MinecraftClient client = MinecraftClient.getInstance();
        groq.probeFirstWorking(key, models, tested).whenComplete((working, err) -> client.execute(() -> {
            if (seq != this.testSeq) {
                return;
            }
            try {
                if (err != null || working == null) {
                    if (this.currentProvider == tested) {
                        this.status = "Модель недоступна";
                        this.statusColor = Colors.RED;
                    }
                    return;
                }
                ConfigManager cfgManager = FastBanClient.getInstance().getConfigManager();
                FastBanConfig cfg = cfgManager.getConfig();
                String fallback = models.stream()
                        .filter(m -> !m.equalsIgnoreCase(working))
                        .findFirst()
                        .orElse(tested.defaultFallbackModel);
                if (tested.id.equals(cfg.provider)) {
                    cfg.model = working;
                    cfg.fallbackModel = fallback;
                    cfgManager.saveConfig();
                }
                if (this.currentProvider != tested) {
                    return;
                }
                this.workingModel = working;
                this.status = "Готово · " + working;
                this.statusColor = Colors.GREEN;
            } catch (Throwable t) {
                if (this.currentProvider == tested) {
                    this.status = FastBanClient.rootMessage(t);
                    this.statusColor = Colors.RED;
                }
            }
        }));
    }

    private void onSave() {
        this.commitDraftKeys();
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        if (this.currentProvider != null) {
            config.provider = this.currentProvider.id;
            if (config.model == null || config.model.isBlank()) {
                config.model = this.currentProvider.defaultModel;
            }
            if (config.fallbackModel == null || config.fallbackModel.isBlank()) {
                config.fallbackModel = this.currentProvider.defaultFallbackModel;
            }
        }
        manager.saveConfig();
        this.client.setScreen(this.parent);
    }

    private void onBack() {
        this.commitDraftKeys();
        if (this.currentProvider != null) {
            FastBanClient.getInstance().getConfigManager().saveConfig();
        }
        this.client.setScreen(this.parent);
    }

    @Override
    public void close() {
        this.commitDraftKeys();
        if (this.currentProvider != null) {
            FastBanClient.getInstance().getConfigManager().saveConfig();
        }
        this.client.setScreen(this.parent);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.currentProvider == null || !this.currentProvider.needsKey() || verticalAmount == 0) {
            return false;
        }
        if (mouseX < this.listX || mouseX >= this.listX + this.listWidth
                || mouseY < this.listTop || mouseY >= this.listBottom) {
            return false;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        int total = manager.getConfig().keysFor(this.currentProvider).size();
        int maxScroll = Math.max(0, total - this.visibleKeyRows());
        int next = this.keyScroll + (verticalAmount > 0 ? -1 : 1);
        next = Math.max(0, Math.min(maxScroll, next));
        if (next != this.keyScroll) {
            this.keyScroll = next;
            this.syncDraft();
            this.clearAndInit();
        }
        return true;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        context.fill(0, 0, this.width, this.height, Colors.SCREEN_BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        int px = this.panelX;
        int pw = this.panelWidth;
        Draw.panel(context, px - 10, 30, pw + 20, this.height - 40, Colors.PANEL_BG, Colors.BORDER);
        super.render(context, mouseX, mouseY, deltaTicks);

        context.drawText(this.textRenderer, "FastBan — API ключ", px, 38, Colors.TEXT, false);
        String modelText = "Модель: " + (this.workingModel.isBlank() ? "авто" : this.workingModel);
        String shownModel = this.textRenderer.trimToWidth(modelText, Math.max(40, pw / 2));
        context.drawText(this.textRenderer, shownModel, px + pw - this.textRenderer.getWidth(shownModel), 38,
                this.workingModel.isBlank() ? Colors.TEXT_DIM : Colors.GREEN, false);

        if (this.currentProvider != null) {
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(this.currentProvider.note, pw),
                    px, this.infoY, Colors.TEXT_DIM, false);

            ConfigManager manager = FastBanClient.getInstance().getConfigManager();
            FastBanConfig config = manager.getConfig();
            if (this.currentProvider.needsKey()) {
                List<String> keys = config.keysFor(this.currentProvider);
                context.drawText(this.textRenderer, "Ключи: " + keys.size(), px, this.keysLabelY, Colors.TEXT_DIM, false);

                context.fill(this.listX, this.listTop, this.listX + this.listWidth, this.listBottom, Colors.INPUT_BG);
                Draw.border(context, this.listX, this.listTop, this.listWidth, this.listBottom - this.listTop, Colors.BORDER);
                if (keys.isEmpty()) {
                    context.drawText(this.textRenderer, "Нет ключей", this.listX + 6, this.listTop + 5,
                            Colors.TEXT_DISABLED, false);
                } else {
                    int visible = this.visibleKeyRows();
                    for (int row = 0; row < visible; row++) {
                        int index = this.keyScroll + row;
                        if (index >= keys.size()) {
                            break;
                        }
                        String key = keys.get(index);
                        String label = this.showKeys ? key : FastBanConfig.maskKey(key);
                        String shown = this.textRenderer.trimToWidth(label, Math.max(10, this.listWidth - 34));
                        int rowY = this.listTop + 2 + row * KEY_ROW_HEIGHT;
                        context.drawText(this.textRenderer, shown, this.listX + 6, rowY + 3, Colors.TEXT, false);
                    }
                    if (keys.size() > visible) {
                        int trackX = this.listX + this.listWidth - 5;
                        int trackY = this.listTop + 3;
                        int trackH = this.listBottom - this.listTop - 6;
                        context.fill(trackX, trackY, trackX + 2, trackY + trackH, 0xFF1B2028);
                        int thumbH = Math.max(8, trackH * visible / keys.size());
                        int maxScroll = Math.max(1, keys.size() - visible);
                        int thumbY = trackY + (trackH - thumbH) * this.keyScroll / maxScroll;
                        context.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, Colors.ACCENT);
                    }
                }
            } else {
                context.drawText(this.textRenderer, "Ключ не требуется", px, this.listTop + 5, Colors.TEXT_DIM, false);
                context.drawText(this.textRenderer,
                        this.textRenderer.trimToWidth("Модель подбирается кнопкой «Тест».", pw),
                        px, this.listTop + 17, Colors.TEXT_DISABLED, false);
            }
        }

        if (!this.status.isEmpty()) {
            String shown = this.textRenderer.trimToWidth(this.status, pw);
            context.drawText(this.textRenderer, shown, px, this.statusY, this.statusColor, false);
        }
    }
}
