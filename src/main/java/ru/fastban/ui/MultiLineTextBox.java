package ru.fastban.ui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Простое многострочное поле ввода с переносом строк по ширине, прокруткой
 * колёсиком и курсором (стрелки, Home/End, Backspace/Delete, Enter).
 */
public final class MultiLineTextBox extends ClickableWidget {
    private static final int LINE_HEIGHT = 10;
    private static final int PADDING = 4;
    private static final int MAX_LENGTH = 20000;

    private final TextRenderer textRenderer;
    private final String placeholder;
    private String text;
    private int cursor;
    private int scroll;
    private boolean dirty = true;
    private int layoutWidth = -1;
    private List<Line> lines = new ArrayList<>();

    private record Line(int start, int end) {
    }

    public MultiLineTextBox(TextRenderer textRenderer, int x, int y, int width, int height, String initialText, String placeholder) {
        super(x, y, width, height, Text.literal(""));
        this.textRenderer = textRenderer;
        this.text = initialText == null ? "" : initialText;
        this.placeholder = placeholder == null ? "" : placeholder;
        this.cursor = this.text.length();
    }

    public String getText() {
        return this.text;
    }

    public void setText(String value) {
        this.text = value == null ? "" : value;
        this.cursor = Math.min(this.cursor, this.text.length());
        this.scroll = 0;
        this.dirty = true;
    }

    @Override
    public void setWidth(int width) {
        super.setWidth(width);
        this.dirty = true;
    }

    @Override
    public void setHeight(int height) {
        super.setHeight(height);
        this.clampScroll();
    }

    private int visibleLineCount() {
        return Math.max(1, (this.height - PADDING * 2) / LINE_HEIGHT);
    }

    private void ensureLayout() {
        int maxWidth = Math.max(24, this.width - PADDING * 2);
        if (!this.dirty && this.layoutWidth == maxWidth) {
            return;
        }
        this.layoutWidth = maxWidth;
        this.dirty = false;

        List<Line> result = new ArrayList<>();
        String source = this.text;
        int length = source.length();
        int lineStart = 0;
        int lineWidth = 0;
        int lastSpace = -1;
        int i = 0;
        while (i < length) {
            char ch = source.charAt(i);
            if (ch == '\n') {
                result.add(new Line(lineStart, i));
                i++;
                lineStart = i;
                lineWidth = 0;
                lastSpace = -1;
                continue;
            }
            if (ch == '\r') {
                i++;
                continue;
            }
            int charWidth = this.textRenderer.getWidth(String.valueOf(ch));
            if (lineWidth + charWidth > maxWidth && i > lineStart) {
                int breakAt = lastSpace > lineStart ? lastSpace : i;
                result.add(new Line(lineStart, breakAt));
                lineStart = lastSpace > lineStart ? breakAt + 1 : breakAt;
                i = lineStart;
                lineWidth = 0;
                lastSpace = -1;
                continue;
            }
            if (ch == ' ') {
                lastSpace = i;
            }
            lineWidth += charWidth;
            i++;
        }
        result.add(new Line(Math.min(lineStart, length), length));
        this.lines = result;
    }

    private void clampScroll() {
        int maxScroll = Math.max(0, this.lines.size() - this.visibleLineCount());
        if (this.scroll > maxScroll) {
            this.scroll = maxScroll;
        }
        if (this.scroll < 0) {
            this.scroll = 0;
        }
    }

    private int cursorLine() {
        for (int i = 0; i < this.lines.size(); i++) {
            Line line = this.lines.get(i);
            if (this.cursor >= line.start() && this.cursor <= line.end()) {
                return i;
            }
        }
        return Math.max(0, this.lines.size() - 1);
    }

    private void ensureCursorVisible() {
        this.ensureLayout();
        int lineIndex = this.cursorLine();
        int visible = this.visibleLineCount();
        if (lineIndex < this.scroll) {
            this.scroll = lineIndex;
        }
        if (lineIndex >= this.scroll + visible) {
            this.scroll = lineIndex - visible + 1;
        }
        this.clampScroll();
    }

    private void changed() {
        this.dirty = true;
        this.ensureLayout();
        this.ensureCursorVisible();
    }

    private void insert(String value) {
        if (this.text.length() + value.length() > MAX_LENGTH) {
            return;
        }
        this.text = this.text.substring(0, this.cursor) + value + this.text.substring(this.cursor);
        this.cursor += value.length();
        this.changed();
    }

    private void deleteWordBeforeCursor() {
        if (this.cursor <= 0) {
            return;
        }
        int start = this.cursor;
        while (start > 0 && this.text.charAt(start - 1) == ' ') {
            start--;
        }
        while (start > 0 && this.text.charAt(start - 1) != ' ' && this.text.charAt(start - 1) != '\n') {
            start--;
        }
        this.text = this.text.substring(0, start) + this.text.substring(this.cursor);
        this.cursor = start;
        this.changed();
    }

    private int cursorLineStart() {
        int lineIndex = this.cursorLine();
        return lineIndex >= 0 && lineIndex < this.lines.size() ? this.lines.get(lineIndex).start() : 0;
    }

    private int cursorLineEnd() {
        int lineIndex = this.cursorLine();
        return lineIndex >= 0 && lineIndex < this.lines.size() ? this.lines.get(lineIndex).end() : this.text.length();
    }

    private void moveVertical(int delta) {
        this.ensureLayout();
        int current = this.cursorLine();
        int target = Math.max(0, Math.min(this.lines.size() - 1, current + delta));
        if (target == current) {
            return;
        }
        Line from = this.lines.get(current);
        int column = Math.max(0, Math.min(this.cursor - from.start(), from.end() - from.start()));
        int pixelX = this.textRenderer.getWidth(this.text.substring(from.start(), from.start() + column));
        Line to = this.lines.get(target);
        int best = 0;
        int bestDiff = Integer.MAX_VALUE;
        int length = to.end() - to.start();
        for (int c = 0; c <= length; c++) {
            int width = this.textRenderer.getWidth(this.text.substring(to.start(), to.start() + c));
            int diff = Math.abs(width - pixelX);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = c;
            }
        }
        this.cursor = to.start() + best;
        this.ensureCursorVisible();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (!this.isInteractable() || click.button() != 0 || !this.isMouseOver(click.x(), click.y())) {
            return false;
        }
        this.ensureLayout();
        this.setFocused(true);
        int row = (int) ((click.y() - (this.getY() + PADDING)) / LINE_HEIGHT);
        int lineIndex = Math.max(0, Math.min(this.scroll + row, this.lines.size() - 1));
        Line line = this.lines.get(lineIndex);
        int relativeX = (int) (click.x() - (this.getX() + PADDING));
        int best = 0;
        int bestDiff = Integer.MAX_VALUE;
        int length = line.end() - line.start();
        for (int c = 0; c <= length; c++) {
            int width = this.textRenderer.getWidth(this.text.substring(line.start(), line.start() + c));
            int diff = Math.abs(width - relativeX);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = c;
            }
        }
        this.cursor = line.start() + best;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (!this.isFocused()) {
            return false;
        }
        this.ensureLayout();
        int key = input.key();
        boolean ctrl = (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
        switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (ctrl) {
                    this.deleteWordBeforeCursor();
                } else if (this.cursor > 0) {
                    this.text = this.text.substring(0, this.cursor - 1) + this.text.substring(this.cursor);
                    this.cursor--;
                    this.changed();
                }
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (this.cursor < this.text.length()) {
                    this.text = this.text.substring(0, this.cursor) + this.text.substring(this.cursor + 1);
                    this.changed();
                }
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                this.insert("\n");
                return true;
            }
            case GLFW.GLFW_KEY_LEFT -> {
                if (this.cursor > 0) {
                    this.cursor--;
                }
                this.ensureCursorVisible();
                return true;
            }
            case GLFW.GLFW_KEY_RIGHT -> {
                if (this.cursor < this.text.length()) {
                    this.cursor++;
                }
                this.ensureCursorVisible();
                return true;
            }
            case GLFW.GLFW_KEY_UP -> {
                this.moveVertical(-1);
                return true;
            }
            case GLFW.GLFW_KEY_DOWN -> {
                this.moveVertical(1);
                return true;
            }
            case GLFW.GLFW_KEY_HOME -> {
                this.cursor = this.cursorLineStart();
                this.ensureCursorVisible();
                return true;
            }
            case GLFW.GLFW_KEY_END -> {
                this.cursor = this.cursorLineEnd();
                this.ensureCursorVisible();
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    @Override
    public boolean charTyped(CharInput input) {
        if (!this.isFocused() || !input.isValidChar()) {
            return false;
        }
        String value = Character.toString(input.codepoint());
        if (value.isEmpty() || value.charAt(0) < ' ') {
            return false;
        }
        this.insert(value);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (!this.isInteractable() || !this.isMouseOver(mouseX, mouseY)) {
            return false;
        }
        this.ensureLayout();
        int delta = (int) Math.signum(verticalAmount) * 2;
        if (delta == 0) {
            return false;
        }
        this.scroll -= delta;
        this.clampScroll();
        return true;
    }

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        this.ensureLayout();
        this.clampScroll();

        boolean focused = this.isFocused();
        context.fill(this.getX(), this.getY(), this.getX() + this.width, this.getY() + this.height, Colors.INPUT_BG);
        Draw.border(context, this.getX(), this.getY(), this.width, this.height, focused ? Colors.ACCENT : Colors.BORDER);

        int innerX = this.getX() + PADDING;
        int innerY = this.getY() + PADDING;
        int visible = this.visibleLineCount();

        context.enableScissor(this.getX() + 1, this.getY() + 1, this.getX() + this.width - 1, this.getY() + this.height - 1);

        if (this.text.isEmpty() && !focused && !this.placeholder.isEmpty()) {
            context.drawText(this.textRenderer, this.placeholder, innerX, innerY, Colors.TEXT_DISABLED, false);
        }

        int cursorLineIndex = this.cursorLine();
        for (int row = 0; row < visible; row++) {
            int lineIndex = this.scroll + row;
            if (lineIndex >= this.lines.size()) {
                break;
            }
            Line line = this.lines.get(lineIndex);
            int y = innerY + row * LINE_HEIGHT;
            if (line.end() > line.start()) {
                String shown = this.text.substring(line.start(), line.end());
                context.drawText(this.textRenderer, shown, innerX, y, Colors.TEXT, false);
            }
            if (focused && lineIndex == cursorLineIndex) {
                int column = Math.max(0, Math.min(this.cursor - line.start(), line.end() - line.start()));
                int cursorX = innerX + this.textRenderer.getWidth(this.text.substring(line.start(), line.start() + column));
                context.fill(cursorX, y, cursorX + 1, y + 9, Colors.ACCENT);
            }
        }
        context.disableScissor();

        int total = this.lines.size();
        if (total > visible) {
            int trackX = this.getX() + this.width - 4;
            int trackTop = this.getY() + PADDING;
            int trackHeight = this.height - PADDING * 2;
            context.fill(trackX, trackTop, trackX + 2, trackTop + trackHeight, 0xFF1B2028);
            int thumbHeight = Math.max(12, trackHeight * visible / total);
            int thumbY = trackTop + (trackHeight - thumbHeight) * this.scroll / Math.max(1, total - visible);
            context.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, 0xFF3B4452);
        }
    }

    @Override
    protected void appendClickableNarrations(NarrationMessageBuilder builder) {
    }
}
