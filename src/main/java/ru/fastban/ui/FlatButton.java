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
            background = 0xFF14171C;
            borderColor = 0xFF232831;
        } else if (this.accent) {
            background = hover ? Colors.ACCENT_BG_HOVER : Colors.ACCENT_BG;
            borderColor = Colors.ACCENT;
        } else if (this.danger) {
            background = hover ? 0xFF3A1C1F : 0xFF1E1416;
            borderColor = hover ? Colors.RED : 0xFF5A2A2E;
        } else {
            background = hover ? 0xFF232A35 : 0xFF191D24;
            borderColor = hover ? Colors.BORDER_LIGHT : Colors.BORDER;
        }

        context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, background);
        Draw.border(context, this.getX(), this.getY(), this.width, this.height, borderColor);

        int textColor;
        if (!this.active) {
            textColor = Colors.TEXT_DISABLED;
        } else if (this.accent) {
            textColor = 0xFFFFFFFF;
        } else if (this.danger) {
            textColor = hover ? 0xFFFF9A9D : 0xFFE58A8D;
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
