package ru.fastban.ui;
import ru.fastban.i18n.Lang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import ru.fastban.FastBanClient;
import ru.fastban.command.CommandPresets;
import ru.fastban.command.CommandTemplate;
import ru.fastban.command.ReasonMode;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.ServerProfile;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Умная настройка команд наказания для любого сервера: отдельная вкладка и шаблон
 * для каждого типа — мут, бан, IP-бан, кик, предупреждение. Внутри: типовые команды,
 * ручное редактирование шаблона, порядок аргументов, срок по умолчанию и режим {reason}.
 */
public final class CommandSetupScreen extends Screen {
    private static final int MARGIN = 14;

    private final Screen parent;
    private final ServerProfile profile;
    private final String originalName;

    private String selectedType = "mute";
    private final Map<String, String> draftTemplates = new HashMap<>();
    private final Map<String, String> draftModes = new HashMap<>();
    private final Map<String, String> draftDurations = new HashMap<>();

    private TextFieldWidget templateField;
    private TextFieldWidget durationField;
    private FlatButton saveButton;
    private FlatButton cancelButton;

    private String status = "";
    private int statusColor = Colors.TEXT_DIM;
    private String previewCacheKey = "";
    private List<OrderedText> previewCache = List.of();
    private String modeCacheKey = "";
    private List<OrderedText> modeCache = List.of();
    private String argsCacheSource = "";
    private List<String> argsCache = List.of();

    public CommandSetupScreen(Screen parent, ServerProfile profile, String originalName) {
        super(Text.literal(Lang.tr("FastBan — умная настройка команд")));
        this.parent = parent;
        this.profile = profile;
        this.originalName = originalName;
        for (String type : CommandTemplate.TYPES) {
            this.draftTemplates.put(type, CommandTemplate.templateForProfile(profile, type));
            this.draftModes.put(type, CommandTemplate.modeForProfile(profile, type).key());
            this.draftDurations.put(type, initialDuration(profile, type));
        }
    }

    private static String initialDuration(ServerProfile profile, String type) {
        String value = switch (CommandTemplate.normalizeType(type)) {
            case "ban" -> profile == null ? "" : profile.defaultBanDuration;
            case "ipban" -> profile == null ? "" : profile.defaultIpBanDuration;
            case "mute" -> profile == null ? "" : profile.defaultMuteDuration;
            default -> "";
        };
        if (value == null || value.isBlank()) {
            value = CommandTemplate.defaultDurationFor(type);
        }
        return value;
    }

    private static boolean hasDuration(String type) {
        String t = CommandTemplate.normalizeType(type);
        return "mute".equals(t) || "ban".equals(t) || "ipban".equals(t);
    }

    private static String tabLabel(String type) {
        return switch (CommandTemplate.normalizeType(type)) {
            case "ban" -> Lang.tr("Бан");
            case "ipban" -> Lang.tr("IP-бан");
            case "kick" -> Lang.tr("Кик");
            case "warn" -> Lang.tr("Варн");
            default -> Lang.tr("Мут");
        };
    }

    private String currentTemplate() {
        return this.draftTemplates.getOrDefault(this.selectedType, "");
    }

    private void setCurrentTemplate(String value) {
        this.draftTemplates.put(this.selectedType, value == null ? "" : value);
    }

    private String currentMode() {
        return this.draftModes.getOrDefault(this.selectedType, "both");
    }

    private void setCurrentMode(String mode) {
        this.draftModes.put(this.selectedType, mode == null ? "both" : mode);
    }

    private String currentDuration() {
        return this.draftDurations.getOrDefault(this.selectedType, "");
    }

    private void setCurrentDuration(String value) {
        this.draftDurations.put(this.selectedType, value == null ? "" : value);
    }

    private void syncFromWidgets() {
        if (this.templateField != null) {
            this.setCurrentTemplate(this.templateField.getText());
        }
        if (this.durationField != null && hasDuration(this.selectedType)) {
            this.setCurrentDuration(this.durationField.getText());
        }
    }

    private void refresh() {
        this.syncFromWidgets();
        this.clearAndInit();
    }

    @Override
    protected void init() {
        int contentX = MARGIN;
        int contentW = Math.max(120, this.width - 2 * MARGIN);
        int bottomY = this.height - MARGIN - 18;

        // ---- Вкладки типов наказаний: Мут | Бан | IP-бан | Кик | Варн ----
        List<String> types = CommandTemplate.TYPES;
        int tabGap = 4;
        int tabW = Math.max(42, (contentW - tabGap * (types.size() - 1)) / types.size());
        for (int i = 0; i < types.size(); i++) {
            String type = types.get(i);
            FlatButton tab = new FlatButton(contentX + i * (tabW + tabGap), 24, tabW, 16,
                    tabLabel(type), () -> this.switchType(type));
            if (type.equals(this.selectedType)) {
                tab.accent();
            }
            this.addDrawableChild(tab);
        }

        // ---- Типовые команды выбранного типа ----
        List<CommandPresets.Preset> presets = CommandPresets.forType(this.selectedType);
        int half = (contentW - 6) / 2;
        for (int i = 0; i < presets.size() && i < 6; i++) {
            CommandPresets.Preset preset = presets.get(i);
            int col = i % 2;
            int row = i / 2;
            int bx = contentX + col * (half + 6);
            int by = 55 + row * 15;
            FlatButton button = new FlatButton(bx, by, half, 14, preset.label(),
                    () -> this.applyPreset(preset.template()));
            this.addDrawableChild(button);
        }

        // ---- Строка шаблона: [шаблон] [срок по умолчанию] [Обновить] ----
        int refreshW = 84;
        boolean withDuration = hasDuration(this.selectedType);
        int durW = withDuration ? Math.max(70, Math.min(120, contentW / 5)) : 0;
        int gaps = withDuration ? 12 : 6;
        int templateW = Math.max(80, contentW - refreshW - gaps - durW);
        int fieldY = 115;

        this.templateField = new TextFieldWidget(this.textRenderer, contentX, fieldY, templateW, 18,
                Text.literal(Lang.tr("Шаблон команды")));
        this.templateField.setMaxLength(300);
        this.templateField.setPlaceholder(Text.literal(CommandTemplate.defaultTemplateFor(this.selectedType)));
        this.templateField.setText(this.currentTemplate());
        this.templateField.setChangedListener(this::setCurrentTemplate);
        this.addDrawableChild(this.templateField);

        if (withDuration) {
            int durX = contentX + templateW + 6;
            this.durationField = new TextFieldWidget(this.textRenderer, durX, fieldY, durW, 18,
                    Text.literal(Lang.tr("Срок по умолчанию")));
            this.durationField.setMaxLength(24);
            this.durationField.setPlaceholder(Text.literal(CommandTemplate.defaultDurationFor(this.selectedType)));
            String shownDuration = this.currentDuration();
            if (shownDuration.equals(CommandTemplate.defaultDurationFor(this.selectedType))) {
                shownDuration = "";
            }
            this.durationField.setText(shownDuration);
            this.durationField.setChangedListener(this::setCurrentDuration);
            this.addDrawableChild(this.durationField);
        } else {
            this.durationField = null;
        }

        int refreshX = contentX + contentW - refreshW;
        FlatButton refreshButton = new FlatButton(refreshX, fieldY, refreshW, 18, Lang.tr("Обновить"), this::refresh);
        this.addDrawableChild(refreshButton);

        // ---- Две колонки: аргументы слева, режим {reason} справа ----
        int leftW = Math.max(120, (contentW - 14) * 55 / 100);
        int rightX = contentX + leftW + 14;
        int rightW = Math.max(90, contentW - leftW - 14);

        List<String> args = CommandTemplate.args(this.currentTemplate());
        int rows = Math.min(args.size(), 6);
        for (int i = 0; i < rows; i++) {
            int rowY = 148 + i * 15;
            int index = i;
            FlatButton up = new FlatButton(contentX + leftW - 38, rowY, 16, 13, "↑",
                    () -> this.moveArgument(index, -1));
            this.addDrawableChild(up);
            FlatButton down = new FlatButton(contentX + leftW - 20, rowY, 16, 13, "↓",
                    () -> this.moveArgument(index, 1));
            this.addDrawableChild(down);
        }

        String[] addLabels = {Lang.tr("+ ник"), Lang.tr("+ срок"), Lang.tr("+ причина"), Lang.tr("+ пункт")};
        String[] addPlaceholders = {
                CommandTemplate.PLACEHOLDER_NICK,
                CommandTemplate.PLACEHOLDER_DURATION,
                CommandTemplate.PLACEHOLDER_REASON,
                CommandTemplate.PLACEHOLDER_RULE
        };
        int addGap = 3;
        int addW = Math.max(30, (leftW - addGap * 3) / 4);
        for (int i = 0; i < 4; i++) {
            String placeholder = addPlaceholders[i];
            int bx = contentX + i * (addW + addGap);
            FlatButton button = new FlatButton(bx, 252, addW, 14, addLabels[i],
                    () -> this.addArgument(placeholder));
            this.addDrawableChild(button);
        }

        ReasonMode[] modes = ReasonMode.values();
        for (int i = 0; i < modes.length; i++) {
            ReasonMode mode = modes[i];
            FlatButton button = new FlatButton(rightX, 148 + i * 17, rightW, 15, mode.label(),
                    () -> this.setReasonMode(mode.key()));
            if (mode.key().equals(this.currentMode())) {
                button.accent();
            }
            this.addDrawableChild(button);
        }

        // ---- Кнопки внизу ----
        this.cancelButton = new FlatButton(contentX + contentW - 80, bottomY, 80, 18, Lang.tr("Отмена"),
                () -> this.client.setScreen(this.parent));
        this.addDrawableChild(this.cancelButton);
        this.saveButton = new FlatButton(contentX + contentW - 80 - 6 - 110, bottomY, 110, 18, Lang.tr("Сохранить"),
                this::onSave).accent();
        this.addDrawableChild(this.saveButton);
    }

    private void switchType(String type) {
        this.syncFromWidgets();
        this.selectedType = CommandTemplate.normalizeType(type);
        this.status = "";
        this.clearAndInit();
    }

    private void applyPreset(String template) {
        this.syncFromWidgets();
        this.setCurrentTemplate(template);
        this.status = Lang.tr("Подставлена типовая команда");
        this.statusColor = Colors.TEXT_DIM;
        this.clearAndInit();
    }

    private void moveArgument(int index, int delta) {
        this.syncFromWidgets();
        this.setCurrentTemplate(CommandTemplate.moveArg(this.currentTemplate(), index, delta));
        this.clearAndInit();
    }

    private void addArgument(String placeholder) {
        this.syncFromWidgets();
        String current = CommandTemplate.normalize(this.currentTemplate(), "");
        if (CommandTemplate.hasPlaceholder(current, placeholder)) {
            this.status = Lang.tr("Такой аргумент уже есть");
            this.statusColor = Colors.TEXT_DIM;
            return;
        }
        String base = CommandTemplate.base(current);
        if (base.isEmpty()) {
            base = CommandTemplate.base(CommandTemplate.defaultTemplateFor(this.selectedType));
        }
        if (base.isEmpty()) {
            base = "/mute";
        }
        this.setCurrentTemplate(CommandTemplate.build(base,
                appendList(CommandTemplate.args(current), placeholder)));
        this.status = "";
        this.clearAndInit();
    }

    private static List<String> appendList(List<String> args, String placeholder) {
        java.util.ArrayList<String> copy = new java.util.ArrayList<>(args);
        copy.add(placeholder);
        return copy;
    }

    private void setReasonMode(String key) {
        this.syncFromWidgets();
        this.setCurrentMode(ReasonMode.fromKey(key).key());
        this.clearAndInit();
    }

    private void onSave() {
        this.syncFromWidgets();
        ConfigManager manager = FastBanClient.getInstance().getConfigManager();

        // Сначала проверяем шаблоны всех типов, чтобы профиль не сохранился наполовину.
        Map<String, String> normalized = new HashMap<>();
        for (String type : CommandTemplate.TYPES) {
            String tpl = CommandTemplate.templateForProfile(this.profile, type);
            String draft = CommandTemplate.normalize(this.draftTemplates.get(type), "");
            if (!draft.isEmpty()) {
                tpl = draft;
            }
            String value = CommandTemplate.normalize(tpl, CommandTemplate.defaultTemplateFor(type));
            if (value.isEmpty() || "/".equals(value)) {
                this.selectedType = type;
                this.status = Lang.tr("Пустой шаблон для «") + tabLabel(type) + "»";
                this.statusColor = Colors.RED;
                this.clearAndInit();
                return;
            }
            if (!CommandTemplate.hasPlaceholder(value, CommandTemplate.PLACEHOLDER_NICK)) {
                this.selectedType = type;
                this.status = Lang.tr("В шаблоне «") + tabLabel(type) + Lang.tr("» нет {nick}");
                this.statusColor = Colors.RED;
                this.clearAndInit();
                return;
            }
            normalized.put(type, value);
        }

        for (String type : CommandTemplate.TYPES) {
            CommandTemplate.setTemplateForProfile(this.profile, type, normalized.get(type));
            CommandTemplate.setModeForProfile(this.profile, type, ReasonMode.fromKey(this.draftModes.get(type)).key());
        }
        this.profile.defaultMuteDuration = cleanDuration(this.draftDurations.get("mute"),
                ServerProfile.DEFAULT_MUTE_DURATION);
        this.profile.defaultBanDuration = cleanDuration(this.draftDurations.get("ban"),
                ServerProfile.DEFAULT_BAN_DURATION);
        this.profile.defaultIpBanDuration = cleanDuration(this.draftDurations.get("ipban"),
                ServerProfile.DEFAULT_IPBAN_DURATION);

        manager.saveProfile(this.originalName, this.profile);
        this.client.setScreen(this.parent);
    }

    private static String cleanDuration(String raw, String fallback) {
        String value = raw == null ? "" : raw.trim().replace(' ', '_');
        return value.isEmpty() ? fallback : value;
    }

    @Override
    public void close() {
        this.client.setScreen(this.parent);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        Draw.screenBackground(context, this.width, this.height);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        // Подложка
        Draw.panel(context, MARGIN - 6, 4, this.width - 2 * MARGIN + 12, this.height - 8,
                Colors.PANEL_BG, Colors.BORDER);
        super.render(context, mouseX, mouseY, deltaTicks);

        int contentX = MARGIN;
        int contentW = Math.max(120, this.width - 2 * MARGIN);

        // Шапка
        context.drawText(this.textRenderer, Lang.tr("Умная настройка команд"), contentX, 10, Colors.TEXT, false);
        String profileName = this.profile == null ? "" : this.profile.profileName;
        String rightTitle = Lang.tr("Профиль: ") + profileName;
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(rightTitle, contentW / 2),
                this.width - MARGIN - this.textRenderer.getWidth(this.textRenderer.trimToWidth(rightTitle, contentW / 2)),
                10, Colors.TEXT_DIM, false);

        context.drawText(this.textRenderer, Lang.tr("Типовые команды — нажми, чтобы подставить:"), contentX, 45,
                Colors.TEXT_DIM, false);

        int refreshW = 84;
        boolean withDuration = hasDuration(this.selectedType);
        int durW = withDuration ? Math.max(70, Math.min(120, contentW / 5)) : 0;
        int gaps = withDuration ? 12 : 6;
        int templateW = Math.max(80, contentW - refreshW - gaps - durW);
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(Lang.tr("Шаблон команды:"), templateW),
                contentX, 105, Colors.TEXT_DIM, false);
        if (withDuration) {
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(Lang.tr("Срок по умолч.:"), durW),
                    contentX + templateW + 6, 105, Colors.TEXT_DIM, false);
        }

        int leftW = Math.max(120, (contentW - 14) * 55 / 100);
        int rightX = contentX + leftW + 14;
        int rightW = Math.max(90, contentW - leftW - 14);

        context.drawText(this.textRenderer, Lang.tr("Порядок аргументов (↑ / ↓ — переместить):"),
                contentX, 138, Colors.TEXT_DIM, false);
        context.drawText(this.textRenderer, Lang.tr("Что подставлять вместо {reason}:"),
                rightX, 138, Colors.TEXT_DIM, false);

        String templateSource = this.currentTemplate();
        if (!templateSource.equals(this.argsCacheSource)) {
            this.argsCacheSource = templateSource;
            this.argsCache = CommandTemplate.args(templateSource);
        }
        List<String> args = this.argsCache;
        for (int i = 0; i < Math.min(args.size(), 6); i++) {
            int rowY = 148 + i * 15;
            String arg = args.get(i);
            String hint = switch (arg.toLowerCase(Locale.ROOT)) {
                case "{nick}", "{player}" -> Lang.tr("ник");
                case "{duration}", "{time}" -> Lang.tr("срок");
                case "{reason}" -> Lang.tr("причина/пункт");
                case "{rule}" -> Lang.tr("пункт правил");
                case "{type}" -> Lang.tr("тип наказания");
                case "{punishment}" -> Lang.tr("название наказания");
                default -> Lang.tr("текст");
            };
            String label = (i + 1) + ". " + arg + "  — " + hint;
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(label, leftW - 44),
                    contentX, rowY + 3, Colors.TEXT, false);
        }
        if (args.isEmpty()) {
            context.drawText(this.textRenderer, Lang.tr("Аргументов нет — добавь кнопками ниже"), contentX, 148 + 3,
                    Colors.TEXT_DISABLED, false);
        }
        String addLabel = args.size() > 6
                ? Lang.tr("Добавить аргумент (показаны первые 6 из ") + args.size() + "):"
                : Lang.tr("Добавить аргумент:");
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(addLabel, leftW),
                contentX, 240, Colors.TEXT_DIM, false);

        ReasonMode mode = ReasonMode.fromKey(this.currentMode());
        String modeKey = mode.key() + "|" + rightW;
        if (!modeKey.equals(this.modeCacheKey)) {
            this.modeCacheKey = modeKey;
            this.modeCache = this.textRenderer.wrapLines(
                    Text.literal(Lang.tr("Сейчас: {reason} → ") + mode.expand("2.1", Lang.tr("Оскорбление игроков"))), rightW);
        }
        List<OrderedText> modeLines = this.modeCache;
        int my = 148 + 4 * 17 + 3;
        for (int i = 0; i < modeLines.size() && i < 2; i++) {
            context.drawText(this.textRenderer, modeLines.get(i), rightX, my + i * 10, Colors.TEXT_DIM, false);
        }

        // Предпросмотр — только если под него реально осталось место над кнопками внизу.
        int bottomY = this.height - MARGIN - 18;
        int maxLines = (bottomY - 4 - 282) / 10;
        if (maxLines >= 1) {
            context.drawText(this.textRenderer, Lang.tr("Предпросмотр команды:"), contentX, 272, Colors.TEXT_DIM, false);
            String tpl = CommandTemplate.normalize(templateSource, "");
            String previewKey = tpl + "|" + mode.key() + "|" + this.selectedType + "|" + contentW;
            if (!previewKey.equals(this.previewCacheKey)) {
                this.previewCacheKey = previewKey;
                String preview = tpl.isEmpty() ? Lang.tr("(пустой шаблон)")
                        : CommandTemplate.preview(tpl, mode, this.selectedType);
                this.previewCache = this.textRenderer.wrapLines(Text.literal(preview), contentW);
            }
            List<OrderedText> previewLines = this.previewCache;
            for (int i = 0; i < previewLines.size() && i < maxLines; i++) {
                context.drawText(this.textRenderer, previewLines.get(i), contentX, 282 + i * 10,
                        tpl.isEmpty() ? Colors.RED : Colors.ACCENT, false);
            }
        }

        if (!this.status.isEmpty()) {
            String shown = this.textRenderer.trimToWidth(this.status, Math.max(60, contentW - 220));
            context.drawText(this.textRenderer, shown, contentX, bottomY + 5, this.statusColor, false);
        }
    }
}
