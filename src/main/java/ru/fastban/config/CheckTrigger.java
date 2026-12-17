package ru.fastban.config;

import org.lwjgl.glfw.GLFW;
import ru.fastban.i18n.Lang;

import java.util.Locale;

/**
 * Настраиваемый триггер проверки сообщения в чате.
 * В конфиге: checkModifier = shift|ctrl|alt|none и checkKey = "" | "key:&lt;GLFW-код&gt;" | "mouse:&lt;кнопка&gt;".
 * Инвариант: всегда задан хотя бы модификатор или клавиша/кнопка мыши, поэтому проверка не может
 * остаться без привязки.
 */
public final class CheckTrigger {
    public static final String MOD_SHIFT = "shift";
    public static final String MOD_CTRL = "ctrl";
    public static final String MOD_ALT = "alt";
    public static final String MOD_NONE = "none";
    public static final int MAX_MOUSE_BUTTON = 7;
    public static final long DOUBLE_CLICK_MS = 450L;

    private CheckTrigger() {
    }

    public static String normalizeModifier(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case MOD_CTRL, "control", "ctrl+shift" -> MOD_CTRL;
            case MOD_ALT, "option" -> MOD_ALT;
            case MOD_NONE, "off", "нет", "без" -> MOD_NONE;
            default -> MOD_SHIFT;
        };
    }

    public static String nextModifier(String current) {
        return switch (normalizeModifier(current)) {
            case MOD_SHIFT -> MOD_CTRL;
            case MOD_CTRL -> MOD_ALT;
            case MOD_ALT -> MOD_NONE;
            default -> MOD_SHIFT;
        };
    }

    public static String modifierLabel(String modifier) {
        return switch (normalizeModifier(modifier)) {
            case MOD_CTRL -> "Ctrl";
            case MOD_ALT -> "Alt";
            case MOD_NONE -> Lang.tr("Нет");
            default -> "Shift";
        };
    }

    /** Подходит ли модификатор клика под настройку. */
    public static boolean modifierMatches(String modifier, int clickModifiers) {
        return switch (normalizeModifier(modifier)) {
            case MOD_CTRL -> (clickModifiers & GLFW.GLFW_MOD_CONTROL) != 0;
            case MOD_ALT -> (clickModifiers & GLFW.GLFW_MOD_ALT) != 0;
            case MOD_NONE -> true;
            default -> (clickModifiers & GLFW.GLFW_MOD_SHIFT) != 0;
        };
    }

    /** Проверяет и нормализует привязку: "" | "key:N" | "mouse:N". */
    public static String normalizeKeyBinding(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("key:")) {
            try {
                int code = Integer.parseInt(value.substring(4).trim());
                return code >= 0 && code <= 1000 ? "key:" + code : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        if (value.startsWith("mouse:")) {
            try {
                int button = Integer.parseInt(value.substring(6).trim());
                return button >= 0 && button <= MAX_MOUSE_BUTTON ? "mouse:" + button : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        return "";
    }

    public static boolean isKeyBinding(String binding) {
        return normalizeKeyBinding(binding).startsWith("key:");
    }

    public static boolean isMouseBinding(String binding) {
        return normalizeKeyBinding(binding).startsWith("mouse:");
    }

    public static int keyCode(String binding) {
        String value = normalizeKeyBinding(binding);
        return value.startsWith("key:") ? Integer.parseInt(value.substring(4)) : -1;
    }

    public static int mouseButton(String binding) {
        String value = normalizeKeyBinding(binding);
        return value.startsWith("mouse:") ? Integer.parseInt(value.substring(6)) : -1;
    }

    public static String mouseButtonName(int button) {
        return switch (button) {
            case 0 -> Lang.tr("ЛКМ");
            case 1 -> Lang.tr("ПКМ");
            case 2 -> Lang.tr("СКМ");
            default -> Lang.tr("Мышь ") + (button + 1);
        };
    }

    public static String keyName(int code) {
        if (code >= GLFW.GLFW_KEY_A && code <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) ('A' + (code - GLFW.GLFW_KEY_A)));
        }
        if (code >= GLFW.GLFW_KEY_0 && code <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) ('0' + (code - GLFW.GLFW_KEY_0)));
        }
        if (code >= GLFW.GLFW_KEY_F1 && code <= GLFW.GLFW_KEY_F25) {
            return "F" + (code - GLFW.GLFW_KEY_F1 + 1);
        }
        if (code >= GLFW.GLFW_KEY_KP_0 && code <= GLFW.GLFW_KEY_KP_9) {
            return "Num" + (code - GLFW.GLFW_KEY_KP_0);
        }
        return switch (code) {
            case GLFW.GLFW_KEY_SPACE -> Lang.tr("Пробел");
            case GLFW.GLFW_KEY_TAB -> "Tab";
            case GLFW.GLFW_KEY_ENTER -> "Enter";
            case GLFW.GLFW_KEY_BACKSPACE -> "Backspace";
            case GLFW.GLFW_KEY_INSERT -> "Insert";
            case GLFW.GLFW_KEY_DELETE -> "Delete";
            case GLFW.GLFW_KEY_HOME -> "Home";
            case GLFW.GLFW_KEY_END -> "End";
            case GLFW.GLFW_KEY_PAGE_UP -> "PageUp";
            case GLFW.GLFW_KEY_PAGE_DOWN -> "PageDown";
            case GLFW.GLFW_KEY_LEFT -> "←";
            case GLFW.GLFW_KEY_RIGHT -> "→";
            case GLFW.GLFW_KEY_UP -> "↑";
            case GLFW.GLFW_KEY_DOWN -> "↓";
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> "Shift";
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> "Ctrl";
            case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> "Alt";
            case GLFW.GLFW_KEY_CAPS_LOCK -> "CapsLock";
            case GLFW.GLFW_KEY_MINUS -> "-";
            case GLFW.GLFW_KEY_EQUAL -> "=";
            case GLFW.GLFW_KEY_LEFT_BRACKET -> "[";
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> "]";
            case GLFW.GLFW_KEY_BACKSLASH -> "\\";
            case GLFW.GLFW_KEY_SEMICOLON -> ";";
            case GLFW.GLFW_KEY_APOSTROPHE -> "'";
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> "`";
            case GLFW.GLFW_KEY_COMMA -> ",";
            case GLFW.GLFW_KEY_PERIOD -> ".";
            case GLFW.GLFW_KEY_SLASH -> "/";
            default -> Lang.tr("Клавиша ") + code;
        };
    }

    /** Короткая подпись привязки для кнопки настроек: «Не задано», «D» или «Мышь 4». */
    public static String bindingLabel(String binding) {
        String value = normalizeKeyBinding(binding);
        if (value.isEmpty()) {
            return Lang.tr("Не задано");
        }
        if (value.startsWith("key:")) {
            return keyName(keyCode(value));
        }
        return mouseButtonName(mouseButton(value));
    }

    /** Комбинация «клик + клик»: модификатор «Нет» без клавиши (или с привязкой ЛКМ) = дабл-клик. */
    public static boolean isDoubleClickCombo(FastBanConfig config) {
        if (config == null) {
            return false;
        }
        String modifier = normalizeModifier(config.checkModifier);
        String binding = normalizeKeyBinding(config.checkKey);
        return MOD_NONE.equals(modifier) && (binding.isEmpty() || "mouse:0".equals(binding));
    }

    /** Полное описание триггера: «Shift + ЛКМ», «D + ЛКМ», «Дабл-клик (клик + клик)». */
    public static String describe(FastBanConfig config) {
        String modifier = normalizeModifier(config == null ? MOD_SHIFT : config.checkModifier);
        String binding = normalizeKeyBinding(config == null ? "" : config.checkKey);
        if (MOD_NONE.equals(modifier) && (binding.isEmpty() || "mouse:0".equals(binding))) {
            return config != null && config.checkDoubleClick ? Lang.tr("Дабл-клик (клик + клик)") : Lang.tr("ЛКМ");
        }
        String action;
        if (binding.startsWith("key:")) {
            action = keyName(keyCode(binding)) + " + " + Lang.tr("ЛКМ");
        } else if (binding.startsWith("mouse:")) {
            action = mouseButtonName(mouseButton(binding));
        } else {
            action = Lang.tr("ЛКМ");
        }
        if (!MOD_NONE.equals(modifier)) {
            return modifierLabel(modifier) + " + " + action;
        }
        return action;
    }

    /**
     * Чистая проверка срабатывания (удобна для тестов):
     * clickButton — кнопка мыши клика, clickModifiers — GLFW-флаги, keyHeld — зажата ли назначенная
     * клавиша, boundMouseHeld — зажата ли назначенная кнопка мыши.
     */
    public static boolean matches(FastBanConfig config, int clickButton, int clickModifiers,
                                  boolean keyHeld, boolean boundMouseHeld) {
        String modifier = normalizeModifier(config == null ? MOD_SHIFT : config.checkModifier);
        String binding = normalizeKeyBinding(config == null ? "" : config.checkKey);
        if (MOD_NONE.equals(modifier) && (binding.isEmpty() || "mouse:0".equals(binding))) {
            return false; // это режим «клик + клик» — его ловит обработчик двойного клика
        }
        if (!modifierMatches(modifier, clickModifiers)) {
            return false;
        }
        if (binding.isEmpty()) {
            return clickButton == 0;
        }
        if (binding.startsWith("mouse:")) {
            int button = mouseButton(binding);
            return clickButton == button || boundMouseHeld;
        }
        if (binding.startsWith("key:")) {
            return keyHeld && (clickButton == 0 || boundMouseHeld);
        }
        return clickButton == 0;
    }

    /** Проверяет, что два клика по одному сообщению уложились в окно двойного клика. */
    public static boolean doubleClickMatches(String lastKey, long lastTime, String key, long now, long windowMs) {
        return lastKey != null && !lastKey.isEmpty() && lastKey.equals(key)
                && lastTime > 0L && now >= lastTime && now - lastTime <= windowMs;
    }

    /**
     * Не даёт оставить триггер без привязки: если модификатор «none» и нет клавиши/кнопки,
     * возвращает Shift. Меняет поля config и сообщает, было ли изменение.
     */
    public static boolean enforceInvariant(FastBanConfig config) {
        if (config == null) {
            return false;
        }
        boolean changed = false;
        String modifier = normalizeModifier(config.checkModifier);
        String binding = normalizeKeyBinding(config.checkKey);
        if (!modifier.equals(config.checkModifier)) {
            config.checkModifier = modifier;
            changed = true;
        }
        if (!binding.equals(config.checkKey)) {
            config.checkKey = binding;
            changed = true;
        }
        if (MOD_NONE.equals(config.checkModifier) && (config.checkKey.isEmpty() || "mouse:0".equals(config.checkKey))) {
            if (config.checkDoubleClick) {
                return changed; // клик + клик = дабл-клик, привязка есть
            }
            config.checkModifier = MOD_SHIFT;
            changed = true;
        }
        return changed;
    }
}
