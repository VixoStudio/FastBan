package ru.fastban.chat;
import ru.fastban.i18n.Lang;

import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import ru.fastban.FastBanClient;
import ru.fastban.command.CommandTemplate;
import ru.fastban.config.FastBanConfig;
import ru.fastban.config.ServerProfile;
import ru.fastban.groq.GroqResult;
import ru.fastban.groq.RuleMatcher;
import ru.fastban.ui.Colors;

import java.util.List;

/** Формирование локального блока FastBan в чате модератора (цвета берутся из темы). */
public final class ChatOutput {
    private ChatOutput() {
    }

    private static MutableText colored(String value, int argb) {
        return Text.literal(value == null ? "" : value)
                .styled(style -> style.withColor(TextColor.fromRgb(argb & 0xFFFFFF)));
    }

    private static MutableText coloredBold(String value, int argb) {
        return Text.literal(value == null ? "" : value)
                .styled(style -> style.withColor(TextColor.fromRgb(argb & 0xFFFFFF)).withBold(true));
    }

    /** Мелкое дополнение внизу (провайдер | модель · время): тусклое и курсивом. */
    private static MutableText coloredSmall(String value, int argb) {
        return Text.literal(value == null ? "" : value)
                .styled(style -> style.withColor(TextColor.fromRgb(argb & 0xFFFFFF)).withItalic(true));
    }

    private static MutableText prefix() {
        return colored("[FastBan] ", Colors.ACCENT);
    }

    public static void sendResult(FastBanClient mod, ServerProfile profile, String targetLine, String senderHint,
                                  GroqResult result) {
        sendResult(mod, profile, targetLine, senderHint, result, new FastBanConfig());
    }

    public static void sendResult(FastBanClient mod, ServerProfile profile, String targetLine, String senderHint,
                                  GroqResult result, FastBanConfig settings) {
        sendResult(mod, profile, targetLine, senderHint, result, settings, null);
    }

    public static void sendResult(FastBanClient mod, ServerProfile profile, String targetLine, String senderHint,
                                  GroqResult result, FastBanConfig settings, String source) {
        FastBanConfig cfg = settings == null ? new FastBanConfig() : settings;
        String profileName = profile.profileName == null || profile.profileName.isBlank() ? Lang.tr("без названия") : profile.profileName;

        if (!result.violation()) {
            mod.addLocalMessage(prefix().append(
                    colored(Lang.tr("Нарушений по правилам \"") + profileName + Lang.tr("\" не найдено."), Colors.TEXT_DIM)));
            if (source != null && !source.isBlank()) {
                mod.addLocalMessage(coloredSmall(source, Colors.TEXT_DISABLED));
            }
            return;
        }

        String nick = ChatParser.resolveNick(result.nick(), senderHint, targetLine);
        if (nick == null || nick.isBlank()) {
            nick = Lang.tr("неизвестно");
        }
        String type = result.normalizedType();
        String duration = GroqResult.durationFor(profile, type, result.duration());
        String rule = result.rule() == null || result.rule().isBlank() ? "-" : result.rule().trim();
        String reason = result.reason() == null || result.reason().isBlank() ? Lang.tr("не указана") : result.reason().trim();
        String explain = result.explain() == null ? "" : result.explain().trim();
        String command = result.commandFor(profile, nick);
        String typeRu = CommandTemplate.labelRu(type);
        String punishmentText = duration.isBlank() ? typeRu : typeRu + Lang.tr(" на ") + duration;

        PendingPunishment pending = new PendingPunishment(command, nick, type, duration, rule, reason,
                profileName, result.triggers(), explain);
        String token = mod.registerPendingPunishment(pending);

        mod.addLocalMessage(prefix().append(
                colored(Lang.tr("Нарушение по правилам \"") + profileName + "\"", Colors.TEXT_DIM)));

        MutableText violatorLine = colored(Lang.tr(" Нарушитель: "), Colors.TEXT_DIM)
                .append(coloredBold(nick, Colors.TEXT))
                .append(colored(" | ", Colors.TEXT_DIM))
                .append(colored(Lang.tr("Правило: "), Colors.TEXT_DIM))
                .append(coloredBold(rule, Colors.RED));
        mod.addLocalMessage(violatorLine);

        // Каждый найденный пункт отдельной строкой: что в нём написано и что нарушено.
        List<String> ruleDetails = RuleMatcher.describeRules(rule, profile.rulesText);
        String violatedText = String.join(", ", result.triggers().stream()
                .filter(t -> t != null && !t.isBlank())
                .map(t -> "«" + t + "»")
                .toList());
        for (String detail : ruleDetails) {
            MutableText detailLine = colored(" " + detail, Colors.TEXT_DIM);
            if (!violatedText.isEmpty()) {
                detailLine.append(colored(" — " + Lang.tr("нарушено: ") + violatedText, Colors.TEXT_DISABLED));
            }
            mod.addLocalMessage(detailLine);
        }

        if (cfg.showTriggersInChat) {
            MutableText triggersLine = colored(Lang.tr(" Триггеры: "), Colors.TEXT_DIM);
            List<String> triggers = result.triggers();
            if (triggers.isEmpty()) {
                triggersLine.append(colored(Lang.tr("не выделены"), Colors.TEXT_DIM));
            } else {
                for (int i = 0; i < triggers.size(); i++) {
                    if (i > 0) {
                        triggersLine.append(colored(", ", Colors.TEXT_DIM));
                    }
                    String trigger = triggers.get(i) == null ? "" : triggers.get(i);
                    triggersLine.append(Text.literal("\"" + trigger + "\"").styled(style -> style
                            .withColor(TextColor.fromRgb(Colors.YELLOW & 0xFFFFFF))
                            .withBold(true)
                            .withHoverEvent(new HoverEvent.ShowText(
                                    Text.literal(Lang.tr("Триггер из сообщения: ") + trigger)))));
                }
            }
            mod.addLocalMessage(triggersLine);
        }

        mod.addLocalMessage(colored(Lang.tr(" Причина: "), Colors.TEXT_DIM)
                .append(colored(reason, Colors.TEXT_DIM)));

        if (cfg.showExplainInChat && !explain.isEmpty()) {
            mod.addLocalMessage(colored(Lang.tr(" Пояснение: "), Colors.TEXT_DIM)
                    .append(colored(explain, Colors.TEXT_DIM)));
        }

        mod.addLocalMessage(colored(Lang.tr(" Наказание: "), Colors.TEXT_DIM)
                .append(colored(punishmentText, Colors.YELLOW)));

        String confirmToken = FastBanClient.INTERNAL_CLICK_PREFIX + "confirm:" + token;
        MutableText actions = Text.literal(" ");
        actions.append(Text.literal(Lang.tr("[Подставить команду]")).styled(style -> style
                .withColor(TextColor.fromRgb(Colors.GREEN & 0xFFFFFF))
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(
                        Text.literal(command + Lang.tr("\nОткроет чат с готовой командой — проверь и нажми Enter"))))));
        actions.append(Text.literal("  "));
        actions.append(Text.literal(Lang.tr("[Выдать…]")).styled(style -> style
                .withColor(TextColor.fromRgb(Colors.YELLOW & 0xFFFFFF))
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(confirmToken))
                .withHoverEvent(new HoverEvent.ShowText(
                        Text.literal(Lang.tr("Откроет окно подтверждения.\nКоманда уйдёт на сервер только после нажатия «Подтвердить»."))))));
        mod.addLocalMessage(actions);

        if (cfg.showCommandInChat) {
            mod.addLocalMessage(colored(Lang.tr(" Команда: "), Colors.TEXT_DIM)
                    .append(colored(command, Colors.TEXT_DIM)));
        }
        if (source != null && !source.isBlank()) {
            // Нижняя строка-дополнение: «провайдер | модель · время ответа».
            mod.addLocalMessage(coloredSmall(source, Colors.TEXT_DISABLED));
        }
    }

    /** Короткое служебное уведомление в чат с цветом из темы. */
    public static void sendNotice(FastBanClient mod, String text, int argb) {
        mod.addLocalMessage(prefix().append(colored(text, argb)));
    }

    public static String bareCommand(String command) {
        String result = command == null ? "" : command.trim();
        while (result.startsWith("/")) {
            result = result.substring(1);
        }
        return result;
    }
}
