package ru.fastban.ui;

import ru.fastban.config.ThemeConfig;

/**
 * Единая палитра FastBan. Значения обновляются из {@link ThemeConfig} через {@link #apply(ThemeConfig)},
 * поэтому смена цвета или градиента в настройках сразу отражается на всех экранах.
 */
public final class Colors {
    // Значения по умолчанию совпадают с тёмной темой ThemeConfig.
    public static int SCREEN_BG = 0xC80B0D11;
    public static int PANEL_BG = 0xD0171A20;
    public static int PANEL_BG_ALT = 0xB012161C;
    public static int INPUT_BG = 0xFF0E1116;
    public static int BORDER = 0xFF2A303B;
    public static int BORDER_LIGHT = 0xFF3B4452;
    public static int TEXT = 0xFFE6E8EC;
    public static int TEXT_DIM = 0xFF98A2AF;
    public static int TEXT_DISABLED = 0xFF5C6470;
    public static int ACCENT = 0xFF4C8DFF;
    public static int ACCENT_BG = 0xFF1F3557;
    public static int ACCENT_BG_HOVER = 0xFF2A4A7A;
    public static int GREEN = 0xFF4CC38A;
    public static int RED = 0xFFE5484D;
    public static int YELLOW = 0xFFE5B454;

    public static boolean GRADIENT_ENABLED = true;
    /** Цвета градиента без альфы (0xRRGGBB). */
    public static int GRADIENT_FROM = 0x1A2232;
    public static int GRADIENT_TO = 0x0A0C11;
    public static String GRADIENT_DIRECTION = "vertical";

    private Colors() {
    }

    /** Применяет тему из конфига. Вызывается при старте и при каждом изменении в настройках. */
    public static void apply(ThemeConfig theme) {
        if (theme == null) {
            theme = new ThemeConfig();
            theme.normalize();
        }
        int screen = ThemeConfig.rgb(theme.screenBg);
        int panel = ThemeConfig.rgb(theme.panelBg);
        int panelAlt = ThemeConfig.rgb(theme.panelAlt);
        int input = ThemeConfig.rgb(theme.inputBg);
        int border = ThemeConfig.rgb(theme.border);
        int accent = ThemeConfig.rgb(theme.accent);
        int text = ThemeConfig.rgb(theme.text);
        int textDim = ThemeConfig.rgb(theme.textDim);
        int success = ThemeConfig.rgb(theme.success);
        int danger = ThemeConfig.rgb(theme.danger);
        int warning = ThemeConfig.rgb(theme.warning);

        SCREEN_BG = (0xC8 << 24) | screen;
        PANEL_BG = (0xD0 << 24) | panel;
        PANEL_BG_ALT = (0xB0 << 24) | panelAlt;
        INPUT_BG = 0xFF000000 | input;
        BORDER = 0xFF000000 | border;
        BORDER_LIGHT = 0xFF000000 | brightenRgb(border, 0.20f);
        TEXT = 0xFF000000 | text;
        TEXT_DIM = 0xFF000000 | textDim;
        TEXT_DISABLED = 0xFF000000 | blendRgb(textDim, screen, 0.42f);
        ACCENT = 0xFF000000 | accent;
        ACCENT_BG = 0xFF000000 | blendRgb(panel, accent, 0.22f);
        ACCENT_BG_HOVER = 0xFF000000 | blendRgb(panel, accent, 0.36f);
        GREEN = 0xFF000000 | success;
        RED = 0xFF000000 | danger;
        YELLOW = 0xFF000000 | warning;

        GRADIENT_ENABLED = theme.gradientEnabled;
        GRADIENT_FROM = ThemeConfig.rgb(theme.gradientFrom);
        GRADIENT_TO = ThemeConfig.rgb(theme.gradientTo);
        GRADIENT_DIRECTION = "horizontal".equalsIgnoreCase(theme.gradientDirection) ? "horizontal" : "vertical";
    }

    /** Цвет для конца градиента поверхности: базовая заливка плавно уходит к цвету градиента. */
    public static int gradientEnd(int base) {
        int alpha = alphaOf(base);
        int mixed = blendRgb(base & 0xFFFFFF, GRADIENT_TO & 0xFFFFFF, 0.45f);
        return (alpha << 24) | mixed;
    }

    /** Верх/лево экрана в режиме градиента (непрозрачный, с лёгким затемнением). */
    public static int screenGradientStart() {
        return 0xFF000000 | blendRgb(SCREEN_BG & 0xFFFFFF, GRADIENT_FROM & 0xFFFFFF, 0.85f);
    }

    public static int screenGradientEnd() {
        return 0xFF000000 | blendRgb(SCREEN_BG & 0xFFFFFF, GRADIENT_TO & 0xFFFFFF, 0.85f);
    }

    public static int alphaOf(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    public static int opaque(int argb) {
        return 0xFF000000 | (argb & 0xFFFFFF);
    }

    public static int blendRgb(int fromRgb, int toRgb, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int r = (int) (((fromRgb >> 16) & 0xFF) + (((toRgb >> 16) & 0xFF) - ((fromRgb >> 16) & 0xFF)) * k);
        int g = (int) (((fromRgb >> 8) & 0xFF) + (((toRgb >> 8) & 0xFF) - ((fromRgb >> 8) & 0xFF)) * k);
        int b = (int) ((fromRgb & 0xFF) + ((toRgb & 0xFF) - (fromRgb & 0xFF)) * k);
        return (r << 16) | (g << 8) | b;
    }

    public static int brightenRgb(int rgb, float amount) {
        return blendRgb(rgb, 0xFFFFFF, amount);
    }

    /** Смешивает два ARGB-цвета (альфа тоже интерполируется). */
    public static int mix(int from, int to, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int a = (int) (alphaOf(from) + (alphaOf(to) - alphaOf(from)) * k);
        int mixed = blendRgb(from & 0xFFFFFF, to & 0xFFFFFF, k);
        return ((a & 0xFF) << 24) | mixed;
    }
}
