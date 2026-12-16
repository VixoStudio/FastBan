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
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.indexOf('§') < 0) {
            return text;
        }
        return FORMATTING.matcher(text).replaceAll("");
    }

    /** Схлопывает любые пробельные символы в один пробел (без регулярных выражений). */
    public static String collapseWhitespace(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                space = sb.length() > 0;
            } else {
                if (space) {
                    sb.append(' ');
                    space = false;
                }
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Убирает все пробельные символы из строки (для сравнения текста чата). */
    public static String removeWhitespace(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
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

    /**
     * Итоговый ник для команды: ник из парсера строки чата важнее ответа модели,
     * если модель просто потеряла подчёркивания/скобки/регистр (частая ошибка:
     * «_v1x0_» → «v1x0»). Если модель вернула пустой ник — тоже берём ник парсера.
     */
    public static String resolveNick(String aiNick, String senderHint, String targetLine) {
        String ai = aiNick == null ? "" : aiNick.trim();
        String hint = senderHint == null ? "" : senderHint.trim();
        if (hint.isEmpty()) {
            return ai;
        }
        if (ai.isEmpty() || ai.equalsIgnoreCase(hint)) {
            return hint;
        }
        String aiCanon = canonicalNick(ai);
        String hintCanon = canonicalNick(hint);
        if (!aiCanon.isEmpty() && aiCanon.equalsIgnoreCase(hintCanon)) {
            return hint;
        }
        // Если сообщение явно начинается с ник-префикса из парсера, а модель вернула
        // лишь часть ника (например, без подчёркиваний) — тоже доверяем парсеру.
        String plain = stripFormatting(targetLine == null ? "" : targetLine).trim();
        if (!hint.isEmpty() && (plain.startsWith("<" + hint + ">") || plain.startsWith(hint + ":")
                || plain.startsWith(hint + " »") || plain.startsWith(hint + " >"))
                && hint.toLowerCase(java.util.Locale.ROOT).contains(aiCanon)
                && !aiCanon.isEmpty()) {
            return hint;
        }
        return ai;
    }

    private static String canonicalNick(String value) {
        StringBuilder sb = new StringBuilder();
        if (value == null) {
            return "";
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }
}
