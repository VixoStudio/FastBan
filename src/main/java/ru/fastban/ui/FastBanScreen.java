package ru.fastban.ui;
import ru.fastban.i18n.Lang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import ru.fastban.FastBanClient;
import ru.fastban.command.CommandTemplate;
import ru.fastban.command.ReasonMode;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.LlmProvider;
import ru.fastban.config.ServerProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Главное меню FastBan: слева профили серверов, справа — две вкладки:
 * «Правила» (название, адрес, умная настройка команд, редактор правил)
 * и «Вопрос по правилам» (диалог по правилам активного профиля, без отдельного окна).
 */
public final class FastBanScreen extends Screen {
    private static final int MARGIN = 14;
    private static final int TOP = 44;

    private final List<FlatButton> profileButtons = new ArrayList<>();
    /** Куда возвращаться по «Назад»/Esc; null — просто закрыть меню. */
    private final Screen parent;
    private boolean askMode;
    private ServerProfile initialProfile;
    private ServerProfile editing;
    private String editingOriginalName = "";

    private int leftWidth;
    private int rightX;
    private int rightWidth;
    private int rulesLabelY;
    private String previewMute = "";
    private String previewBan = "";
    private String previewIpban = "";

    private TextFieldWidget nameField;
    private TextFieldWidget serverField;
    private MultiLineTextBox rulesBox;
    private TextFieldWidget askInput;
    private FlatButton tabRules;
    private FlatButton tabAsk;
    private FlatButton sendButton;
    private FlatButton clearAskButton;
    private FlatButton askButton;
    private FlatButton saveButton;
    private FlatButton addButton;
    private FlatButton deleteButton;
    private FlatButton apiKeyButton;
    private FlatButton settingsButton;
    private FlatButton commandsButton;

    private String status = "";
    private int statusColor = Colors.TEXT_DIM;

    public FastBanScreen() {
        super(Text.literal("FastBan"));
        this.parent = null;
        this.askMode = false;
    }

    public FastBanScreen(ServerProfile initialProfile) {
        super(Text.literal("FastBan"));
        this.parent = null;
        this.askMode = false;
        this.initialProfile = initialProfile;
    }

    /** Открывает меню с возвратом в parent. */
    public FastBanScreen(Screen parent, ServerProfile initialProfile) {
        super(Text.literal("FastBan"));
        this.parent = parent;
        this.askMode = false;
        this.initialProfile = initialProfile;
    }

    /** Открывает меню сразу на вкладке «Вопрос по правилам» (без отдельного окна диалога). */
    public FastBanScreen(Screen parent, boolean askMode) {
        super(Text.literal("FastBan"));
        this.parent = parent;
        this.askMode = askMode;
    }

    /** Открывает вкладку «Вопрос по правилам» и сразу отправляет вопрос (для /fastban ask …). */
    public FastBanScreen(Screen parent, String initialQuestion) {
        super(Text.literal("FastBan"));
        this.parent = parent;
        this.askMode = true;
        if (initialQuestion != null && !initialQuestion.isBlank()) {
            FastBanClient.getInstance().getAskSession().queue(initialQuestion);
        }
    }

    @Override
    public void close() {
        this.client.setScreen(this.parent);
    }

    @Override
    protected void init() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();

        if (this.initialProfile != null && manager.findProfile(this.initialProfile.profileName) == this.initialProfile) {
            this.editing = this.initialProfile;
            this.initialProfile = null;
        }
        if (this.editing == null || manager.findProfile(this.editing.profileName) != this.editing) {
            ServerProfile active = manager.getActiveProfile();
            this.editing = active == null ? new ServerProfile() : active;
        }
        this.editingOriginalName = this.editing.profileName;
        this.profileButtons.clear();

        this.leftWidth = Math.max(110, Math.min(150, this.width / 4));
        this.rightX = MARGIN + this.leftWidth + MARGIN;
        this.rightWidth = Math.max(140, this.width - this.rightX - MARGIN);

        // ---- Левая колонка: список профилей ----
        int listTop = TOP + 16;
        int buttonsY = this.height - MARGIN - 20;
        List<ServerProfile> profiles = manager.getProfiles();
        int available = Math.max(20, buttonsY - 6 - listTop);
        int rowHeight = profiles.isEmpty() ? 20 : Math.max(11, Math.min(20, available / profiles.size()));
        // Если профилей слишком много и они перестают помещаться — показываем столько,
        // сколько влезает: список не должен заезжать на кнопки «+ Профиль»/«Удалить».
        int maxRows = Math.max(1, available / rowHeight);
        int rowY = listTop;
        for (int i = 0; i < profiles.size() && i < maxRows; i++) {
            ServerProfile profile = profiles.get(i);
            String label = this.textRenderer.trimToWidth(profile.profileName, this.leftWidth - 12);
            FlatButton button = new FlatButton(MARGIN, rowY, this.leftWidth, rowHeight - 2, label, () -> this.selectProfile(profile));
            if (profile == this.editing) {
                button.accent();
            }
            this.profileButtons.add(button);
            this.addDrawableChild(button);
            rowY += rowHeight;
        }
        int half = (this.leftWidth - 4) / 2;
        this.addButton = new FlatButton(MARGIN, buttonsY, half, 20, Lang.tr("+ Профиль"), this::onAddProfile);
        this.addDrawableChild(this.addButton);
        this.deleteButton = new FlatButton(MARGIN + half + 4, buttonsY, this.leftWidth - half - 4, 20, Lang.tr("Удалить"), this::onDeleteProfile).danger();
        this.addDrawableChild(this.deleteButton);

        // ---- Шапка ----
        this.apiKeyButton = new FlatButton(this.width - MARGIN - 88, 8, 88, 18, Lang.tr("API ключ"), this::openApiKeyScreen);
        this.addDrawableChild(this.apiKeyButton);
        this.settingsButton = new FlatButton(this.width - MARGIN - 88 - 6 - 84, 8, 84, 18, Lang.tr("Настройки"),
                this::openSettingsScreen);
        this.addDrawableChild(this.settingsButton);

        int fx = this.rightX;
        int fw = this.rightWidth;

        // ---- Вкладки: Правила | Вопрос по правилам ----
        int tabW = Math.max(90, Math.min(130, (fw - 6) / 2));
        this.tabRules = new FlatButton(fx, TOP, tabW, 14, Lang.tr("Правила"), () -> this.switchMode(false));
        if (!this.askMode) {
            this.tabRules.accent();
        }
        this.addDrawableChild(this.tabRules);
        this.tabAsk = new FlatButton(fx + tabW + 6, TOP, fw - tabW - 6, 14, Lang.tr("Вопрос по правилам"), this::onOpenAsk);
        if (this.askMode) {
            this.tabAsk.accent();
        }
        this.addDrawableChild(this.tabAsk);

        if (this.askMode) {
            this.initAsk(fx, fw);
        } else {
            this.initRules(fx, fw);
        }
    }

    /** Вкладка «Правила»: поля профиля, умная настройка, редактор правил. */
    private void initRules(int fx, int fw) {
        int columnGap = 10;
        int firstWidth = Math.max(70, (fw - columnGap) / 2);
        int secondWidth = Math.max(70, fw - firstWidth - columnGap);

        // Сетка (без наложений): вкладки 44..58, подписи 60..69, поля 70..88,
        // умная настройка 92..110, подсказки 114..143, подпись правил 146..155, правила 158..height-42.
        this.nameField = this.addField(fx, 70, firstWidth, Lang.tr("Название профиля"), this.editing.profileName, 48);
        this.serverField = this.addField(fx + firstWidth + columnGap, 70, secondWidth,
                Lang.tr("Сервер или IP (можно несколько)"), this.editing.serverAddress, 128);

        int commandsWidth = Math.max(150, Math.min(fw - 96, 240));
        this.commandsButton = new FlatButton(fx, 92, commandsWidth, 18,
                Lang.tr("Умная настройка команд…"), this::onOpenCommandSetup).accent();
        this.addDrawableChild(this.commandsButton);
        int checkWidth = fw - commandsWidth - 6;
        if (checkWidth >= 70) {
            this.askButton = new FlatButton(fx + commandsWidth + 6, 92, checkWidth, 18,
                    Lang.tr("Проверить профиль"), this::onCheckProfile);
            this.addDrawableChild(this.askButton);
        }

        int rulesTop = 158;
        this.rulesLabelY = rulesTop - 12;
        if (this.editing != null) {
            this.previewMute = Lang.tr("Мут: ") + CommandTemplate.templateForProfile(this.editing, "mute")
                    + "  ·  {reason} → " + ReasonMode.fromKey(this.editing.muteReasonMode).label();
            this.previewBan = Lang.tr("Бан: ") + CommandTemplate.templateForProfile(this.editing, "ban")
                    + "  ·  {reason} → " + ReasonMode.fromKey(this.editing.banReasonMode).label();
            this.previewIpban = Lang.tr("IP-бан: ") + CommandTemplate.templateForProfile(this.editing, "ipban")
                    + "  ·  {reason} → " + ReasonMode.fromKey(this.editing.ipBanReasonMode).label()
                    + Lang.tr("  ·  кик/варн — в настройке команд");
        } else {
            this.previewMute = "";
            this.previewBan = "";
            this.previewIpban = "";
        }
        int rulesBottom = this.height - MARGIN - 28;
        int rulesHeight = Math.max(40, rulesBottom - rulesTop);
        this.rulesBox = new MultiLineTextBox(this.textRenderer, fx, rulesTop, fw, rulesHeight,
                this.editing.rulesText, Lang.tr("Сводка правил сервера: пункты, сроки наказаний..."));
        this.addDrawableChild(this.rulesBox);

        this.saveButton = new FlatButton(fx + fw - 110, this.height - MARGIN - 20, 110, 20, Lang.tr("Сохранить"), this::onSave).accent();
        this.addDrawableChild(this.saveButton);
    }

    /** Вкладка «Вопрос по правилам»: история диалога, поле ввода и кнопки — без отдельного окна. */
    private void initAsk(int fx, int fw) {
        int bottomY = this.height - MARGIN - 20;
        int inputW = Math.max(60, fw - 90 - 6 - 80 - 6);
        this.askInput = new TextFieldWidget(this.textRenderer, fx, bottomY, inputW, 18,
                Text.literal(Lang.tr("Вопрос по правилам")));
        this.askInput.setMaxLength(500);
        this.askInput.setPlaceholder(Text.literal(Lang.tr("Например: сколько дают за читы?")));
        this.addDrawableChild(this.askInput);

        this.sendButton = new FlatButton(fx + inputW + 6, bottomY, 90, 18, Lang.tr("Спросить"), this::onSendAsk).accent();
        this.addDrawableChild(this.sendButton);
        this.clearAskButton = new FlatButton(fx + inputW + 6 + 90 + 6, bottomY, Math.min(80, fw - inputW - 90 - 12), 18,
                Lang.tr("Очистить"), () -> FastBanClient.getInstance().getAskSession().clear());
        this.addDrawableChild(this.clearAskButton);

        // Область диалога: от подписи провайдера до поля ввода, без наложений.
        FastBanClient.getInstance().getAskSession().setBounds(fx, 76, fw, bottomY - 8 - 76);

        if (FastBanClient.getInstance().getAskSession().hasQueuedQuestion()) {
            String queued = FastBanClient.getInstance().getAskSession().takeQueuedQuestion();
            this.askInput.setText(queued);
            FastBanClient.getInstance().getAskSession().sendFrom(this.askInput);
        }
    }

    private void switchMode(boolean toAsk) {
        if (toAsk == this.askMode) {
            return;
        }
        this.askMode = toAsk;
        this.clearAndInit();
    }

    private TextFieldWidget addField(int x, int y, int width, String placeholder, String value, int maxLength) {
        TextFieldWidget field = new TextFieldWidget(this.textRenderer, x, y, width, 18, Text.literal(placeholder));
        field.setPlaceholder(Text.literal(placeholder));
        field.setMaxLength(maxLength);
        field.setText(value == null ? "" : value);
        this.addDrawableChild(field);
        return field;
    }

    private void selectProfile(ServerProfile profile) {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        this.editing = profile;
        this.editingOriginalName = profile.profileName;
        manager.setActiveProfile(profile.profileName);
        this.setStatus("", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void onAddProfile() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        ServerProfile created = manager.createProfile();
        manager.setActiveProfile(created.profileName);
        this.editing = created;
        this.editingOriginalName = created.profileName;
        this.setStatus(Lang.tr("Создан пустой профиль \"") + created.profileName + "\"", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void onDeleteProfile() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        if (this.editing == null || !manager.deleteProfile(this.editing)) {
            this.setStatus(Lang.tr("Нельзя удалить единственный профиль"), Colors.RED);
            return;
        }
        ServerProfile active = manager.getActiveProfile();
        this.editing = active == null ? new ServerProfile() : active;
        this.editingOriginalName = this.editing.profileName;
        this.setStatus(Lang.tr("Профиль удалён"), Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void onSave() {
        if (this.saveProfileFromFields()) {
            this.setStatus(Lang.tr("Сохранено"), Colors.GREEN);
            this.clearAndInit();
        }
    }

    private boolean saveProfileFromFields() {
        if (this.askMode || this.nameField == null || this.rulesBox == null) {
            return true;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        String newName = this.nameField.getText().trim();
        if (newName.isEmpty()) {
            this.setStatus(Lang.tr("Укажите название профиля"), Colors.RED);
            return false;
        }
        ServerProfile existing = manager.findProfile(newName);
        if (existing != null && existing != this.editing) {
            this.setStatus(Lang.tr("Профиль \"") + newName + Lang.tr("\" уже существует"), Colors.RED);
            return false;
        }

        String originalName = this.editingOriginalName;
        this.editing.profileName = newName;
        this.editing.serverAddress = this.serverField.getText().trim();
        this.editing.rulesText = this.rulesBox.getText();
        this.editingOriginalName = newName;

        manager.saveProfile(originalName, this.editing);
        manager.setActiveProfile(newName);
        return true;
    }

    private void onOpenCommandSetup() {
        if (this.editing == null || !this.saveProfileFromFields()) {
            return;
        }
        this.client.setScreen(new CommandSetupScreen(this, this.editing, this.editingOriginalName));
    }

    /** Переключение на вкладку вопросов из режима правил: правки профиля предварительно сохраняются. */
    private void onOpenAsk() {
        if (this.askMode) {
            return;
        }
        if (this.editing != null && !this.saveProfileFromFields()) {
            return;
        }
        this.switchMode(true);
    }

    /** Быстрая проверка заполнения профиля без сохранения и обращения к сети. */
    private void onCheckProfile() {
        if (this.editing == null) {
            return;
        }
        String name = this.nameField != null ? this.nameField.getText().trim() : this.editing.profileName;
        if (name.isEmpty()) {
            this.setStatus(Lang.tr("Укажи название профиля"), Colors.RED);
            return;
        }
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        ServerProfile existing = manager.findProfile(name);
        if (existing != null && existing != this.editing) {
            this.setStatus(Lang.tr("Профиль \"") + name + Lang.tr("\" уже существует"), Colors.RED);
            return;
        }
        String rules = this.rulesBox != null ? this.rulesBox.getText() : this.editing.rulesText;
        if (rules == null || rules.isBlank()) {
            this.setStatus(Lang.tr("Правила не заполнены"), Colors.RED);
            return;
        }
        for (String type : CommandTemplate.TYPES) {
            String template = CommandTemplate.templateForProfile(this.editing, type);
            if (!CommandTemplate.hasPlaceholder(template, CommandTemplate.PLACEHOLDER_NICK)) {
                this.setStatus(Lang.tr("В шаблоне «") + typeLabel(type) + Lang.tr("» нет {nick}"), Colors.RED);
                return;
            }
        }
        this.setStatus(Lang.tr("Профиль заполнен"), Colors.GREEN);
    }

    private static String typeLabel(String type) {
        return switch (CommandTemplate.normalizeType(type)) {
            case "ban" -> Lang.tr("Бан");
            case "ipban" -> Lang.tr("IP-бан");
            case "kick" -> Lang.tr("Кик");
            case "warn" -> Lang.tr("Варн");
            default -> Lang.tr("Мут");
        };
    }

    /** Отправка вопроса из поля ввода на вкладке вопросов. */
    private void onSendAsk() {
        FastBanClient.getInstance().getAskSession().sendFrom(this.askInput);
    }

    private void openApiKeyScreen() {
        this.client.setScreen(new ApiKeyScreen(this));
    }

    private void openSettingsScreen() {
        this.client.setScreen(new SettingsScreen(this));
    }

    private void setStatus(String text, int color) {
        this.status = text == null ? "" : text;
        this.statusColor = color;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (this.askMode && this.askInput != null && this.askInput.isFocused()
                && (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER)) {
            this.onSendAsk();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (this.askMode) {
            return FastBanClient.getInstance().getAskSession().mouseScrolled(mouseX, mouseY, verticalAmount);
        }
        return this.rulesBox != null
                && this.rulesBox.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        Draw.screenBackground(context, this.width, this.height);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        int panelTop = TOP - 4;
        int panelBottom = this.height - MARGIN + 4;
        int panelHeight = panelBottom - panelTop;

        // панели-подложки
        Draw.panel(context, MARGIN - 4, panelTop, this.leftWidth + 8, panelHeight, Colors.PANEL_BG_ALT, Colors.BORDER);
        Draw.panel(context, this.rightX - 6, panelTop, this.rightWidth + 10, panelHeight, Colors.PANEL_BG, Colors.BORDER);

        super.render(context, mouseX, mouseY, deltaTicks);

        // шапка
        context.drawText(this.textRenderer, "FastBan", MARGIN, 12, Colors.TEXT, false);
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();
        LlmProvider headerProvider = LlmProvider.fromId(config.provider);
        boolean keySet = !headerProvider.needsKey() || config.hasAnyKey(headerProvider);
        String keyText = !headerProvider.needsKey() ? Lang.tr("Бесплатный режим")
                : (keySet ? Lang.tr("Ключ задан") : Lang.tr("Ключ не задан"));
        int titleWidth = this.textRenderer.getWidth("FastBan");
        int dotX = MARGIN + titleWidth + 10;
        context.fill(dotX, 15, dotX + 6, 21, keySet ? Colors.GREEN : Colors.RED);
        context.drawText(this.textRenderer, keyText, dotX + 10, 14, Colors.TEXT_DIM, false);
        if (this.width >= 420) {
            String hint = Lang.tr("Проверка: ") + ru.fastban.config.CheckTrigger.describe(config)
                    + (config.checkDoubleClick ? Lang.tr(" / дабл-клик") : "")
                    + Lang.tr(" в чате  ·  Меню: Right Shift  ·  Выдача: с подтверждением");
            int hintX = dotX + 10 + this.textRenderer.getWidth(keyText) + 12;
            // Подсказка не должна заезжать на кнопки «Настройки» и «API ключ» справа.
            int rightBound = this.settingsButton != null ? this.settingsButton.getX() : this.apiKeyButton.getX();
            int hintWidth = rightBound - 8 - hintX;
            if (hintWidth > 40) {
                context.drawText(this.textRenderer, this.textRenderer.trimToWidth(hint, hintWidth),
                        hintX, 14, Colors.TEXT_DISABLED, false);
            }
        }

        // подписи левой колонки
        context.drawText(this.textRenderer, Lang.tr("ПРОФИЛИ"), MARGIN + 2, TOP + 2, Colors.TEXT_DISABLED, false);

        if (this.askMode) {
            this.renderAsk(context, manager);
        } else {
            this.renderRules(context, manager, config);
        }
    }

    /** Рендер вкладки «Правила»: подписи, превью команд, предупреждение о пустых правилах. */
    private void renderRules(DrawContext context, ConfigManager manager, FastBanConfig config) {
        context.drawText(this.textRenderer, Lang.tr("Название профиля"), this.rightX, 60, Colors.TEXT_DISABLED, false);
        context.drawText(this.textRenderer, Lang.tr("Сервер или IP (можно несколько)"), this.rightX + (this.rightWidth - 10) / 2 + 10,
                60, Colors.TEXT_DISABLED, false);

        // подсказки и предпросмотр команд под кнопкой умной настройки
        int infoX = this.rightX;
        int infoY = 114;
        if (this.editing != null) {
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(this.previewMute, this.rightWidth),
                    infoX, infoY, Colors.TEXT_DIM, false);
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(this.previewBan, this.rightWidth),
                    infoX, infoY + 10, Colors.TEXT_DIM, false);
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(this.previewIpban, this.rightWidth),
                    infoX, infoY + 20, Colors.TEXT_DIM, false);
        }

        context.drawText(this.textRenderer, Lang.tr("Правила сервера"), this.rightX, this.rulesLabelY, Colors.TEXT_DIM, false);
        if (this.editing != null && (this.editing.rulesText == null || this.editing.rulesText.isBlank())) {
            String warn = Lang.tr("— пусто: вставь правила сервера (Ctrl+V)");
            int labelWidth = this.textRenderer.getWidth(Lang.tr("Правила сервера"));
            int warnWidth = Math.max(10, this.rightWidth - labelWidth - 6);
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(warn, warnWidth),
                    this.rightX + labelWidth + 6, this.rulesLabelY, Colors.RED, false);
        }

        // статус сохранения
        if (!this.status.isEmpty()) {
            String shown = this.textRenderer.trimToWidth(this.status, this.rightWidth - 120);
            context.drawText(this.textRenderer, shown, this.rightX, this.height - MARGIN - 14, this.statusColor, false);
        }
    }

    /** Рендер вкладки «Вопрос по правилам»: подпись провайдера/профиля и история диалога. */
    private void renderAsk(DrawContext context, ConfigManager manager) {
        ServerProfile profile = manager.getActiveProfile();
        String profileName = profile == null ? Lang.tr("нет профиля") : profile.profileName;
        FastBanConfig config = manager.getConfig();
        LlmProvider provider = LlmProvider.fromId(config.provider);
        String subtitle = Lang.tr("Провайдер: ") + (provider.autoFree() ? Lang.tr("авто") : provider.label) + Lang.tr(" · профиль: ") + profileName;
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(subtitle, this.rightWidth),
                this.rightX, 60, Colors.TEXT_DIM, false);

        FastBanClient.getInstance().getAskSession().render(context, this.textRenderer);
    }
}
