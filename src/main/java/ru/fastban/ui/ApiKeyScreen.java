package ru.fastban.ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import ru.fastban.FastBanClient;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.groq.GroqClient;

/** Отдельное окно настроек ключа Groq и модели. */
public final class ApiKeyScreen extends Screen {
    private final Screen parent;

    private int panelX;
    private int panelWidth;

    private TextFieldWidget keyField;
    private TextFieldWidget modelField;
    private FlatButton showHideButton;
    private FlatButton testButton;
    private FlatButton saveButton;
    private FlatButton backButton;
    private FlatButton presetMainButton;
    private FlatButton presetFallbackButton;

    private boolean keyHidden = true;
    private boolean testing = false;
    private String status = "";
    private int statusColor = Colors.TEXT_DIM;

    public ApiKeyScreen(Screen parent) {
        super(Text.literal("FastBan — API ключ"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();

        this.panelWidth = Math.min(440, this.width - 28);
        this.panelX = (this.width - this.panelWidth) / 2;

        int px = this.panelX;
        int fullWidth = this.panelWidth;

        // ---- Ключ ----
        int toggleWidth = 96;
        int keyWidth = fullWidth - toggleWidth - 6;
        this.keyField = new TextFieldWidget(this.textRenderer, px, 72, keyWidth, 18, Text.literal("gsk_..."));
        this.keyField.setMaxLength(512);
        this.keyField.setPlaceholder(Text.literal("gsk_..."));
        this.keyField.setText(config.apiKey == null ? "" : config.apiKey);
        this.keyField.addFormatter((text, firstCharacterIndex) -> {
            if (!this.keyHidden) {
                return OrderedText.styledForwardsVisitedString(text, Style.EMPTY);
            }
            StringBuilder dots = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                dots.append('•');
            }
            return OrderedText.styledForwardsVisitedString(dots.toString(), Style.EMPTY);
        });
        this.addDrawableChild(this.keyField);

        this.showHideButton = new FlatButton(px + keyWidth + 6, 72, toggleWidth, 18, "Показать", () -> {
            this.keyHidden = !this.keyHidden;
            this.showHideButton.setLabel(this.keyHidden ? "Показать" : "Скрыть");
        });
        this.addDrawableChild(this.showHideButton);

        // ---- Модель ----
        this.modelField = new TextFieldWidget(this.textRenderer, px, 104, fullWidth, 18, Text.literal("Модель"));
        this.modelField.setMaxLength(128);
        this.modelField.setPlaceholder(Text.literal("Модель Groq"));
        this.modelField.setText(config.model == null || config.model.isBlank() ? FastBanConfig.DEFAULT_MODEL : config.model);
        this.addDrawableChild(this.modelField);

        int half = (fullWidth - 8) / 2;
        this.presetMainButton = new FlatButton(px, 130, half, 18, FastBanConfig.DEFAULT_MODEL,
                () -> this.modelField.setText(FastBanConfig.DEFAULT_MODEL));
        this.addDrawableChild(this.presetMainButton);
        this.presetFallbackButton = new FlatButton(px + half + 8, 130, fullWidth - half - 8, 18, FastBanConfig.DEFAULT_FALLBACK_MODEL,
                () -> this.modelField.setText(FastBanConfig.DEFAULT_FALLBACK_MODEL));
        this.addDrawableChild(this.presetFallbackButton);

        // ---- Кнопки внизу ----
        int bottom = this.height - 14 - 20;
        this.testButton = new FlatButton(px, bottom, 120, 20, "Тест ключа", this::onTestKey);
        this.addDrawableChild(this.testButton);
        this.backButton = new FlatButton(px + fullWidth - 80, bottom, 80, 20, "Назад", this::onBack);
        this.addDrawableChild(this.backButton);
        this.saveButton = new FlatButton(px + fullWidth - 80 - 8 - 100, bottom, 100, 20, "Сохранить", this::onSave).accent();
        this.addDrawableChild(this.saveButton);
    }

    private void onTestKey() {
        if (this.testing) {
            return;
        }
        String key = this.keyField.getText().trim();
        if (key.isEmpty()) {
            this.status = "Сначала вставь API-ключ";
            this.statusColor = Colors.RED;
            return;
        }
        String model = this.modelField.getText().trim();
        this.testing = true;
        this.status = "Проверяю ключ...";
        this.statusColor = Colors.TEXT_DIM;

        GroqClient groq = FastBanClient.getInstance().getGroqClient();
        MinecraftClient client = MinecraftClient.getInstance();
        groq.testKey(key, model).whenComplete((result, error) -> client.execute(() -> {
            this.testing = false;
            if (error != null) {
                this.status = "Ошибка: " + FastBanClient.rootMessage(error);
                this.statusColor = Colors.RED;
                return;
            }
            this.status = result.message();
            if (!result.ok()) {
                this.statusColor = Colors.RED;
            } else if (result.modelMissing()) {
                this.statusColor = Colors.YELLOW;
            } else {
                this.statusColor = Colors.GREEN;
            }
        }));
    }

    private void onSave() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        config.apiKey = this.keyField.getText().trim();
        String model = this.modelField.getText().trim();
        config.model = model.isEmpty() ? FastBanConfig.DEFAULT_MODEL : model;
        if (config.fallbackModel == null || config.fallbackModel.isBlank()) {
            config.fallbackModel = FastBanConfig.DEFAULT_FALLBACK_MODEL;
        }
        manager.saveConfig();
        this.onBack();
    }

    private void onBack() {
        this.client.setScreen(this.parent);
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

        context.drawText(this.textRenderer, "FastBan — API ключ", px, 42, Colors.TEXT, false);
        context.drawText(this.textRenderer, "Ключ Groq", px, 61, Colors.TEXT_DIM, false);
        context.drawText(this.textRenderer, "Модель", px, 93, Colors.TEXT_DIM, false);

        if (!this.status.isEmpty()) {
            String shown = this.textRenderer.trimToWidth(this.status, pw);
            context.drawText(this.textRenderer, shown, px, 160, this.statusColor, false);
        }
    }
}
