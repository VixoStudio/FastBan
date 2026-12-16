package ru.fastban.chat;

import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import ru.fastban.FastBanClient;
import ru.fastban.command.CommandTemplate;
import ru.fastban.config.ServerProfile;
import ru.fastban.groq.GroqResult;

import java.util.List;

/** Формирование локального блока FastBan в чате модератора. */
public final class ChatOutput {
    private ChatOutput() {
    }

    private static MutableText prefix() {
        return Text.literal("[FastBan] ").formatted(Formatting.AQUA);
    }

    public static void sendResult(FastBanClient mod, ServerProfile profile, String targetLine, String senderHint,
                                  GroqResult result) {
        String profileName = profile.profileName == null || profile.profileName.isBlank() ? "без названия" : profile.profileName;

        if (!result.violation()) {
            mod.addLocalMessage(prefix().append(
                    Text.literal("Нарушений по правилам \"" + profileName + "\" не найдено.").formatted(Formatting.GRAY)));
            return;
        }

        String nick = ChatParser.resolveNick(result.nick(), senderHint, targetLine);
        if (nick == null || nick.isBlank()) {
            nick = "неизвестно";
        }
        String type = result.normalizedType();
        String duration = result.duration() == null || result.duration().isBlank()
                ? CommandTemplate.defaultDurationFor(type) : result.duration().trim();
        String rule = result.rule() == null || result.rule().isBlank() ? "-" : result.rule().trim();
        String reason = result.reason() == null || result.reason().isBlank() ? "не указана" : result.reason().trim();
        String explain = result.explain() == null ? "" : result.explain().trim();
        String command = result.commandFor(profile, nick);
        String typeRu = CommandTemplate.labelRu(type);
        String punishmentText = duration.isBlank() ? typeRu : typeRu + " на " + duration;

        PendingPunishment pending = new PendingPunishment(command, nick, type, duration, rule, reason,
                profileName, result.triggers(), explain);
        String token = mod.registerPendingPunishment(pending);

        mod.addLocalMessage(prefix().append(
                Text.literal("Нарушение по правилам \"" + profileName + "\"").formatted(Formatting.GRAY)));

        MutableText violatorLine = Text.literal(" Нарушитель: ").formatted(Formatting.DARK_GRAY)
                .append(Text.literal(nick).formatted(Formatting.WHITE, Formatting.BOLD))
                .append(Text.literal(" | ").formatted(Formatting.DARK_GRAY))
                .append(Text.literal("Правило: ").formatted(Formatting.DARK_GRAY))
                .append(Text.literal(rule).formatted(Formatting.RED, Formatting.BOLD));
        mod.addLocalMessage(violatorLine);

        MutableText triggersLine = Text.literal(" Триггеры: ").formatted(Formatting.DARK_GRAY);
        List<String> triggers = result.triggers();
        if (triggers.isEmpty()) {
            triggersLine.append(Text.literal("не выделены").formatted(Formatting.DARK_GRAY));
        } else {
            for (int i = 0; i < triggers.size(); i++) {
                if (i > 0) {
                    triggersLine.append(Text.literal(", ").formatted(Formatting.DARK_GRAY));
                }
                String trigger = triggers.get(i) == null ? "" : triggers.get(i);
                triggersLine.append(Text.literal("\"" + trigger + "\"").styled(style -> style
                        .withColor(Formatting.GOLD)
                        .withBold(true)
                        .withHoverEvent(new HoverEvent.ShowText(
                                Text.literal("Триггер из сообщения: " + trigger)))));
            }
        }
        mod.addLocalMessage(triggersLine);

        mod.addLocalMessage(Text.literal(" Причина: ").formatted(Formatting.DARK_GRAY)
                .append(Text.literal(reason).formatted(Formatting.GRAY)));

        if (!explain.isEmpty()) {
            mod.addLocalMessage(Text.literal(" Пояснение: ").formatted(Formatting.DARK_GRAY)
                    .append(Text.literal(explain).formatted(Formatting.GRAY)));
        }

        mod.addLocalMessage(Text.literal(" Наказание: ").formatted(Formatting.DARK_GRAY)
                .append(Text.literal(punishmentText).formatted(Formatting.YELLOW)));

        String confirmToken = FastBanClient.INTERNAL_CLICK_PREFIX + "confirm:" + token;
        MutableText actions = Text.literal(" ");
        actions.append(Text.literal("[Подставить команду]").styled(style -> style
                .withColor(Formatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(
                        Text.literal(command + "\nОткроет чат с готовой командой — проверь и нажми Enter")))));
        actions.append(Text.literal("  "));
        actions.append(Text.literal("[Выдать…]").styled(style -> style
                .withColor(Formatting.YELLOW)
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(confirmToken))
                .withHoverEvent(new HoverEvent.ShowText(
                        Text.literal("Откроет окно подтверждения.\nКоманда уйдёт на сервер только после нажатия «Подтвердить».")))));
        mod.addLocalMessage(actions);

        mod.addLocalMessage(Text.literal(" Команда: ").formatted(Formatting.DARK_GRAY)
                .append(Text.literal(command).formatted(Formatting.GRAY)));
    }

    public static String bareCommand(String command) {
        String result = command == null ? "" : command.trim();
        while (result.startsWith("/")) {
            result = result.substring(1);
        }
        return result;
    }
}
