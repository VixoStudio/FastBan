package ru.fastban.chat;

import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import ru.fastban.FastBanClient;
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
                                  GroqResult result, boolean autoSendCommand) {
        String profileName = profile.profileName == null || profile.profileName.isBlank() ? "без названия" : profile.profileName;

        if (!result.violation()) {
            mod.addLocalMessage(prefix().append(
                    Text.literal("Нарушений по правилам \"" + profileName + "\" не найдено.").formatted(Formatting.GRAY)));
            return;
        }

        String nick = result.nick() == null || result.nick().isBlank() ? senderHint : result.nick().trim();
        if (nick == null || nick.isBlank()) {
            nick = "неизвестно";
        }
        String type = result.normalizedType();
        String duration = result.duration() == null || result.duration().isBlank()
                ? (type.equals("ban") ? "7d" : "30m") : result.duration().trim();
        String rule = result.rule() == null || result.rule().isBlank() ? "-" : result.rule().trim();
        String reason = result.reason() == null || result.reason().isBlank() ? "не указана" : result.reason().trim();
        String command = result.commandFor(profile, nick);
        String typeRu = switch (type) {
            case "ban" -> "бан";
            case "mute" -> "мут";
            default -> type;
        };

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

        mod.addLocalMessage(Text.literal(" Наказание: ").formatted(Formatting.DARK_GRAY)
                .append(Text.literal(typeRu + " на " + duration).formatted(Formatting.YELLOW)));

        MutableText actions = Text.literal(" ");
        actions.append(Text.literal("[Подставить команду]").styled(style -> style
                .withColor(Formatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(
                        Text.literal(command + "\nОткроет чат с готовой командой — проверь и нажми Enter")))));
        if (autoSendCommand) {
            actions.append(Text.literal("  "));
            actions.append(Text.literal("[Выдать сразу]").styled(style -> style
                    .withColor(Formatting.RED)
                    .withBold(true)
                    .withClickEvent(new ClickEvent.RunCommand(bareCommand(command)))
                    .withHoverEvent(new HoverEvent.ShowText(
                            Text.literal("Выполнить: /" + bareCommand(command))))));
        } else {
            actions.append(Text.literal("  "));
            actions.append(Text.literal("(выдача сразу выключена в настройках)").formatted(Formatting.DARK_GRAY));
        }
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
