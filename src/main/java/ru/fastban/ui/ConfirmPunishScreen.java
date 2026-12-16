package ru.fastban.ui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import ru.fastban.FastBanClient;
import ru.fastban.chat.PendingPunishment;
import ru.fastban.command.CommandTemplate;

import java.util.List;

/**
 * Окно явного подтверждения наказания. Команда отправляется на сервер
 * только после нажатия кнопки «Подтвердить и выдать».
 */
public final class ConfirmPunishScreen extends Screen {
    private final Screen parent;
    private final PendingPunishment pending;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private FlatButton confirmButton;
    private FlatButton cancelButton;

    public ConfirmPunishScreen(Screen parent, PendingPunishment pending) {
        super(Text.literal("FastBan — подтверждение наказания"));
        this.parent = parent;
        this.pending = pending;
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(440, this.width - 28);
        this.panelHeight = Math.min(240, this.height - 24);
        this.panelX = (this.width - this.panelWidth) / 2;
        this.panelY = (this.height - this.panelHeight) / 2;

        int bottom = this.panelY + this.panelHeight - 26;
        int cancelW = 86;
        int confirmW = 164;
        this.cancelButton = new FlatButton(this.panelX + this.panelWidth - 12 - cancelW, bottom, cancelW, 18,
                "Отмена", this::onCancel);
        this.addDrawableChild(this.cancelButton);
        this.confirmButton = new FlatButton(this.panelX + this.panelWidth - 12 - cancelW - 6 - confirmW, bottom,
                confirmW, 18, "Подтвердить и выдать", this::onConfirm).accent();
        this.addDrawableChild(this.confirmButton);
    }

    private void onConfirm() {
        FastBanClient mod = FastBanClient.getInstance();
        if (mod != null) {
            mod.executePunishmentCommand(this.pending.command());
        }
        this.client.setScreen(null);
    }

    private void onCancel() {
        this.client.setScreen(this.parent);
    }

    @Override
    public void close() {
        this.client.setScreen(this.parent);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        context.fill(0, 0, this.width, this.height, Colors.SCREEN_BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        Draw.panel(context, this.panelX, this.panelY, this.panelWidth, this.panelHeight, Colors.PANEL_BG, Colors.BORDER);
        super.render(context, mouseX, mouseY, deltaTicks);

        int x = this.panelX + 12;
        int contentWidth = this.panelWidth - 24;
        int y = this.panelY + 10;
        int buttonsTop = this.panelY + this.panelHeight - 26;
        int warningY = buttonsTop - 12;
        boolean showWarning = warningY > this.panelY + 16;
        // Текст не должен заезжать на предупреждение и кнопки внизу: режем по этой границе.
        int maxBottom = showWarning ? warningY - 2 : buttonsTop - 4;

        context.drawText(this.textRenderer, "Подтверждение наказания", x, y, Colors.TEXT, false);
        y += 13;
        String profile = this.pending.profileName().isBlank() ? "без названия" : this.pending.profileName();
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth("Профиль: " + profile, contentWidth),
                x, y, Colors.TEXT_DIM, false);
        y += 14;

        y = this.drawWrapped(context, "Нарушитель: " + this.pending.nick(), x, y, contentWidth, Colors.TEXT, 1, maxBottom);
        y = this.drawWrapped(context, "Правило: " + (this.pending.rule().isBlank() ? "-" : this.pending.rule()),
                x, y, contentWidth, Colors.TEXT, 1, maxBottom);
        String typeRu = CommandTemplate.labelRu(this.pending.type());
        String duration = this.pending.duration();
        String punishmentLine = "Наказание: " + typeRu
                + (duration == null || duration.isBlank() ? "" : " на " + duration);
        y = this.drawWrapped(context, punishmentLine,
                x, y, contentWidth, Colors.YELLOW, 1, maxBottom);
        y = this.drawWrapped(context, "Причина: " + this.pending.reason(), x, y, contentWidth, Colors.TEXT_DIM, 2, maxBottom);
        if (this.pending.explain() != null && !this.pending.explain().isBlank()) {
            y = this.drawWrapped(context, "Пояснение: " + this.pending.explain(),
                    x, y, contentWidth, Colors.TEXT_DIM, 3, maxBottom);
        }
        if (!this.pending.triggers().isEmpty()) {
            y = this.drawWrapped(context, "Триггеры: " + String.join(", ", this.pending.triggers()),
                    x, y, contentWidth, Colors.TEXT_DIM, 2, maxBottom);
        }
        y = this.drawWrapped(context, "Команда:", x, y + 2, contentWidth, Colors.TEXT_DIM, 1, maxBottom);
        y = this.drawWrapped(context, this.pending.command(), x, y, contentWidth, Colors.ACCENT, 3, maxBottom);

        if (showWarning) {
            String warning = "Команда уйдёт на сервер только после нажатия «Подтвердить и выдать».";
            String shown = this.textRenderer.trimToWidth(warning, contentWidth);
            context.drawText(this.textRenderer, shown, x, warningY, Colors.RED, false);
        }
    }

    private int drawWrapped(DrawContext context, String text, int x, int y, int width, int color,
                            int maxLines, int maxBottomExclusive) {
        List<OrderedText> lines = this.textRenderer.wrapLines(Text.literal(text == null ? "" : text), width);
        int drawn = 0;
        for (OrderedText line : lines) {
            if (drawn >= maxLines || y + 9 > maxBottomExclusive) {
                break;
            }
            context.drawText(this.textRenderer, line, x, y, color, false);
            y += 10;
            drawn++;
        }
        return y;
    }
}
