package ru.fastban.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.CheckboxWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import ru.fastban.FastBanClient;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.ServerProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Главное меню FastBan: слева профили серверов, справа поля активного профиля
 * и многострочный редактор правил.
 */
public final class FastBanScreen extends Screen {
    private static final int MARGIN = 14;
    private static final int TOP = 44;

    private final List<FlatButton> profileButtons = new ArrayList<>();
    private ServerProfile editing;
    private String editingOriginalName = "";

    private int leftWidth;
    private int rightX;
    private int rightWidth;
    private int rulesLabelY;

    private TextFieldWidget nameField;
    private TextFieldWidget serverField;
    private TextFieldWidget muteField;
    private TextFieldWidget banField;
    private CheckboxWidget autoSendCheck;
    private boolean autoSendValue;
    private MultiLineTextBox rulesBox;
    private FlatButton saveButton;
    private FlatButton addButton;
    private FlatButton deleteButton;
    private FlatButton apiKeyButton;

    private String status = "";
    private int statusColor = Colors.TEXT_DIM;

    public FastBanScreen() {
        super(Text.literal("FastBan"));
    }

    @Override
    protected void init() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        FastBanConfig config = manager.getConfig();

        if (this.editing == null || manager.findProfile(this.editing.profileName) != this.editing) {
            ServerProfile active = manager.getActiveProfile();
            this.editing = active == null ? new ServerProfile() : active;
            this.editingOriginalName = this.editing.profileName;
        }
        this.autoSendValue = config.autoSendCommand;
        this.profileButtons.clear();

        this.leftWidth = Math.max(110, Math.min(150, this.width / 4));
        this.rightX = MARGIN + this.leftWidth + MARGIN;
        this.rightWidth = Math.max(140, this.width - this.rightX - MARGIN);

        // ---- Левая колонка: список профилей ----
        int listTop = TOP + 12;
        int buttonsY = this.height - MARGIN - 20;
        List<ServerProfile> profiles = manager.getProfiles();
        int available = Math.max(20, buttonsY - 6 - listTop);
        int rowHeight = profiles.isEmpty() ? 20 : Math.max(14, Math.min(20, available / profiles.size()));
        int rowY = listTop;
        for (ServerProfile profile : profiles) {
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
        this.addButton = new FlatButton(MARGIN, buttonsY, half, 20, "+ Профиль", this::onAddProfile);
        this.addDrawableChild(this.addButton);
        this.deleteButton = new FlatButton(MARGIN + half + 4, buttonsY, this.leftWidth - half - 4, 20, "Удалить", this::onDeleteProfile).danger();
        this.addDrawableChild(this.deleteButton);

        // ---- Шапка ----
        this.apiKeyButton = new FlatButton(this.width - MARGIN - 88, 8, 88, 18, "API ключ", this::openApiKeyScreen);
        this.addDrawableChild(this.apiKeyButton);

        // ---- Правая колонка: поля профиля ----
        int fx = this.rightX;
        int fw = this.rightWidth;
        int y = TOP + 4;
        int gap = 8;
        int fieldHeight = 18;
        int columnGap = 10;
        int firstWidth = Math.max(70, (fw - columnGap) / 2);
        int secondWidth = Math.max(70, fw - firstWidth - columnGap);

        this.nameField = this.addField(fx, y, firstWidth, "Название профиля", this.editing.profileName, 48);
        this.serverField = this.addField(fx + firstWidth + columnGap, y, secondWidth, "IP/домен сервера", this.editing.serverAddress, 128);
        y += fieldHeight + gap;
        this.muteField = this.addField(fx, y, firstWidth, "Команда мута", this.editing.muteCommand, 200);
        this.banField = this.addField(fx + firstWidth + columnGap, y, secondWidth, "Команда бана", this.editing.banCommand, 200);
        y += fieldHeight + gap;

        this.autoSendCheck = CheckboxWidget.builder(Text.literal("Сразу отправлять команду"), this.textRenderer)
                .pos(fx, y)
                .checked(this.autoSendValue)
                .callback((checkbox, checked) -> this.autoSendValue = checked)
                .build();
        this.addDrawableChild(this.autoSendCheck);
        y += 22;

        this.rulesLabelY = y;
        int rulesTop = y + 11;
        int rulesBottom = this.height - MARGIN - 26;
        int rulesHeight = Math.max(40, rulesBottom - rulesTop);
        this.rulesBox = new MultiLineTextBox(this.textRenderer, fx, rulesTop, fw, rulesHeight,
                this.editing.rulesText, "Правила сервера: пункты, сроки наказаний...");
        this.addDrawableChild(this.rulesBox);

        this.saveButton = new FlatButton(fx + fw - 110, this.height - MARGIN - 20, 110, 20, "Сохранить", this::onSave).accent();
        this.addDrawableChild(this.saveButton);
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
        this.setStatus("Создан профиль \"" + created.profileName + "\"", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void onDeleteProfile() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        if (this.editing == null || !manager.deleteProfile(this.editing)) {
            this.setStatus("Нельзя удалить единственный профиль", Colors.RED);
            return;
        }
        ServerProfile active = manager.getActiveProfile();
        this.editing = active == null ? new ServerProfile() : active;
        this.editingOriginalName = this.editing.profileName;
        this.setStatus("Профиль удалён", Colors.TEXT_DIM);
        this.clearAndInit();
    }

    private void onSave() {
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();
        String newName = this.nameField.getText().trim();
        if (newName.isEmpty()) {
            this.setStatus("Укажите название профиля", Colors.RED);
            return;
        }
        ServerProfile existing = manager.findProfile(newName);
        if (existing != null && existing != this.editing) {
            this.setStatus("Профиль \"" + newName + "\" уже существует", Colors.RED);
            return;
        }

        String originalName = this.editingOriginalName;
        this.editing.profileName = newName;
        this.editing.serverAddress = this.serverField.getText().trim();
        this.editing.muteCommand = normalizeCommand(this.muteField.getText());
        this.editing.banCommand = normalizeCommand(this.banField.getText());
        this.editing.rulesText = this.rulesBox.getText();
        this.editingOriginalName = newName;

        manager.saveProfile(originalName, this.editing);
        manager.setActiveProfile(newName);

        FastBanConfig config = manager.getConfig();
        if (config.autoSendCommand != this.autoSendValue) {
            config.autoSendCommand = this.autoSendValue;
            manager.saveConfig();
        }

        this.setStatus("Сохранено", Colors.GREEN);
        this.clearAndInit();
    }

    private static String normalizeCommand(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            return "";
        }
        return value.startsWith("/") ? value : "/" + value;
    }

    private void openApiKeyScreen() {
        this.client.setScreen(new ApiKeyScreen(this));
    }

    private void setStatus(String text, int color) {
        this.status = text == null ? "" : text;
        this.statusColor = color;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        return this.rulesBox != null
                && this.rulesBox.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        context.fill(0, 0, this.width, this.height, Colors.SCREEN_BG);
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
        boolean keySet = config.apiKey != null && !config.apiKey.isBlank();
        int titleWidth = this.textRenderer.getWidth("FastBan");
        int dotX = MARGIN + titleWidth + 10;
        context.fill(dotX, 15, dotX + 6, 21, keySet ? Colors.GREEN : Colors.RED);
        context.drawText(this.textRenderer, keySet ? "Ключ задан" : "Ключ не задан", dotX + 10, 14, Colors.TEXT_DIM, false);

        // подписи
        context.drawText(this.textRenderer, "ПРОФИЛИ", MARGIN + 2, TOP + 2, Colors.TEXT_DISABLED, false);
        context.drawText(this.textRenderer, "Правила сервера", this.rightX, this.rulesLabelY, Colors.TEXT_DIM, false);

        // статус сохранения
        if (!this.status.isEmpty()) {
            String shown = this.textRenderer.trimToWidth(this.status, this.rightWidth - 120);
            context.drawText(this.textRenderer, shown, this.rightX, this.height - MARGIN - 14, this.statusColor, false);
        }
    }
}
