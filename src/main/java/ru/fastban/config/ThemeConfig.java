package ru.fastban.config;

import java.util.Locale;

/**
 * Глобальная тема интерфейса FastBan: цвета всех элементов и градиент.
 * Цвета хранятся строками #RRGGBB, чтобы их было удобно читать и править в config.json.
 */
public final class ThemeConfig {
    public static final String DEFAULT_SCREEN_BG = "#0B0D11";
    public static final String DEFAULT_PANEL_BG = "#171A20";
    public static final String DEFAULT_PANEL_ALT = "#12161C";
    public static final String DEFAULT_INPUT_BG = "#0E1116";
    public static final String DEFAULT_BORDER = "#2A303B";
    public static final String DEFAULT_ACCENT = "#4C8DFF";
    public static final String DEFAULT_TEXT = "#E6E8EC";
    public static final String DEFAULT_TEXT_DIM = "#98A2AF";
    public static final String DEFAULT_SUCCESS = "#4CC38A";
    public static final String DEFAULT_DANGER = "#E5484D";
    public static final String DEFAULT_WARNING = "#E5B454";
    public static final String DEFAULT_GRADIENT_FROM = "#1A2232";
    public static final String DEFAULT_GRADIENT_TO = "#0A0C11";
    public static final boolean DEFAULT_GRADIENT_ENABLED = true;
    public static final String DEFAULT_GRADIENT_DIRECTION = "vertical";

    public String screenBg = DEFAULT_SCREEN_BG;
    public String panelBg = DEFAULT_PANEL_BG;
    public String panelAlt = DEFAULT_PANEL_ALT;
    public String inputBg = DEFAULT_INPUT_BG;
    public String border = DEFAULT_BORDER;
    public String accent = DEFAULT_ACCENT;
    public String text = DEFAULT_TEXT;
    public String textDim = DEFAULT_TEXT_DIM;
    public String success = DEFAULT_SUCCESS;
    public String danger = DEFAULT_DANGER;
    public String warning = DEFAULT_WARNING;
    public boolean gradientEnabled = DEFAULT_GRADIENT_ENABLED;
    public String gradientFrom = DEFAULT_GRADIENT_FROM;
    public String gradientTo = DEFAULT_GRADIENT_TO;
    /** vertical — сверху вниз, horizontal — слева направо. */
    public String gradientDirection = DEFAULT_GRADIENT_DIRECTION;

    /** Приводит все поля к валидному виду; возвращает true, если что-то исправлено. */
    public boolean normalize() {
        boolean changed = false;
        String v;
        v = normalizeHex(this.screenBg, DEFAULT_SCREEN_BG); changed |= !v.equals(this.screenBg); this.screenBg = v;
        v = normalizeHex(this.panelBg, DEFAULT_PANEL_BG); changed |= !v.equals(this.panelBg); this.panelBg = v;
        v = normalizeHex(this.panelAlt, DEFAULT_PANEL_ALT); changed |= !v.equals(this.panelAlt); this.panelAlt = v;
        v = normalizeHex(this.inputBg, DEFAULT_INPUT_BG); changed |= !v.equals(this.inputBg); this.inputBg = v;
        v = normalizeHex(this.border, DEFAULT_BORDER); changed |= !v.equals(this.border); this.border = v;
        v = normalizeHex(this.accent, DEFAULT_ACCENT); changed |= !v.equals(this.accent); this.accent = v;
        v = normalizeHex(this.text, DEFAULT_TEXT); changed |= !v.equals(this.text); this.text = v;
        v = normalizeHex(this.textDim, DEFAULT_TEXT_DIM); changed |= !v.equals(this.textDim); this.textDim = v;
        v = normalizeHex(this.success, DEFAULT_SUCCESS); changed |= !v.equals(this.success); this.success = v;
        v = normalizeHex(this.danger, DEFAULT_DANGER); changed |= !v.equals(this.danger); this.danger = v;
        v = normalizeHex(this.warning, DEFAULT_WARNING); changed |= !v.equals(this.warning); this.warning = v;
        v = normalizeHex(this.gradientFrom, DEFAULT_GRADIENT_FROM); changed |= !v.equals(this.gradientFrom); this.gradientFrom = v;
        v = normalizeHex(this.gradientTo, DEFAULT_GRADIENT_TO); changed |= !v.equals(this.gradientTo); this.gradientTo = v;
        String dir = this.gradientDirection == null ? "" : this.gradientDirection.trim().toLowerCase(Locale.ROOT);
        if (!"horizontal".equals(dir)) {
            dir = "vertical";
        }
        changed |= !dir.equals(this.gradientDirection);
        this.gradientDirection = dir;
        return changed;
    }

    public void reset() {
        this.screenBg = DEFAULT_SCREEN_BG;
        this.panelBg = DEFAULT_PANEL_BG;
        this.panelAlt = DEFAULT_PANEL_ALT;
        this.inputBg = DEFAULT_INPUT_BG;
        this.border = DEFAULT_BORDER;
        this.accent = DEFAULT_ACCENT;
        this.text = DEFAULT_TEXT;
        this.textDim = DEFAULT_TEXT_DIM;
        this.success = DEFAULT_SUCCESS;
        this.danger = DEFAULT_DANGER;
        this.warning = DEFAULT_WARNING;
        this.gradientEnabled = DEFAULT_GRADIENT_ENABLED;
        this.gradientFrom = DEFAULT_GRADIENT_FROM;
        this.gradientTo = DEFAULT_GRADIENT_TO;
        this.gradientDirection = DEFAULT_GRADIENT_DIRECTION;
    }

    /** Применяет готовый пресет по ключу: standard, ocean, sunset, forest. */
    public void applyPreset(String key) {
        String preset = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        this.reset();
        switch (preset) {
            case "ocean" -> {
                this.screenBg = "#071421";
                this.panelBg = "#0D2135";
                this.panelAlt = "#0A1A2A";
                this.inputBg = "#06101B";
                this.border = "#1E4566";
                this.accent = "#32B5FF";
                this.text = "#E6F2FF";
                this.textDim = "#8FB3D1";
                this.success = "#3DDC97";
                this.danger = "#FF5C77";
                this.warning = "#FFD166";
                this.gradientFrom = "#123A5C";
                this.gradientTo = "#06111D";
            }
            case "sunset" -> {
                this.screenBg = "#1A0F18";
                this.panelBg = "#241725";
                this.panelAlt = "#1C1220";
                this.inputBg = "#120B12";
                this.border = "#4A2E45";
                this.accent = "#FF7A59";
                this.text = "#FFEFF1";
                this.textDim = "#C6A3B0";
                this.success = "#6FCF97";
                this.danger = "#FF4D6D";
                this.warning = "#FFC857";
                this.gradientFrom = "#4A2145";
                this.gradientTo = "#120A14";
            }
            case "forest" -> {
                this.screenBg = "#08120D";
                this.panelBg = "#102018";
                this.panelAlt = "#0C1912";
                this.inputBg = "#07100A";
                this.border = "#274A37";
                this.accent = "#3DD68C";
                this.text = "#EAF7EF";
                this.textDim = "#97B8A6";
                this.success = "#57D99A";
                this.danger = "#E5646C";
                this.warning = "#E8C15A";
                this.gradientFrom = "#1B3B2B";
                this.gradientTo = "#060D09";
            }
            default -> {
                // standard уже выставлен через reset()
            }
        }
    }

    /** Валидный цвет #RRGGBB в верхнем регистре или fallback. */
    public static String normalizeHex(String value, String fallback) {
        String raw = value == null ? "" : value.trim();
        if (raw.startsWith("#")) {
            raw = raw.substring(1);
        }
        if (raw.length() == 3) {
            raw = "" + raw.charAt(0) + raw.charAt(0) + raw.charAt(1) + raw.charAt(1) + raw.charAt(2) + raw.charAt(2);
        }
        if (raw.length() != 6) {
            return fallback;
        }
        for (int i = 0; i < 6; i++) {
            char c = raw.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return fallback;
            }
        }
        return "#" + raw.toUpperCase(Locale.ROOT);
    }

    public static boolean isValidHex(String value) {
        if (value == null) {
            return false;
        }
        String raw = value.trim();
        if (raw.startsWith("#")) {
            raw = raw.substring(1);
        }
        if (raw.length() != 6) {
            return false;
        }
        for (int i = 0; i < 6; i++) {
            char c = raw.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    /** #RRGGBB -> 0xRRGGBB без альфы. */
    public static int rgb(String hex) {
        String valid = normalizeHex(hex, "#000000");
        return Integer.parseInt(valid.substring(1), 16) & 0xFFFFFF;
    }

    public static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }
}
