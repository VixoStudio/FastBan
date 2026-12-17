package ru.fastban.ui;
import ru.fastban.i18n.Lang;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import ru.fastban.FastBanClient;
import ru.fastban.command.CommandTemplate;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.ServerProfile;
import ru.fastban.groq.AiTurn;
import ru.fastban.groq.AskResult;
import ru.fastban.groq.LlmOutcome;
import ru.fastban.groq.RuleMatcher;

import java.util.ArrayList;
import java.util.List;

/**
 * Диалог по правилам без отдельного окна: история живёт в сессии и рисуется
 * на вкладке «Вопрос по правилам» главного меню. Запросы идут по цепочке
 * провайдеров и ключей с тихим переключением при отказе.
 */
public final class AskSession {
    private static final int LINE_HEIGHT = 10;
    private static final int MAX_HISTORY_TURNS = 12;

    private final List<AiTurn> turns = new ArrayList<>();
    /** Параллельно turns: нижняя подпись-дополнение «провайдер | модель · время» для ответа ассистента. */
    private final List<String> metas = new ArrayList<>();
    private boolean pending;
    private int requestSeq;
    private String error = "";
    private String queuedQuestion = "";
    private boolean stickToBottom = true;
    private int scroll;
    private int chatX;
    private int chatY;
    private int chatW;
    private int chatH;

    private int contentRevision = 1;
    private int cachedRevision = -1;
    private int cachedWrapWidth = -1;
    private TextRenderer cachedRenderer;
    private List<DisplayLine> cachedLines = List.of();

    private record DisplayLine(OrderedText text, int color, boolean small) {
    }

    public boolean hasQueuedQuestion() {
        return !this.queuedQuestion.isEmpty();
    }

    public boolean isPending() {
        return this.pending;
    }

    public String takeQueuedQuestion() {
        String q = this.queuedQuestion;
        this.queuedQuestion = "";
        return q;
    }

    public void queue(String question) {
        this.queuedQuestion = question == null ? "" : question.trim();
    }

    public void clear() {
        this.requestSeq++;
        this.pending = false;
        this.turns.clear();
        this.metas.clear();
        this.error = "";
        this.scroll = 0;
        this.stickToBottom = true;
        this.contentRevision++;
    }

    /** Отправляет текст из поля ввода; поле очищается только если вопрос принят. */
    public void sendFrom(TextFieldWidget input) {
        if (input == null || this.pending) {
            return;
        }
        String question = input.getText().trim();
        if (this.sendQuestion(question)) {
            input.setText("");
        }
    }

    /** Возвращает true, если вопрос принят в обработку. */
    public boolean sendQuestion(String question) {
        if (this.pending) {
            return false;
        }
        if (question == null || question.isBlank()) {
            this.error = Lang.tr("Введи вопрос.");
            this.contentRevision++;
            return false;
        }
        FastBanClient mod = FastBanClient.getInstance();
        if (mod == null) {
            return false;
        }
        ConfigManager manager = mod.getConfigManager();
        ServerProfile profile = manager.getActiveProfile();
        if (profile == null) {
            this.error = Lang.tr("Профиль не выбран — создай его в меню FastBan (Right Shift).");
            this.contentRevision++;
            return false;
        }
        FastBanConfig config = manager.getConfig();
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) {
            return false;
        }

        String cleanQuestion = question.trim();
        int from = Math.max(0, this.turns.size() - MAX_HISTORY_TURNS);
        List<AiTurn> history = new ArrayList<>(this.turns.subList(from, this.turns.size()));
        this.turns.add(new AiTurn("user", cleanQuestion));
        this.metas.add("");
        this.error = "";
        this.pending = true;
        this.stickToBottom = true;
        this.contentRevision++;
        int seq = ++this.requestSeq;
        long startedNanos = System.nanoTime();

        mod.askWithFailover(profile, history, cleanQuestion, config)
                .whenComplete((outcome, err) -> client.execute(() -> {
                    if (seq != this.requestSeq) {
                        return;
                    }
                    this.pending = false;
                    if (err != null) {
                        this.error = Lang.tr("Ошибка: ") + FastBanClient.rootMessage(err);
                    } else {
                        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
                        this.turns.add(new AiTurn("assistant", formatAnswer(outcome.value(), profile)));
                        this.metas.add(outcome.caption(elapsedMs));
                    }
                    this.stickToBottom = true;
                    this.contentRevision++;
                }));
        return true;
    }

    private static String formatAnswer(AskResult result, ServerProfile profile) {
        if (result == null) {
            return Lang.tr("Пустой ответ модели.");
        }
        if (result.needClarification()) {
            return result.question();
        }
        StringBuilder sb = new StringBuilder(result.answer());
        if (result.hasPunishment()) {
            String typeRu = CommandTemplate.labelRu(result.action());
            sb.append(Lang.tr("\nНаказание: ")).append(typeRu);
            if (!result.duration().isBlank()) {
                sb.append(Lang.tr(" на ")).append(result.duration());
            }
            if (!result.rule().isBlank()) {
                sb.append(Lang.tr(" · правило ")).append(result.rule());
            }
            if (!result.reason().isBlank()) {
                sb.append(Lang.tr(" · причина: ")).append(result.reason());
            }
        }
        if (profile != null && !result.rule().isBlank()) {
            for (String detail : RuleMatcher.describeRules(result.rule(), profile.rulesText)) {
                sb.append("\n").append(detail);
            }
        }
        return sb.toString().trim();
    }

    /** Устанавливает геометрию области диалога (вызывается из FastBanScreen). */
    public void setBounds(int x, int y, int width, int height) {
        this.chatX = x;
        this.chatY = y;
        this.chatW = width;
        this.chatH = height;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
        if (mouseX >= this.chatX && mouseX < this.chatX + this.chatW
                && mouseY >= this.chatY && mouseY < this.chatY + this.chatH) {
            int delta = verticalAmount > 0 ? -3 : (verticalAmount < 0 ? 3 : 0);
            if (delta != 0) {
                this.stickToBottom = false;
                this.scroll += delta;
                if (this.scroll < 0) {
                    this.scroll = 0;
                }
            }
            return true;
        }
        return false;
    }

    /** Рисует историю диалога; перенос строк кэшируется до изменения содержимого или ширины. */
    public void render(DrawContext context, TextRenderer textRenderer) {
        if (this.chatW <= 0 || this.chatH <= 0) {
            return;
        }
        int wrapWidth = Math.max(40, this.chatW - 12);
        if (this.cachedRevision != this.contentRevision || this.cachedWrapWidth != wrapWidth
                || this.cachedRenderer != textRenderer) {
            this.cachedLines = this.buildLines(textRenderer, wrapWidth);
            this.cachedRevision = this.contentRevision;
            this.cachedWrapWidth = wrapWidth;
            this.cachedRenderer = textRenderer;
        }
        List<DisplayLine> lines = this.cachedLines;
        int visibleLines = Math.max(1, (this.chatH - 6) / LINE_HEIGHT);
        int maxScroll = Math.max(0, lines.size() - visibleLines);
        if (this.stickToBottom) {
            this.scroll = maxScroll;
        } else {
            this.scroll = Math.max(0, Math.min(this.scroll, maxScroll));
            if (this.scroll >= maxScroll) {
                this.stickToBottom = true;
            }
        }

        Draw.surface(context, this.chatX, this.chatY, this.chatW, this.chatH, Colors.INPUT_BG);
        Draw.border(context, this.chatX, this.chatY, this.chatW, this.chatH, Colors.BORDER);
        context.enableScissor(this.chatX + 1, this.chatY + 1, this.chatX + this.chatW - 1, this.chatY + this.chatH - 1);
        int textY = this.chatY + 4;
        for (int i = 0; i < visibleLines; i++) {
            int index = this.scroll + i;
            if (index < 0 || index >= lines.size()) {
                break;
            }
            DisplayLine line = lines.get(index);
            int lineY = textY + i * LINE_HEIGHT;
            if (line.small()) {
                // Подпись-дополнение «провайдер | модель · время» — мельче и тусклее основного текста.
                var matrices = context.getMatrices();
                matrices.pushMatrix();
                matrices.translate(this.chatX + 6, lineY + 1);
                matrices.scale(0.72F, 0.72F);
                context.drawText(textRenderer, line.text(), 0, 0, line.color(), false);
                matrices.popMatrix();
            } else {
                context.drawText(textRenderer, line.text(), this.chatX + 6, lineY, line.color(), false);
            }
        }
        context.disableScissor();

        if (lines.size() > visibleLines) {
            int trackX = this.chatX + this.chatW - 5;
            int trackY = this.chatY + 3;
            int trackH = this.chatH - 6;
            context.fill(trackX, trackY, trackX + 2, trackY + trackH, Colors.BORDER);
            int thumbH = Math.max(8, trackH * visibleLines / lines.size());
            int thumbY = trackY + (trackH - thumbH) * this.scroll / Math.max(1, maxScroll);
            context.fill(trackX, thumbY, trackX + 2, thumbY + thumbH, Colors.ACCENT);
        }
    }

    private List<DisplayLine> buildLines(TextRenderer textRenderer, int wrapWidth) {
        List<DisplayLine> lines = new ArrayList<>();
        if (this.turns.isEmpty() && !this.pending && this.error.isEmpty()) {
            for (OrderedText line : textRenderer.wrapLines(Text.literal(
                    Lang.tr("Вопрос по правилам профиля. Например: «сколько дают за читы?»")), wrapWidth)) {
                lines.add(new DisplayLine(line, Colors.TEXT_DIM, false));
            }
            return lines;
        }
        for (int i = 0; i < this.turns.size(); i++) {
            AiTurn turn = this.turns.get(i);
            boolean user = turn.isUser();
            lines.add(new DisplayLine(OrderedText.styledForwardsVisitedString(
                    user ? Lang.tr("Вы:") : "FastBan:", Style.EMPTY),
                    user ? Colors.TEXT_DIM : Colors.ACCENT, false));
            for (OrderedText line : textRenderer.wrapLines(Text.literal(turn.text()), wrapWidth)) {
                lines.add(new DisplayLine(line, user ? Colors.TEXT : Colors.TEXT, false));
            }
            String meta = i < this.metas.size() ? this.metas.get(i) : "";
            if (meta != null && !meta.isBlank()) {
                int metaWidth = Math.max(40, (int) (wrapWidth / 0.72F));
                for (OrderedText line : textRenderer.wrapLines(Text.literal(meta), metaWidth)) {
                    lines.add(new DisplayLine(line, Colors.TEXT_DISABLED, true));
                }
            }
            lines.add(new DisplayLine(OrderedText.EMPTY, Colors.TEXT_DIM, false));
        }
        if (this.pending) {
            lines.add(new DisplayLine(OrderedText.styledForwardsVisitedString(
                    "FastBan: …", Style.EMPTY.withItalic(true)), Colors.ACCENT, false));
            lines.add(new DisplayLine(OrderedText.EMPTY, Colors.TEXT_DIM, false));
        }
        if (!this.error.isEmpty()) {
            for (OrderedText line : textRenderer.wrapLines(Text.literal(this.error), wrapWidth)) {
                lines.add(new DisplayLine(line, Colors.RED, false));
            }
        }
        return lines;
    }
}
