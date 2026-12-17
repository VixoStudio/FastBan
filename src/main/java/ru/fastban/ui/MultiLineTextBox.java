package ru.fastban.ui;

import net.minecraft.client.MinecraftClient;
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
 * Многострочное поле ввода с полноценным редактированием, как в обычном текстовом поле:
 * выделение мышью (в том числе двойной клик — слово) и с Shift,
 * Ctrl+A / Ctrl+C / Ctrl+X / Ctrl+V через системный буфер обмена,
 * перенос строк по ширине, прокрутка колёсиком, мигающий курсор.
 */
public final class MultiLineTextBox extends ClickableWidget {
    private static final int LINE_HEIGHT = 10;
    private static final int PADDING = 4;
    private static final int MAX_LENGTH = 20000;
    private static final int SELECTION_BG = 0xFF2C4A6E;

    private final TextRenderer textRenderer;
    private final String placeholder;
    private String text;
    private int cursor;
    /** Позиция, с которой начато выделение; -1 — выделения нет. */
    private int selectionAnchor = -1;
    private boolean dragging;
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
        this.selectionAnchor = -1;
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

    // ==================== Выделение ====================

    private boolean hasSelection() {
        return this.selectionAnchor >= 0 && this.selectionAnchor != this.cursor;
    }

    private int selectionStart() {
        return Math.min(this.selectionAnchor, this.cursor);
    }

    private int selectionEnd() {
        return Math.max(this.selectionAnchor, this.cursor);
    }

    private String selectedText() {
        if (!this.hasSelection()) {
            return "";
        }
        return this.text.substring(this.selectionStart(), this.selectionEnd());
    }

    private void clearSelection() {
        this.selectionAnchor = -1;
    }

    private void selectAll() {
        this.selectionAnchor = 0;
        this.cursor = this.text.length();
        this.ensureCursorVisible();
    }

    /** Двигает курсор; при extend выделение тянется от прежнего места курсора. */
    private void moveCursor(int position, boolean extend) {
        int target = Math.max(0, Math.min(this.text.length(), position));
        if (extend) {
            if (this.selectionAnchor < 0) {
                this.selectionAnchor = this.cursor;
            }
        } else {
            this.clearSelection();
        }
        this.cursor = target;
        this.ensureCursorVisible();
    }

    // ==================== Правка текста ====================

    private void replaceSelection(String value) {
        int start = this.hasSelection() ? this.selectionStart() : this.cursor;
        int end = this.hasSelection() ? this.selectionEnd() : this.cursor;
        if (value.isEmpty()) {
            // Пустая вставка = просто удалить выделение (Ctrl+A → Delete/Backspace/Cut).
            if (end > start) {
                this.text = this.text.substring(0, start) + this.text.substring(end);
                this.cursor = start;
                this.clearSelection();
                this.changed();
            }
            return;
        }
        int insertable = Math.min(value.length(), MAX_LENGTH - (this.text.length() - (end - start)));
        if (insertable <= 0) {
            return;
        }
        String inserted = value.substring(0, insertable);
        this.text = this.text.substring(0, start) + inserted + this.text.substring(end);
        this.cursor = start + inserted.length();
        this.clearSelection();
        this.changed();
    }

    private void insert(String value) {
        this.replaceSelection(value);
    }

    private void deleteSelection() {
        if (this.hasSelection()) {
            this.replaceSelection("");
        }
    }

    private void deleteWordBeforeCursor() {
        if (this.hasSelection()) {
            this.deleteSelection();
            return;
        }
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

    private void copySelectionToClipboard(boolean cut) {
        String value = this.selectedText();
        if (value.isEmpty()) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.keyboard != null) {
            client.keyboard.setClipboard(value);
        }
        if (cut) {
            this.deleteSelection();
        }
    }

    private void pasteFromClipboard() {
        MinecraftClient client = MinecraftClient.getInstance();
        String value = client.keyboard == null ? null : client.keyboard.getClipboard();
        if (value == null || value.isEmpty()) {
            return;
        }
        // \r\n и одиночные \r сводим к \n: layout их понимает.
        this.insert(value.replace("\r\n", "\n").replace('\r', '\n'));
    }

    /** Границы слова вокруг позиции (для двойного клика). */
    private int[] wordBounds(int position) {
        int start = position;
        int end = position;
        while (start > 0 && !Character.isWhitespace(this.text.charAt(start - 1))) {
            start--;
        }
        while (end < this.text.length() && !Character.isWhitespace(this.text.charAt(end))) {
            end++;
        }
        return new int[]{start, end};
    }

    // ==================== Layout и курсор ====================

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

    private int cursorLineStart() {
        int lineIndex = this.cursorLine();
        return lineIndex >= 0 && lineIndex < this.lines.size() ? this.lines.get(lineIndex).start() : 0;
    }

    private int cursorLineEnd() {
        int lineIndex = this.cursorLine();
        return lineIndex >= 0 && lineIndex < this.lines.size() ? this.lines.get(lineIndex).end() : this.text.length();
    }

    private void moveVertical(int delta, boolean extend) {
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
        this.moveCursor(to.start() + best, extend);
        this.ensureCursorVisible();
    }

    /** Позиция символа в тексте по координатам мыши внутри виджета. */
    private int positionAt(double mouseX, double mouseY) {
        this.ensureLayout();
        int row = (int) ((mouseY - (this.getY() + PADDING)) / LINE_HEIGHT);
        int lineIndex = Math.max(0, Math.min(this.scroll + row, this.lines.size() - 1));
        Line line = this.lines.get(lineIndex);
        int relativeX = (int) (mouseX - (this.getX() + PADDING));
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
        return line.start() + best;
    }

    // ==================== События мыши ====================

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (!this.isInteractable() || click.button() != 0 || !this.isMouseOver(click.x(), click.y())) {
            return false;
        }
        this.setFocused(true);
        if (doubled) {
            // Двойной клик — выделить слово под курсором.
            int[] bounds = this.wordBounds(this.positionAt(click.x(), click.y()));
            this.selectionAnchor = bounds[0];
            this.cursor = bounds[1];
            this.dragging = false;
            return true;
        }
        this.cursor = this.positionAt(click.x(), click.y());
        this.selectionAnchor = this.cursor;
        this.dragging = true;
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (click.button() == 0) {
            this.dragging = false;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(Click click, double deltaX, double deltaY) {
        if (!this.dragging || click.button() != 0) {
            return false;
        }
        this.cursor = this.positionAt(click.x(), click.y());
        this.ensureCursorVisible();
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

    // ==================== Клавиатура ====================

    @Override
    public boolean keyPressed(KeyInput input) {
        if (!this.isFocused()) {
            return false;
        }
        this.ensureLayout();
        int key = input.key();
        boolean ctrl = (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0;
        boolean shift = (input.modifiers() & GLFW.GLFW_MOD_SHIFT) != 0;

        if (ctrl) {
            switch (key) {
                case GLFW.GLFW_KEY_A -> {
                    this.selectAll();
                    return true;
                }
                case GLFW.GLFW_KEY_C -> {
                    this.copySelectionToClipboard(false);
                    return true;
                }
                case GLFW.GLFW_KEY_X -> {
                    this.copySelectionToClipboard(true);
                    return true;
                }
                case GLFW.GLFW_KEY_V -> {
                    this.pasteFromClipboard();
                    return true;
                }
                default -> {
                }
            }
        }

        switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (this.hasSelection()) {
                    this.deleteSelection();
                } else if (ctrl) {
                    this.deleteWordBeforeCursor();
                } else if (this.cursor > 0) {
                    this.text = this.text.substring(0, this.cursor - 1) + this.text.substring(this.cursor);
                    this.cursor--;
                    this.clearSelection();
                    this.changed();
                }
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (this.hasSelection()) {
                    this.deleteSelection();
                } else if (this.cursor < this.text.length()) {
                    this.text = this.text.substring(0, this.cursor) + this.text.substring(this.cursor + 1);
                    this.clearSelection();
                    this.changed();
                }
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                this.insert("\n");
                return true;
            }
            case GLFW.GLFW_KEY_LEFT -> {
                int target = this.hasSelection() && !shift ? this.selectionStart() : this.cursor - 1;
                this.moveCursor(shift ? this.cursor - 1 : target, shift);
                this.ensureCursorVisible();
                return true;
            }
            case GLFW.GLFW_KEY_RIGHT -> {
                int target = this.hasSelection() && !shift ? this.selectionEnd() : this.cursor + 1;
                this.moveCursor(shift ? this.cursor + 1 : target, shift);
                this.ensureCursorVisible();
                return true;
            }
            case GLFW.GLFW_KEY_UP -> {
                this.moveVertical(-1, shift);
                return true;
            }
            case GLFW.GLFW_KEY_DOWN -> {
                this.moveVertical(1, shift);
                return true;
            }
            case GLFW.GLFW_KEY_HOME -> {
                this.moveCursor(this.cursorLineStart(), shift);
                return true;
            }
            case GLFW.GLFW_KEY_END -> {
                this.moveCursor(this.cursorLineEnd(), shift);
                return true;
            }
            case GLFW.GLFW_KEY_ESCAPE -> {
                this.clearSelection();
                return false;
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

    // ==================== Рендер ====================

    @Override
    protected void renderWidget(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        this.ensureLayout();
        this.clampScroll();

        boolean focused = this.isFocused();
        Draw.surface(context, this.getX(), this.getY(), this.width, this.height, Colors.INPUT_BG);
        Draw.border(context, this.getX(), this.getY(), this.width, this.height, focused ? Colors.ACCENT : Colors.BORDER);

        int innerX = this.getX() + PADDING;
        int innerY = this.getY() + PADDING;
        int visible = this.visibleLineCount();

        context.enableScissor(this.getX() + 1, this.getY() + 1, this.getX() + this.width - 1, this.getY() + this.height - 1);

        if (this.text.isEmpty() && !focused && !this.placeholder.isEmpty()) {
            context.drawText(this.textRenderer, this.placeholder, innerX, innerY, Colors.TEXT_DISABLED, false);
        }

        // Подсветка выделения по строкам.
        if (this.hasSelection()) {
            int selStart = this.selectionStart();
            int selEnd = this.selectionEnd();
            for (int row = 0; row < visible; row++) {
                int lineIndex = this.scroll + row;
                if (lineIndex >= this.lines.size()) {
                    break;
                }
                Line line = this.lines.get(lineIndex);
                if (line.end() < selStart || line.start() > selEnd) {
                    continue;
                }
                int from = Math.max(line.start(), selStart);
                int to = Math.min(line.end(), selEnd);
                int x1 = innerX + this.textRenderer.getWidth(this.text.substring(line.start(), from));
                int x2 = innerX + this.textRenderer.getWidth(this.text.substring(line.start(), to));
                int y = innerY + row * LINE_HEIGHT;
                if (x2 <= x1) {
                    // Выделение попало на конец строки: рисуем полоску, чтобы пустая строка тоже была видна.
                    int selectionColor = Colors.mix(Colors.INPUT_BG, Colors.ACCENT, 0.35f) | 0xFF000000;
                    context.fill(x1, y, x1 + 2, y + 9, selectionColor);
                } else {
                    int selectionColor = Colors.mix(Colors.INPUT_BG, Colors.ACCENT, 0.35f) | 0xFF000000;
                    context.fill(x1, y, x2, y + 9, selectionColor);
                }
            }
        }

        int cursorLineIndex = this.cursorLine();
        boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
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
            if (focused && lineIndex == cursorLineIndex && (blink || this.dragging)) {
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
            context.fill(trackX, trackTop, trackX + 2, trackTop + trackHeight, Colors.PANEL_BG);
            int thumbHeight = Math.max(12, trackHeight * visible / total);
            int thumbY = trackTop + (trackHeight - thumbHeight) * this.scroll / Math.max(1, total - visible);
            context.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, Colors.BORDER_LIGHT);
        }
    }

    @Override
    protected void appendClickableNarrations(NarrationMessageBuilder builder) {
    }
}
