package ru.fastban.chat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.OrderedText;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;
import ru.fastban.FastBanClient;
import ru.fastban.config.CheckTrigger;
import ru.fastban.config.FastBanConfig;
import ru.fastban.mixin.ChatHudAccessor;

import java.util.List;

/**
 * Определяет, по какой строке чата кликнул модератор (с учётом scrolledLines,
 * масштаба чата и высоты строки). Проверка запускается одиночным кликом с настроенным
 * сочетанием (по умолчанию Shift + ЛКМ, можно назначить клавишу или кнопку мыши)
 * и/или двойным кликом ЛКМ, если он включён в настройках.
 *
 * Геометрия повторяет ChatHud.render для раскрытого чата (ChatScreen):
 *   baseY   = floor((scaledHeight - 40) / chatScale)
 *   line i  = baseY - i * lineHeight  (i — номер строки снизу, 0 = нижняя видимая)
 *   строка i занимает по Y: [baseY - (i + 1) * lineHeight, baseY - i * lineHeight] * chatScale
 *   видимый индекс в visibleMessages = i + scrolledLines
 */
public final class ChatClickHandler {
    private String lastClickKey = "";
    private long lastClickTime = 0L;

    public void handleClick(Click click) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.inGameHud == null || click == null) {
            return;
        }
        FastBanClient mod = FastBanClient.getInstance();
        if (mod == null || mod.getConfigManager() == null) {
            return;
        }
        FastBanConfig config = mod.getConfigManager().getConfig();
        boolean comboTriggered = isTriggered(client, config, click);
        boolean doubleClickCandidate = (config.checkDoubleClick || CheckTrigger.isDoubleClickCombo(config))
                && click.button() == 0;
        if (!comboTriggered && !doubleClickCandidate) {
            return;
        }
        double mouseX = click.x();
        double mouseY = click.y();

        ChatHud chatHud = client.inGameHud.getChatHud();
        if (!(chatHud instanceof ChatHudAccessor accessor)) {
            return;
        }

        double scale = accessor.invokeGetChatScale();
        int lineHeight = accessor.invokeGetLineHeight();
        if (scale <= 0.0D || lineHeight <= 0) {
            return;
        }

        int scaledHeight = client.getWindow().getScaledHeight();
        int baseY = MathHelper.floor((scaledHeight - 40) / scale);
        int chatWidth = (int) Math.ceil(accessor.invokeGetWidth() / scale);

        double localX = mouseX / scale - 4.0D;
        double localY = mouseY / scale;
        // фон чата тянется от -4 до chatWidth + 8 в локальных координатах
        if (localX < -4.0D || localX > chatWidth + 8.0D) {
            return;
        }

        int lineFromBottom = MathHelper.floor((baseY - localY) / (double) lineHeight);
        if (lineFromBottom < 0) {
            return;
        }
        int visibleLineCount = chatHud.getVisibleLineCount();
        if (lineFromBottom >= visibleLineCount) {
            return;
        }

        int scrolledLines = accessor.getScrolledLines();
        List<ChatHudLine.Visible> visibleMessages = accessor.getVisibleMessages();
        int visibleIndex = lineFromBottom + scrolledLines;
        if (visibleIndex < 0 || visibleIndex >= visibleMessages.size()) {
            return;
        }

        ChatHudLine.Visible clickedVisible = visibleMessages.get(visibleIndex);
        int addedTime = clickedVisible.addedTime();
        String groupText = collectMessageText(visibleMessages, visibleIndex);
        ChatHudLine targetLine = findMessage(accessor.getMessages(), groupText);

        String plainText;
        if (targetLine != null) {
            plainText = ChatParser.stripFormatting(targetLine.content().getString()).trim();
        } else {
            plainText = groupText.trim();
        }
        if (plainText.isEmpty()) {
            return;
        }

        String clickKey = addedTime + "|" + plainText;
        long now = System.currentTimeMillis();
        boolean doubleTriggered = false;
        if (doubleClickCandidate) {
            if (CheckTrigger.doubleClickMatches(this.lastClickKey, this.lastClickTime, clickKey, now,
                    CheckTrigger.DOUBLE_CLICK_MS)) {
                doubleTriggered = true;
                this.lastClickKey = "";
                this.lastClickTime = 0L;
            } else if (!comboTriggered) {
                this.lastClickKey = clickKey;
                this.lastClickTime = now;
            } else {
                this.lastClickKey = "";
                this.lastClickTime = 0L;
            }
        } else {
            this.lastClickKey = "";
            this.lastClickTime = 0L;
        }
        if (comboTriggered) {
            this.lastClickKey = "";
            this.lastClickTime = 0L;
        }
        if (!comboTriggered && !doubleTriggered) {
            return;
        }
        mod.checkMessage(plainText, ChatParser.extractSender(plainText));
    }

    /** Проверяет, что клик сделан с настроенным модификатором и/или зажатой клавишей/кнопкой мыши. */
    private static boolean isTriggered(MinecraftClient client, FastBanConfig config, Click click) {
        String binding = CheckTrigger.normalizeKeyBinding(config.checkKey);
        boolean keyHeld = false;
        boolean boundMouseHeld = false;
        int modifiers = click.modifiers();
        try {
            if (client.getWindow() != null) {
                // Дублируем модификаторы по состоянию клавиш: так сочетание работает надёжно,
                // даже если Click пришёл без флагов модификаторов.
                if ((modifiers & GLFW.GLFW_MOD_SHIFT) == 0
                        && (InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT)
                        || InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_RIGHT_SHIFT))) {
                    modifiers |= GLFW.GLFW_MOD_SHIFT;
                }
                if ((modifiers & GLFW.GLFW_MOD_CONTROL) == 0
                        && (InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_LEFT_CONTROL)
                        || InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_RIGHT_CONTROL))) {
                    modifiers |= GLFW.GLFW_MOD_CONTROL;
                }
                if ((modifiers & GLFW.GLFW_MOD_ALT) == 0
                        && (InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_LEFT_ALT)
                        || InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_RIGHT_ALT))) {
                    modifiers |= GLFW.GLFW_MOD_ALT;
                }
                if (binding.startsWith("key:")) {
                    keyHeld = InputUtil.isKeyPressed(client.getWindow(), CheckTrigger.keyCode(binding));
                } else if (binding.startsWith("mouse:")) {
                    int button = CheckTrigger.mouseButton(binding);
                    boundMouseHeld = GLFW.glfwGetMouseButton(client.getWindow().getHandle(), button) == GLFW.GLFW_PRESS;
                }
            }
        } catch (Throwable ignored) {
            // Если состояние ввода недоступно, остаётся проверка по самому клику/модификатору.
        }
        return CheckTrigger.matches(config, click.button(), modifiers, keyHeld, boundMouseHeld);
    }

    /**
     * Собирает текст всего сообщения по его видимым строкам. Строки одного сообщения
     * лежат подряд в visibleMessages (список новыми вперёд): последняя строка сообщения
     * помечена endOfEntry() == true и имеет наименьший индекс, первая строка — наибольший.
     * Границы важнее addedTime: несколько разных сообщений могут прийти в один тик.
     */
    private static String collectMessageText(List<ChatHudLine.Visible> visibleMessages, int visibleIndex) {
        int end = visibleIndex;
        while (end > 0 && !visibleMessages.get(end).endOfEntry()) {
            end--;
        }
        int start = end;
        while (start + 1 < visibleMessages.size() && !visibleMessages.get(start + 1).endOfEntry()) {
            start++;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = start; i >= end; i--) {
            sb.append(orderedTextToString(visibleMessages.get(i).content()));
        }
        return sb.toString();
    }

    private static ChatHudLine findMessage(List<ChatHudLine> messages, String groupText) {
        String normalizedGroup = normalize(groupText);
        if (normalizedGroup.isEmpty()) {
            return null;
        }
        for (ChatHudLine line : messages) {
            String candidate = normalize(ChatParser.stripFormatting(line.content().getString()));
            if (!candidate.isEmpty() && candidate.equals(normalizedGroup)) {
                return line;
            }
        }
        return null;
    }

    private static String orderedTextToString(OrderedText text) {
        StringBuilder sb = new StringBuilder();
        text.accept((index, style, codePoint) -> {
            sb.appendCodePoint(codePoint);
            return true;
        });
        return sb.toString();
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return ChatParser.removeWhitespace(ChatParser.stripFormatting(text));
    }
}
