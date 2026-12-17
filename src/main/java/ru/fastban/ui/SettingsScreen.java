package ru.fastban.ui;
import ru.fastban.i18n.Lang;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import ru.fastban.FastBanClient;
import ru.fastban.config.CheckTrigger;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.ThemeConfig;

/**
 * Общие настройки FastBan: тема (цвета всех элементов и градиент) и управление
 * (сочетание для проверки сообщения в чате, поведение, контекст).
 * Изменения применяются и сохраняются сразу.
 */
public final class SettingsScreen extends Screen {
    private static final int CONTENT_X = 18;
    private static final int TAB_INTERFACE = 0;
    private static final int TAB_CONTROLS = 1;

    private static final int[] COLOR_INDEX = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
    private static final String[] COLOR_LABELS = {
            Lang.tr("Фон экрана"), Lang.tr("Панель"), Lang.tr("Панель 2"), Lang.tr("Поле ввода"), Lang.tr("Рамка"), Lang.tr("Акцент"),
            Lang.tr("Текст"), Lang.tr("Текст 2"), Lang.tr("Успех"), Lang.tr("Ошибка"), Lang.tr("Предупреждение"), Lang.tr("Градиент 1"), Lang.tr("Градиент 2")
    };
    private static final String[] PRESET_KEYS = {"standard", "ocean", "sunset", "forest"};
    private static final String[] PRESET_LABELS = {Lang.tr("Стандарт"), Lang.tr("Океан"), Lang.tr("Закат"), Lang.tr("Лес")};
    private static final String[] CHANNEL_NAMES = {"R", "G", "B"};
    private static final int[] CHANNEL_SHIFTS = {16, 8, 0};

    private final Screen parent;
    private int tab = TAB_INTERFACE;
    private int selectedColor = 5;
    private boolean capturing;
    private String status = "";
    private int statusColor = Colors.TEXT_DIM;

    private TextFieldWidget hexField;
    private int leftW;
    private int rightX;
    private int rightW;
    private int contextRowY;

    public SettingsScreen(Screen parent) {
        super(Text.literal(Lang.tr("FastBan — настройки")));
        this.parent = parent;
    }

    private ConfigManager manager() {
        return FastBanClient.getInstance().getConfigManager();
    }

    private FastBanConfig config() {
        return this.manager().getConfig();
    }

    private void applyAndSave() {
        ConfigManager manager = this.manager();
        manager.getConfig().theme.normalize();
        Colors.apply(manager.getConfig().theme);
        manager.saveConfig();
    }

    private void saveOnly() {
        this.manager().saveConfig();
    }

    private void setStatus(String text, int color) {
        this.status = text == null ? "" : text;
        this.statusColor = color;
    }

    @Override
    protected void init() {
        FastBanConfig cfg = this.config();
        if (cfg.theme == null) {
            cfg.theme = new ThemeConfig();
            cfg.theme.normalize();
        }
        int contentW = Math.max(200, this.width - 2 * CONTENT_X);

        // ---- Вкладки ----
        int tabW = Math.min(150, (contentW - 6) / 2);
        FlatButton tabInterface = new FlatButton(CONTENT_X, 28, tabW, 16, Lang.tr("Интерфейс"), () -> this.switchTab(TAB_INTERFACE));
        if (this.tab == TAB_INTERFACE) {
            tabInterface.accent();
        }
        this.addDrawableChild(tabInterface);
        FlatButton tabControls = new FlatButton(CONTENT_X + tabW + 6, 28, tabW, 16, Lang.tr("Управление"),
                () -> this.switchTab(TAB_CONTROLS));
        if (this.tab == TAB_CONTROLS) {
            tabControls.accent();
        }
        this.addDrawableChild(tabControls);

        if (this.tab == TAB_INTERFACE) {
            this.initInterface(cfg, contentW);
        } else {
            this.initControls(cfg, contentW);
        }

        // ---- Назад ----
        FlatButton back = new FlatButton(this.width - CONTENT_X - 80, this.height - 28, 80, 20, Lang.tr("Назад"), this::onBack);
        this.addDrawableChild(back);
    }

    private void initInterface(FastBanConfig cfg, int contentW) {
        this.leftW = Math.max(150, Math.min(300, this.width * 2 / 5));
        this.rightX = CONTENT_X + this.leftW + 14;
        this.rightW = Math.max(120, this.width - CONTENT_X - this.rightX);

        // ---- Список цветов (одна или несколько колонок, если окно низкое) ----
        int listTop = 74;
        int bottomLimit = this.height - 48;
        int rowStep = 16;
        int maxRows = Math.max(1, (bottomLimit - listTop) / rowStep);
        int count = COLOR_INDEX.length;
        int cols = Math.max(1, Math.min(3, (count + maxRows - 1) / maxRows));
        int rowsPerCol = (count + cols - 1) / cols;
        int colGap = 4;
        int colW = Math.max(40, (this.leftW - colGap * (cols - 1)) / cols);
        for (int i = 0; i < count; i++) {
            int index = i;
            int col = i / rowsPerCol;
            int row = i % rowsPerCol;
            int bx = CONTENT_X + col * (colW + colGap);
            int by = listTop + row * rowStep;
            FlatButton button = new FlatButton(bx, by, colW, 14, COLOR_LABELS[i], () -> this.selectColor(index));
            if (i == this.selectedColor) {
                button.accent();
            }
            this.addDrawableChild(button);
        }

        // ---- HEX-поле выбранного цвета ----
        String currentHex = this.getColor(cfg.theme, this.selectedColor);
        this.hexField = new TextFieldWidget(this.textRenderer, this.rightX, 99, 96, 16, Text.literal("HEX"));
        this.hexField.setMaxLength(7);
        this.hexField.setPlaceholder(Text.literal("#RRGGBB"));
        this.hexField.setText(currentHex);
        this.hexField.setChangedListener(this::onHexChanged);
        this.addDrawableChild(this.hexField);

        // ---- Каналы R/G/B: кнопки -8/+8 ----
        for (int channel = 0; channel < 3; channel++) {
            int rowY = 124 + channel * 18;
            int ch = channel;
            FlatButton minus = new FlatButton(this.rightX + 44, rowY, 22, 14, "-",
                    () -> this.adjustChannel(ch, -8));
            this.addDrawableChild(minus);
            FlatButton plus = new FlatButton(this.rightX + 70, rowY, 22, 14, "+",
                    () -> this.adjustChannel(ch, 8));
            this.addDrawableChild(plus);
        }

        // ---- Градиент ----
        int halfW = Math.max(55, (this.rightW - 6) * 55 / 100);
        FlatButton gradientToggle = new FlatButton(this.rightX, 194, halfW, 18,
                Lang.tr("Градиент: ") + onOff(cfg.theme.gradientEnabled), this::toggleGradient);
        if (cfg.theme.gradientEnabled) {
            gradientToggle.accent();
        }
        this.addDrawableChild(gradientToggle);
        FlatButton direction = new FlatButton(this.rightX + halfW + 6, 194, Math.max(50, this.rightW - halfW - 6), 18,
                Lang.tr("Вид: ") + ("horizontal".equalsIgnoreCase(cfg.theme.gradientDirection) ? Lang.tr("горизонт.") : Lang.tr("вертикальный")),
                this::toggleDirection);
        this.addDrawableChild(direction);

        // ---- Пресеты ----
        int presetGap = this.rightW < 260 ? 2 : 4;
        int presetW = Math.max(24, (this.rightW - presetGap * (PRESET_LABELS.length - 1)) / PRESET_LABELS.length);
        for (int i = 0; i < PRESET_KEYS.length; i++) {
            String key = PRESET_KEYS[i];
            FlatButton preset = new FlatButton(this.rightX + i * (presetW + presetGap), 250, presetW, 16,
                    PRESET_LABELS[i], () -> this.applyPreset(key));
            this.addDrawableChild(preset);
        }

        FlatButton reset = new FlatButton(this.rightX, 274, Math.min(150, this.rightW), 18,
                Lang.tr("Сбросить цвета"), this::resetTheme).danger();
        this.addDrawableChild(reset);
    }

    private void initControls(FastBanConfig cfg, int contentW) {
        int modifierW = 150;
        FlatButton modifier = new FlatButton(CONTENT_X, 74, modifierW, 18,
                Lang.tr("Модификатор: ") + CheckTrigger.modifierLabel(cfg.checkModifier), this::cycleModifier);
        this.addDrawableChild(modifier);

        int bindingW = Math.max(100, Math.min(220, contentW - modifierW - 8));
        String bindingLabel = this.capturing ? Lang.tr("Нажми клавишу...") : Lang.tr("Привязка: ") + CheckTrigger.bindingLabel(cfg.checkKey);
        FlatButton binding = new FlatButton(CONTENT_X + modifierW + 8, 74, bindingW, 18, bindingLabel, this::startCapture);
        if (this.capturing) {
            binding.accent();
        }
        this.addDrawableChild(binding);

        // ---- Поведение ----
        int togglesTop = 152;
        int colGap = 8;
        int colW = Math.max(120, (contentW - colGap) / 2);
        this.addToggle(CONTENT_X, togglesTop, colW, Lang.tr("Автопереключение профиля: ") + onOff(cfg.autoSwitchProfile),
                () -> { cfg.autoSwitchProfile = !cfg.autoSwitchProfile; this.saveOnly(); });
        this.addToggle(CONTENT_X + colW + colGap, togglesTop, colW,
                Lang.tr("Уведомление о смене профиля: ") + onOff(cfg.notifyProfileSwitch),
                () -> { cfg.notifyProfileSwitch = !cfg.notifyProfileSwitch; this.saveOnly(); });
        this.addToggle(CONTENT_X, togglesTop + 24, colW, Lang.tr("Триггеры в чате: ") + onOff(cfg.showTriggersInChat),
                () -> { cfg.showTriggersInChat = !cfg.showTriggersInChat; this.saveOnly(); });
        this.addToggle(CONTENT_X + colW + colGap, togglesTop + 24, colW,
                Lang.tr("Пояснение в чате: ") + onOff(cfg.showExplainInChat),
                () -> { cfg.showExplainInChat = !cfg.showExplainInChat; this.saveOnly(); });
        this.addToggle(CONTENT_X, togglesTop + 48, colW, Lang.tr("Команда в чате: ") + onOff(cfg.showCommandInChat),
                () -> { cfg.showCommandInChat = !cfg.showCommandInChat; this.saveOnly(); });
        this.addToggle(CONTENT_X + colW + colGap, togglesTop + 48, colW,
                Lang.tr("Дабл-клик по сообщению: ") + onOff(cfg.checkDoubleClick), this::toggleDoubleClick);
        this.addToggle(CONTENT_X, togglesTop + 72, colW,
                Lang.tr("Несколько правил (3.1+3.2): ") + onOff(cfg.combineMultiRules),
                () -> { cfg.combineMultiRules = !cfg.combineMultiRules; this.saveOnly(); });
        this.addToggle(CONTENT_X + colW + colGap, togglesTop + 72, colW,
                Lang.tr("Складывать сроки: ") + onOff(cfg.sumViolationDurations),
                () -> { cfg.sumViolationDurations = !cfg.sumViolationDurations; this.saveOnly(); });
        this.addToggle(CONTENT_X, togglesTop + 96, colW,
                Lang.tr("Строгий тип наказания: ") + onOff(cfg.strictestViolationType),
                () -> { cfg.strictestViolationType = !cfg.strictestViolationType; this.saveOnly(); });

        // ---- Контекст сообщений (0–8) ----
        this.contextRowY = togglesTop + 124;
        FlatButton minus = new FlatButton(CONTENT_X + 210, this.contextRowY, 22, 14, "-",
                () -> this.adjustContext(-1));
        this.addDrawableChild(minus);
        FlatButton plus = new FlatButton(CONTENT_X + 236, this.contextRowY, 22, 14, "+",
                () -> this.adjustContext(1));
        this.addDrawableChild(plus);
    }

    private void addToggle(int x, int y, int width, String label, Runnable toggle) {
        FlatButton button = new FlatButton(x, y, width, 18, label, () -> {
            toggle.run();
            this.clearAndInit();
        });
        this.addDrawableChild(button);
    }

    private static String onOff(boolean value) {
        return value ? Lang.tr("вкл") : Lang.tr("выкл");
    }

    private void switchTab(int next) {
        if (next == this.tab) {
            return;
        }
        this.tab = next;
        this.capturing = false;
        this.status = "";
        this.statusColor = Colors.TEXT_DIM;
        this.clearAndInit();
    }

    private void selectColor(int index) {
        if (index < 0 || index >= COLOR_INDEX.length) {
            return;
        }
        this.selectedColor = index;
        this.setStatus("", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void onHexChanged(String raw) {
        if (!ThemeConfig.isValidHex(raw)) {
            return;
        }
        ThemeConfig theme = this.config().theme;
        String normalized = ThemeConfig.normalizeHex(raw, this.getColor(theme, this.selectedColor));
        this.setColor(theme, this.selectedColor, normalized);
        this.applyAndSave();
        this.setStatus(Lang.tr("Цвет применён: ") + normalized, Colors.GREEN);
    }

    private void adjustChannel(int channel, int delta) {
        ThemeConfig theme = this.config().theme;
        int rgb = ThemeConfig.rgb(this.getColor(theme, this.selectedColor));
        int shift = CHANNEL_SHIFTS[Math.max(0, Math.min(2, channel))];
        int value = (rgb >> shift) & 0xFF;
        value = Math.max(0, Math.min(255, value + delta));
        rgb = (rgb & ~(0xFF << shift)) | (value << shift);
        this.setColor(theme, this.selectedColor, ThemeConfig.hex(rgb));
        this.applyAndSave();
        this.setStatus("", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void toggleGradient() {
        ThemeConfig theme = this.config().theme;
        theme.gradientEnabled = !theme.gradientEnabled;
        this.applyAndSave();
        this.setStatus(Lang.tr("Градиент: ") + onOff(theme.gradientEnabled), Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void toggleDirection() {
        ThemeConfig theme = this.config().theme;
        theme.gradientDirection = "horizontal".equalsIgnoreCase(theme.gradientDirection) ? "vertical" : "horizontal";
        this.applyAndSave();
        this.setStatus("", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void applyPreset(String key) {
        ThemeConfig theme = this.config().theme;
        theme.applyPreset(key);
        this.applyAndSave();
        this.setStatus(Lang.tr("Тема применена"), Colors.GREEN);
        this.clearAndInit();
    }

    private void resetTheme() {
        ThemeConfig theme = this.config().theme;
        theme.reset();
        this.applyAndSave();
        this.setStatus(Lang.tr("Цвета сброшены"), Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void cycleModifier() {
        FastBanConfig cfg = this.config();
        String next = CheckTrigger.nextModifier(cfg.checkModifier);
        String key = CheckTrigger.normalizeKeyBinding(cfg.checkKey);
        if (CheckTrigger.MOD_NONE.equals(next) && (key.isEmpty() || "mouse:0".equals(key)) && !cfg.checkDoubleClick) {
            this.setStatus(Lang.tr("Включи дабл-клик или выбери клавишу/кнопку — иначе проверка останется без привязки"), Colors.YELLOW);
            return;
        }
        cfg.checkModifier = next;
        this.saveOnly();
        this.setStatus("", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    /** Переключает дабл-клик; если остаётся «Нет» без клавиши, возвращает Shift. */
    private void toggleDoubleClick() {
        FastBanConfig cfg = this.config();
        cfg.checkDoubleClick = !cfg.checkDoubleClick;
        if (!cfg.checkDoubleClick && CheckTrigger.isDoubleClickCombo(cfg)) {
            cfg.checkModifier = CheckTrigger.MOD_SHIFT;
        }
        this.saveOnly();
        this.setStatus(cfg.checkDoubleClick ? Lang.tr("Дабл-клик включён") : Lang.tr("Дабл-клик выключен"), Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void startCapture() {
        if (this.capturing) {
            return;
        }
        this.capturing = true;
        this.setStatus(Lang.tr("Нажми клавишу или кнопку мыши… (Esc — отмена, Delete — сбросить привязку)"), Colors.YELLOW);
        this.clearAndInit();
    }

    private void clearBinding() {
        FastBanConfig cfg = this.config();
        if (CheckTrigger.MOD_NONE.equals(CheckTrigger.normalizeModifier(cfg.checkModifier)) && !cfg.checkDoubleClick) {
            this.capturing = true;
            this.setStatus(Lang.tr("Модификатор «Нет»: включи дабл-клик или выбери Shift/Ctrl/Alt/клавишу"), Colors.RED);
            this.clearAndInit();
            return;
        }
        cfg.checkKey = "";
        this.saveOnly();
        this.capturing = false;
        this.setStatus(Lang.tr("Привязка сброшена: ") + CheckTrigger.describe(cfg), Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void adjustContext(int delta) {
        FastBanConfig cfg = this.config();
        int next = Math.max(0, Math.min(8, cfg.maxContextMessages + delta));
        if (next != cfg.maxContextMessages) {
            cfg.maxContextMessages = next;
            this.saveOnly();
            this.setStatus("", Colors.TEXT_DIM);
            this.clearAndInit();
        }
    }

    private void onBack() {
        this.capturing = false;
        this.saveOnly();
        this.client.setScreen(this.parent);
    }

    @Override
    public void close() {
        this.capturing = false;
        this.saveOnly();
        this.client.setScreen(this.parent);
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (this.capturing) {
            int key = input.key();
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                this.capturing = false;
                this.setStatus(Lang.tr("Отмена"), Colors.TEXT_DIM);
                this.clearAndInit();
                return true;
            }
            if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
                this.clearBinding();
                return true;
            }
            FastBanConfig cfg = this.config();
            cfg.checkKey = "key:" + key;
            cfg.checkModifier = CheckTrigger.normalizeModifier(cfg.checkModifier);
            this.saveOnly();
            this.capturing = false;
            this.setStatus(Lang.tr("Триггер: ") + CheckTrigger.describe(cfg), Colors.GREEN);
            this.clearAndInit();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (this.capturing) {
            int button = click.button();
            if (button >= 0 && button <= CheckTrigger.MAX_MOUSE_BUTTON) {
                FastBanConfig cfg = this.config();
                cfg.checkKey = "mouse:" + button;
                cfg.checkModifier = CheckTrigger.normalizeModifier(cfg.checkModifier);
                this.saveOnly();
                this.capturing = false;
                this.setStatus(Lang.tr("Триггер: ") + CheckTrigger.describe(cfg), Colors.GREEN);
                this.clearAndInit();
            }
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        Draw.screenBackground(context, this.width, this.height);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        Draw.panel(context, 8, 6, this.width - 16, this.height - 12, Colors.PANEL_BG, Colors.BORDER);
        super.render(context, mouseX, mouseY, deltaTicks);

        FastBanConfig cfg = this.config();
        int contentW = Math.max(200, this.width - 2 * CONTENT_X);
        context.drawText(this.textRenderer, Lang.tr("Настройки FastBan"), CONTENT_X, 12, Colors.TEXT, false);

        if (this.tab == TAB_INTERFACE) {
            this.renderInterface(context, cfg);
        } else {
            this.renderControls(context, cfg, contentW);
        }

        if (!this.status.isEmpty()) {
            int backX = this.width - CONTENT_X - 80;
            String shown = this.textRenderer.trimToWidth(this.status, Math.max(60, backX - CONTENT_X - 10));
            context.drawText(this.textRenderer, shown, CONTENT_X, this.height - 22, this.statusColor, false);
        }
    }

    private void renderInterface(DrawContext context, FastBanConfig cfg) {
        ThemeConfig theme = cfg.theme;
        int rx = this.rightX;
        int rw = this.rightW;

        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(
                Lang.tr("Цвет: ") + COLOR_LABELS[this.selectedColor], rw), rx, 48, Colors.TEXT, false);
        int swatch = 0xFF000000 | ThemeConfig.rgb(this.getColor(theme, this.selectedColor));
        Draw.surface(context, rx, 60, rw, 22, swatch);
        Draw.border(context, rx, 60, rw, 22, Colors.BORDER);

        context.drawText(this.textRenderer, "HEX", rx, 87, Colors.TEXT_DIM, false);

        int rgb = ThemeConfig.rgb(this.getColor(theme, this.selectedColor));
        for (int channel = 0; channel < 3; channel++) {
            int rowY = 124 + channel * 18;
            int shift = CHANNEL_SHIFTS[channel];
            int value = (rgb >> shift) & 0xFF;
            context.drawText(this.textRenderer, CHANNEL_NAMES[channel], rx, rowY + 3, Colors.TEXT_DIM, false);
            context.drawText(this.textRenderer, String.valueOf(value), rx + 14, rowY + 3, Colors.TEXT, false);
            int barX = rx + 102;
            int barW = rw - 102;
            if (barW >= 8) {
                context.fill(barX, rowY + 3, barX + barW, rowY + 11, Colors.INPUT_BG);
                int fillColor = switch (channel) {
                    case 0 -> 0xFFFF5A5A;
                    case 1 -> 0xFF4CD07D;
                    default -> 0xFF5A9BFF;
                };
                int fillW = Math.max(0, (barW - 2) * value / 255);
                if (fillW > 0) {
                    context.fill(barX + 1, rowY + 4, barX + 1 + fillW, rowY + 10, fillColor);
                }
                Draw.border(context, barX, rowY + 3, barW, 8, Colors.BORDER);
            }
        }

        context.drawText(this.textRenderer, Lang.tr("Градиент и пресеты"), rx, 182, Colors.TEXT_DIM, false);
        // Превью градиента (или сплошной цвет, если градиент выключен).
        if (theme.gradientEnabled) {
            Draw.gradient(context, rx, 220, rw, 14, 0xFF000000 | Colors.GRADIENT_FROM,
                    0xFF000000 | Colors.GRADIENT_TO, Colors.GRADIENT_DIRECTION);
        } else {
            context.fill(rx, 220, rx + rw, 234, Colors.SCREEN_BG);
        }
        Draw.border(context, rx, 220, rw, 14, Colors.BORDER);
        context.drawText(this.textRenderer, Lang.tr("Пресеты:"), rx, 238, Colors.TEXT_DIM, false);
    }

    private void renderControls(DrawContext context, FastBanConfig cfg, int contentW) {
        context.drawText(this.textRenderer, Lang.tr("Проверка сообщения в чате"), CONTENT_X, 50, Colors.TEXT_DIM, false);
        String help1 = this.capturing
                ? Lang.tr("Нажми клавишу или кнопку мыши. Esc — отмена, Delete — сбросить привязку.")
                : Lang.tr("Проверка запускается сочетанием и/или двойным кликом ЛКМ по сообщению.");
        String help2 = Lang.tr("«Нет» без клавиши (или с ЛКМ) = дабл-клик: клик + клик. Нужен модификатор, клавиша/кнопка или дабл-клик.");
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(help1, contentW), CONTENT_X, 98,
                this.capturing ? Colors.YELLOW : Colors.TEXT_DIM, false);
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(help2, contentW), CONTENT_X, 110,
                Colors.TEXT_DIM, false);
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(
                        Lang.tr("Сейчас: ") + CheckTrigger.describe(cfg), contentW), CONTENT_X, 128, Colors.ACCENT, false);

        context.drawText(this.textRenderer, Lang.tr("Поведение в чате"), CONTENT_X, 140, Colors.TEXT_DIM, false);
        context.drawText(this.textRenderer, Lang.tr("Контекст сообщений: ") + cfg.maxContextMessages + " (0–8)",
                CONTENT_X, this.contextRowY + 3, Colors.TEXT_DIM, false);
    }

    // ---- Доступ к полям темы по индексу строки списка ----

    private String getColor(ThemeConfig theme, int index) {
        return switch (index) {
            case 0 -> theme.screenBg;
            case 1 -> theme.panelBg;
            case 2 -> theme.panelAlt;
            case 3 -> theme.inputBg;
            case 4 -> theme.border;
            case 5 -> theme.accent;
            case 6 -> theme.text;
            case 7 -> theme.textDim;
            case 8 -> theme.success;
            case 9 -> theme.danger;
            case 10 -> theme.warning;
            case 11 -> theme.gradientFrom;
            default -> theme.gradientTo;
        };
    }

    private void setColor(ThemeConfig theme, int index, String hex) {
        switch (index) {
            case 0 -> theme.screenBg = hex;
            case 1 -> theme.panelBg = hex;
            case 2 -> theme.panelAlt = hex;
            case 3 -> theme.inputBg = hex;
            case 4 -> theme.border = hex;
            case 5 -> theme.accent = hex;
            case 6 -> theme.text = hex;
            case 7 -> theme.textDim = hex;
            case 8 -> theme.success = hex;
            case 9 -> theme.danger = hex;
            case 10 -> theme.warning = hex;
            case 11 -> theme.gradientFrom = hex;
            default -> theme.gradientTo = hex;
        }
    }
}
