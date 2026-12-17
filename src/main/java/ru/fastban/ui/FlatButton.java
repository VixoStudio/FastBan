package ru.fastban.ui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

/** Плоская кнопка в стиле FastBan: тёмная заливка, тонкая рамка, без градиентов. */
public final class FlatButton extends ClickableWidget {
    private final Runnable action;
    private boolean accent;
    private boolean danger;

    public FlatButton(int x, int y, int width, int height, String label, Runnable action) {
        super(x, y, width, height, Text.literal(label == null ? "" : label));
        this.action = action;
    }

    public FlatButton accent() {
        this.accent = true;
        return this;
    }

    public FlatButton danger() {
        this.danger = true;
        return this;
    }

    public void setLabel(String label) {
        this.setMessage(Text.literal(label == null ? "" : label));
    }

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        boolean hover = this.isHovered() && this.active;
        int background;
        int borderColor;
        if (!this.active) {
            background = Colors.opaque(Colors.PANEL_BG);
            borderColor = Colors.BORDER;
        } else if (this.accent) {
            background = hover ? Colors.ACCENT_BG_HOVER : Colors.ACCENT_BG;
            borderColor = Colors.ACCENT;
        } else if (this.danger) {
            background = Colors.mix(Colors.opaque(Colors.PANEL_BG), Colors.RED, hover ? 0.28f : 0.14f);
            borderColor = hover ? Colors.RED : Colors.mix(Colors.BORDER, Colors.RED, 0.45f);
        } else {
            background = Colors.mix(Colors.opaque(Colors.PANEL_BG), Colors.TEXT, hover ? 0.10f : 0.04f);
            borderColor = hover ? Colors.BORDER_LIGHT : Colors.BORDER;
        }

        Draw.surface(context, this.getX(), this.getY(), this.width, this.height, background);
        Draw.border(context, this.getX(), this.getY(), this.width, this.height, borderColor);

        int textColor;
        if (!this.active) {
            textColor = Colors.TEXT_DISABLED;
        } else if (this.accent) {
            textColor = 0xFFFFFFFF;
        } else if (this.danger) {
            textColor = Colors.mix(Colors.RED, Colors.TEXT, hover ? 0.45f : 0.25f);
        } else {
            textColor = Colors.TEXT;
        }

        var textRenderer = MinecraftClient.getInstance().textRenderer;
        Text label = this.getMessage();
        String shown = textRenderer.trimToWidth(label.getString(), Math.max(4, this.width - 8));
        int textWidth = textRenderer.getWidth(shown);
        int tx = this.getX() + (this.width - textWidth) / 2;
        int ty = this.getY() + (this.height - 8) / 2;
        context.drawText(textRenderer, shown, tx, ty, textColor, false);
    }

    @Override
    public void onClick(Click click, boolean doubled) {
        if (this.active) {
            this.action.run();
        }
    }

    @Override
    protected void appendClickableNarrations(NarrationMessageBuilder builder) {
    }
}
