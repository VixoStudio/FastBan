package ru.fastban.chat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.text.OrderedText;
import net.minecraft.util.math.MathHelper;
import ru.fastban.FastBanClient;
import ru.fastban.mixin.ChatHudAccessor;

import java.util.List;

/**
 * Определяет, по какой строке чата кликнул модератор (с учётом scrolledLines,
 * масштаба чата и высоты строки), и ловит двойной клик ЛКМ в течение 500 мс
 * по одному и тому же сообщению.
 *
 * Геометрия повторяет ChatHud.render для раскрытого чата (ChatScreen):
 *   baseY   = floor((scaledHeight - 40) / chatScale)
 *   line i  = baseY - i * lineHeight  (i — номер строки снизу, 0 = нижняя видимая)
 *   строка i занимает по Y: [baseY - (i + 1) * lineHeight, baseY - i * lineHeight] * chatScale
 *   видимый индекс в visibleMessages = i + scrolledLines
 */
public final class ChatClickHandler {
    private static final long DOUBLE_CLICK_MS = 500L;

    private String lastKey = "";
    private long lastClickTime = 0L;

    public void handleClick(double mouseX, double mouseY) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.player == null || client.inGameHud == null) {
            return;
        }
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

        String key = addedTime + "|" + plainText;
        long now = System.currentTimeMillis();
        if (key.equals(this.lastKey) && now - this.lastClickTime <= DOUBLE_CLICK_MS) {
            this.lastKey = "";
            this.lastClickTime = 0L;
            FastBanClient mod = FastBanClient.getInstance();
            if (mod != null) {
                mod.checkMessage(plainText, ChatParser.extractSender(plainText));
            }
        } else {
            this.lastKey = key;
            this.lastClickTime = now;
        }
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
