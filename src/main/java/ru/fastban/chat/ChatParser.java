package ru.fastban.chat;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Утилиты разбора текста чата: снятие §-кодов и примерное определение ника отправителя. */
public final class ChatParser {
    private static final Pattern FORMATTING = Pattern.compile("§[0-9a-fk-orA-FK-OR]");
    private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*]|\\([^)]*\\)|<[^>]*>");
    private static final Pattern ANGLE_NICK = Pattern.compile("^<([^>]{2,24})>");
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_А-Яа-яЁё]{2,16}");

    private ChatParser() {
    }

    public static String stripFormatting(String text) {
        return text == null ? "" : FORMATTING.matcher(text).replaceAll("");
    }

    /**
     * Пытается вытащить ник из строки вида "Nick: сообщение", "[VIP] Nick » сообщение",
     * "Nick > сообщение", "<Nick> сообщение". Если не получается — возвращает пустую строку.
     */
    public static String extractSender(String line) {
        String text = stripFormatting(line).trim();
        Matcher angle = ANGLE_NICK.matcher(text);
        if (angle.find()) {
            String candidate = angle.group(1).trim();
            if (NICK.matcher(candidate).matches()) {
                return candidate;
            }
        }
        int cut = -1;
        for (char separator : new char[]{':', '»', '>'}) {
            int index = text.indexOf(separator);
            if (index > 0 && (cut < 0 || index < cut)) {
                cut = index;
            }
        }
        if (cut <= 0 || cut > 48) {
            return "";
        }
        String left = BRACKETS.matcher(text.substring(0, cut)).replaceAll(" ").trim();
        if (left.isEmpty()) {
            return "";
        }
        String[] parts = left.split("\\s+");
        if (parts.length == 0) {
            return "";
        }
        String candidate = parts[parts.length - 1];
        return NICK.matcher(candidate).matches() ? candidate : "";
    }
}
