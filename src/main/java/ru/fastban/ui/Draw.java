package ru.fastban.ui;

import net.minecraft.client.gui.DrawContext;

/** Примитивы интерфейса: фон экрана, градиент, панели и рамки. */
public final class Draw {
    private Draw() {
    }

    public static void border(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + 1, color);
        context.fill(x, y + height - 1, x + width, y + height, color);
        context.fill(x, y + 1, x + 1, y + height - 1, color);
        context.fill(x + width - 1, y + 1, x + width, y + height - 1, color);
    }

    /** Фон всего экрана: сплошной цвет или градиент из настроек. */
    public static void screenBackground(DrawContext context, int width, int height) {
        if (Colors.GRADIENT_ENABLED) {
            gradient(context, 0, 0, width, height, Colors.screenGradientStart(), Colors.screenGradientEnd(),
                    Colors.GRADIENT_DIRECTION);
        } else {
            context.fill(0, 0, width, height, Colors.SCREEN_BG);
        }
    }

    /** Заливка поверхности: сплошная или с мягким градиентом к цвету градиента темы. */
    public static void surface(DrawContext context, int x, int y, int width, int height, int color) {
        if (Colors.GRADIENT_ENABLED) {
            gradient(context, x, y, width, height, color, Colors.gradientEnd(color), Colors.GRADIENT_DIRECTION);
        } else {
            context.fill(x, y, x + width, y + height, color);
        }
    }

    /** Градиент из from в to по вертикали или горизонтали (полосами по 2 px, без шейдеров). */
    public static void gradient(DrawContext context, int x, int y, int width, int height,
                                int from, int to, String direction) {
        if (width <= 0 || height <= 0) {
            return;
        }
        if ("horizontal".equalsIgnoreCase(direction)) {
            int step = 2;
            for (int dx = 0; dx < width; dx += step) {
                float t = (dx + step * 0.5f) / (float) width;
                int color = Colors.mix(from, to, t);
                context.fill(x + dx, y, x + Math.min(width, dx + step), y + height, color);
            }
        } else {
            int step = 2;
            for (int dy = 0; dy < height; dy += step) {
                float t = (dy + step * 0.5f) / (float) height;
                int color = Colors.mix(from, to, t);
                context.fill(x, y + dy, x + width, y + Math.min(height, dy + step), color);
            }
        }
    }

    public static void panel(DrawContext context, int x, int y, int width, int height, int background, int border) {
        surface(context, x, y, width, height, background);
        border(context, x, y, width, height, border);
    }
}
