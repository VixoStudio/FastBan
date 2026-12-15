package ru.fastban.ui;

import net.minecraft.client.gui.DrawContext;

/** Простые примитивы отрисовки: тонкие рамки и панели. */
public final class Draw {
    private Draw() {
    }

    public static void border(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        context.fill(x, y + 1, x + 1, y + height - 1, color);
        context.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
    }

    public static void panel(DrawContext context, int x, int y, int width, int height, int background, int border) {
        context.fill(x, y, x + width, y + height, background);
        border(context, x, y, width, height, border);
    }
}
