package ru.fastban.groq;

import ru.fastban.config.FastBanConfig;
import ru.fastban.config.ServerProfile;
import ru.fastban.i18n.Lang;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Детерминированный «скрипт-матчер» правил сервера.
 *
 * Разбирает сводку правил профиля на пункты (3.2, 4.1 и т. п.), извлекает из каждого
 * наказание (тип, срок/диапазон) и сам находит подходящий пункт по тексту сообщения
 * или вопросу. Ответ нейросети после этого приводится к найденному пункту: номер пункта,
 * тип и срок наказания берутся строго из списка правил, а не придумываются моделью.
 */
public final class RuleMatcher {
    private RuleMatcher() {
    }

    public static final class Punishment {
        public final String type;
        public final long minSeconds;
        public final long maxSeconds;
        public final boolean permanent;
        /** Условие варианта (например, «признание»); пусто — обычное наказание. */
        public final String condition;

        Punishment(String type, long minSeconds, long maxSeconds, boolean permanent) {
            this(type, minSeconds, maxSeconds, permanent, "");
        }

        Punishment(String type, long minSeconds, long maxSeconds, boolean permanent, String condition) {
            this.type = type;
            this.minSeconds = minSeconds;
            this.maxSeconds = maxSeconds;
            this.permanent = permanent;
            this.condition = condition == null ? "" : condition;
        }
    }

    public static final class RuleEntry {
        public final String number;
        public final String text;
        public final List<Punishment> punishments;

        RuleEntry(String number, String text, List<Punishment> punishments) {
            this.number = number;
            this.text = text;
            this.punishments = punishments;
        }
    }

    private static final Pattern CLAUSE_DOTTED = Pattern.compile(
            "^\\s*(?:[-*•]\\s*)?(?:§\\s*)?(\\d{1,2}(?:\\.\\d{1,2})+)[.)]?(?:\\s*[-—–]\\s+|\\s+|$)(.*)$");
    private static final Pattern CLAUSE_NUMBERED = Pattern.compile(
            "^\\s*(?:[-*•]\\s*)?(\\d{1,2})[.)]\\s+(.*)$");
    private static final Pattern NUMBER_IN_QUERY = Pattern.compile("(?<![\\d.])(\\d{1,2}\\.\\d{1,2})(?![\\d.])");
    private static final Pattern RANGE = Pattern.compile(
            "(?iu)(?:от\\s*)?(\\d{1,4})\\s*([а-яёa-z]*)\\s*(?:до|[-–—])\\s*(\\d{1,4})\\s*([а-яёa-z]+)");
    private static final Pattern PERMANENT_RANGE = Pattern.compile(
            "(?iu)(?:от\\s*)?(\\d{1,4})\\s*([а-яёa-z]*)\\s*до\\s*(?:∞|бесконечн[а-яё]*|permanent|перманент[а-яё]*|навсегда|бессрочн[а-яё]*|пожизненн[а-яё]*)(?:\\s+([а-яёa-z]+))?");
    private static final Pattern NUMBER_UNIT = Pattern.compile(
            "(?iu)(\\d{1,4})\\s*([а-яёa-z]+)");

    private static final Set<String> STOP_WORDS = new HashSet<>(List.of(
            "и", "в", "во", "на", "с", "со", "по", "за", "что", "это", "как", "не", "для", "от", "до",
            "а", "но", "или", "же", "ли", "то", "только", "через", "при", "о", "об", "у", "к", "из",
            "сколько", "дают", "дать", "какой", "какая", "какое", "какие", "каких", "каким", "если",
            "можно", "нельзя", "правило", "правила", "правил", "пункт", "пункта", "пункте", "запрещено",
            "запрещен", "запрещены", "запрещается", "наказание", "наказания", "нарушение", "нарушения",
            "случае", "случая", "игрок", "игрока", "игроку", "игроки", "сервер", "сервера", "сервере",
            "этом", "этого", "эту", "этот", "мой", "моя", "мое", "мои", "меня", "мне", "его", "ее",
            "их", "них", "них", "там", "тут", "здесь", "так", "все", "всё", "еще", "ещё", "уже",
            "про", "об", "это", "быть", "есть", "нет", "да", "ну", "вот", "вас", "вам", "вы", "мы",
            "они", "она", "он", "оно", "кто", "где", "когда", "почему", "зачем",
            "тебя", "тебе", "тобой", "твой", "твоя", "твои", "твоих", "твоего", "твою",
            "первый", "первая", "первое", "первые", "первого", "первой", "первых", "раз", "раза", "разу", "разы",
            "поймали", "поймал", "поймала", "поймать", "человек", "человека", "человеку", "человеком",
            "люди", "людей", "людям", "нарушает", "нарушают", "нарушать", "нарушил", "нарушила", "нарушили",
            "нарушитель", "нарушителя", "нарушители", "нарушения", "нарушений", "нарушениях", "нарушениям",
            "правилам", "правилах", "правилами", "правило", "правилу", "сервера", "сервере", "серверу",
            "сервером", "серверы", "проект", "проекта", "проекте", "проекту", "проектом", "проекты",
            "обязан", "обязаны", "обязана", "должен", "должны", "должна", "может", "могут", "имеет",
            "имеют", "нести", "несет", "несёт", "ответственность", "ответственности", "случай", "случая",
            "случае", "случаев", "случаях", "любой", "любая", "любое", "любые", "любых", "любом", "любую",
            "виде", "вид", "виды", "форма", "форме", "форму", "целях", "цель", "также", "который", "которая",
            "которое", "которые", "которых", "котором", "которую", "свой", "своя", "свои", "своих", "своей",
            "своего", "ваш", "ваша", "ваши", "ваших", "вашей", "вашего", "другой", "другая", "другое",
            "другие", "других", "другого", "данном", "данный", "данного", "после", "перед", "между",
            "более", "менее", "только", "либо", "кроме", "включая", "включает", "включать", "числе",
            "таких", "такой", "такая", "такое", "так", "эти", "этих", "этого", "этой", "эту", "того",
            "тому", "тем", "чем", "них", "ней", "него", "нему", "всех", "всем", "ещё", "уже", "свою",
            "новый", "новая", "новое", "новые", "новых", "может", "нужно", "сейчас", "здесь", "тут",
            "ты", "та", "то", "те", "тот", "ту", "тех", "тем", "сам", "сама", "само", "сами", "самого",
            "самой", "своё", "свою", "ему", "ей", "им", "ими", "нас", "нам", "нами", "них"));

    /** Разбирает текст правил профиля на пункты. */
    public static List<RuleEntry> parseRules(String rulesText) {
        if (rulesText == null || rulesText.isBlank()) {
            return List.of();
        }
        Map<String, StringBuilder> map = new LinkedHashMap<>();
        String current = null;
        for (String rawLine : rulesText.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                if (current != null) {
                    map.get(current).append('\n');
                }
                continue;
            }
            Matcher dotted = CLAUSE_DOTTED.matcher(rawLine);
            Matcher numbered = null;
            String number = null;
            String rest = null;
            if (dotted.matches()) {
                number = dotted.group(1);
                rest = dotted.group(2);
            } else {
                numbered = CLAUSE_NUMBERED.matcher(rawLine);
                if (numbered.matches()) {
                    number = numbered.group(1);
                    rest = numbered.group(2);
                }
            }
            if (number != null) {
                String normalized = number.endsWith(".") ? number.substring(0, number.length() - 1) : number;
                current = normalized;
                map.computeIfAbsent(current, k -> new StringBuilder()).append(rest == null ? "" : rest.trim());
            } else if (current != null) {
                StringBuilder sb = map.get(current);
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append(' ');
                }
                sb.append(line);
            }
        }
        List<RuleEntry> entries = new ArrayList<>();
        for (Map.Entry<String, StringBuilder> e : map.entrySet()) {
            String text = e.getValue().toString().trim();
            if (text.isEmpty()) {
                continue;
            }
            entries.add(new RuleEntry(e.getKey(), text, parsePunishments(text)));
        }
        return entries;
    }

    private static List<Punishment> parsePunishments(String entryText) {
        String lower = entryText.toLowerCase(Locale.ROOT);
        int marker = lower.indexOf("наказан");
        String segment;
        if (marker >= 0) {
            int colon = -1;
            for (int i = marker; i < Math.min(entryText.length(), marker + 24); i++) {
                char c = entryText.charAt(i);
                if (c == ':' || c == '-' || c == '—' || c == '–') {
                    colon = i;
                    break;
                }
            }
            segment = colon >= 0 ? entryText.substring(colon + 1) : entryText.substring(marker);
        } else {
            segment = entryText;
        }
        // Варианты наказания могут идти строками/маркерами (●, •), а также через «/», «;» или « или ».
        java.util.List<String> options = new ArrayList<>();
        boolean anyOption = false;
        for (String rawLine : segment.split("\\r?\\n")) {
            String line = rawLine.trim();
            String lowLine = line.toLowerCase(Locale.ROOT);
            if (lowLine.startsWith("запрещённое по") || lowLine.startsWith("запрещенное по")
                    || lowLine.startsWith("разрешённое по") || lowLine.startsWith("разрешенное по")) {
                break;
            }
            if (line.isEmpty()) {
                if (anyOption) {
                    break;
                }
                continue;
            }
            if (lowLine.startsWith("примечание")) {
                continue;
            }
            for (String bulletPart : line.split("[●•▪◦]")) {
                String clean = bulletPart.trim().replaceFirst("^[*\\-–—\\s]+", "").trim();
                if (clean.isEmpty()) {
                    continue;
                }
                for (String part : clean.split("(?iu)\\s*(?:/|;|\\s+или\\s+)\\s*")) {
                    String trimmed = part.trim();
                    if (!trimmed.isEmpty()) {
                        options.add(trimmed);
                        anyOption = true;
                    }
                }
            }
        }
        String fallbackType = null;
        for (String option : options) {
            String detected = detectType(option);
            if (detected != null) {
                fallbackType = detected;
                break;
            }
        }
        List<Punishment> out = new ArrayList<>();
        for (String option : options) {
            Punishment p = parsePunishmentOption(option, fallbackType);
            if (p != null) {
                out.add(p);
            }
        }
        if (out.isEmpty() && marker < 0) {
            // Если слова «Наказание» нет — пробуем весь текст как один вариант.
            Punishment p = parsePunishmentOption(entryText, fallbackType);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    private static final Pattern OPTION_LABEL = Pattern.compile(
            "^\\s*([А-Яа-яЁёA-Za-z0-9 ]{2,24}?)\\s*[-—–:]\\s*(.+)$");

    private static Punishment parsePunishmentOption(String rawOption, String fallbackType) {
        if (rawOption == null) {
            return null;
        }
        String option = rawOption.trim();
        if (option.isEmpty()) {
            return null;
        }
        String type = detectType(option);
        String condition = "";
        String work = option;
        if (type == null && fallbackType != null) {
            Matcher label = OPTION_LABEL.matcher(option);
            if (label.matches()) {
                condition = label.group(1).trim().toLowerCase(Locale.ROOT);
                work = label.group(2).trim();
                type = fallbackType;
            }
        }
        if (type == null) {
            return null;
        }
        String lower = work.toLowerCase(Locale.ROOT);
        Matcher permRange = PERMANENT_RANGE.matcher(work);
        if (permRange.find()) {
            String unit = permRange.group(2) == null || permRange.group(2).isEmpty()
                    ? permRange.group(3) : permRange.group(2);
            long min = toSeconds(parseLong(permRange.group(1)), unit);
            if (min > 0) {
                return new Punishment(type, min, Long.MAX_VALUE, false, condition);
            }
        }
        if (lower.contains("∞") || lower.contains("бесконечн") || lower.contains("перманент")
                || lower.contains("навсегда") || lower.contains("бессроч")
                || lower.contains("пожизнен") || lower.contains("permanent")) {
            return new Punishment(type, Long.MAX_VALUE, Long.MAX_VALUE, true, condition);
        }
        Matcher range = RANGE.matcher(work);
        if (range.find()) {
            long min = toSeconds(parseLong(range.group(1)), range.group(2).isEmpty() ? range.group(4) : range.group(2));
            long max = toSeconds(parseLong(range.group(3)), range.group(4));
            if (min > 0 && max > 0) {
                if (min > max) {
                    long t = min;
                    min = max;
                    max = t;
                }
                return new Punishment(type, min, max, false, condition);
            }
        }
        Matcher single = NUMBER_UNIT.matcher(work);
        while (single.find()) {
            long value = parseLong(single.group(1));
            String unit = single.group(2).toLowerCase(Locale.ROOT);
            long seconds = toSeconds(value, unit);
            if (seconds > 0) {
                return new Punishment(type, seconds, seconds, false, condition);
            }
        }
        return new Punishment(type, 0L, 0L, false, condition);
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (Exception e) {
            return -1L;
        }
    }

    private static String detectType(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (lower.contains("ip-бан") || lower.contains("ip бан") || lower.contains("ipбан")
                || lower.contains("ipban") || lower.contains("ip ban") || lower.contains("бан по ip")
                || lower.contains("бан по айпи")) {
            return "ipban";
        }
        if (lower.contains("кик") || lower.contains("kick")) {
            return "kick";
        }
        if (lower.contains("предупрежд") || lower.contains("варн") || lower.contains("warn")) {
            return "warn";
        }
        if (lower.contains("мут") || lower.contains("mute")) {
            return "mute";
        }
        if (lower.contains("бан") || lower.contains("ban")) {
            return "ban";
        }
        return null;
    }

    private static long unitSeconds(String rawUnit) {
        if (rawUnit == null) {
            return -1L;
        }
        String u = rawUnit.toLowerCase(Locale.ROOT).trim();
        if (u.isEmpty()) {
            return -1L;
        }
        if (u.startsWith("сек") || u.equals("s") || u.equals("sec")) {
            return 1L;
        }
        if (u.startsWith("мин") || u.equals("m") || u.equals("min")) {
            return 60L;
        }
        if (u.startsWith("мес") || u.equals("mo") || u.startsWith("month")) {
            return 2592000L; // 30 дней
        }
        if (u.startsWith("ч") || u.equals("h") || u.equals("hour")) {
            return 3600L;
        }
        if (u.startsWith("недел") || u.startsWith("нед") || u.equals("w") || u.equals("week")) {
            return 604800L;
        }
        if (u.startsWith("год") || u.equals("лет") || u.equals("г") || u.equals("y") || u.equals("year")) {
            return 31536000L; // 365 дней
        }
        if (u.startsWith("дн") || u.startsWith("день") || u.startsWith("дня") || u.startsWith("дней")
                || u.startsWith("сут") || u.equals("д") || u.equals("d") || u.equals("day")) {
            return 86400L;
        }
        if (u.equals("м")) {
            return 60L;
        }
        return -1L;
    }

    private static long toSeconds(long value, String unit) {
        long unitSec = unitSeconds(unit);
        if (value <= 0 || unitSec <= 0) {
            return -1L;
        }
        return value * unitSec;
    }

    /** Разбирает срок вида «8h», «30m», «7d», «30 дней», «1.5d», «1d 12h», «permanent» в секунды; -1 — не распознан. */
    static long parseDurationSeconds(String raw) {
        if (raw == null || raw.isBlank()) {
            return -1L;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.contains("∞") || s.contains("бесконечн") || s.contains("перманент") || s.contains("навсегда")
                || s.contains("бессроч") || s.contains("пожизнен") || s.contains("permanent")) {
            return Long.MAX_VALUE;
        }
        Matcher range = RANGE.matcher(s);
        if (range.find()) {
            long min = toSeconds(parseLong(range.group(1)), range.group(2).isEmpty() ? range.group(4) : range.group(2));
            long max = toSeconds(parseLong(range.group(3)), range.group(4));
            if (min > 0 && max > 0) {
                return min + (max - min) / 2;
            }
        }
        Matcher m = Pattern.compile("(?iu)(\\d+(?:[.,]\\d+)?)\\s*([а-яё]+|[a-z]+)").matcher(s);
        long total = 0L;
        while (m.find()) {
            try {
                double value = Double.parseDouble(m.group(1).replace(',', '.'));
                long unit = unitSeconds(m.group(2));
                if (unit > 0 && value > 0) {
                    total += Math.round(value * unit);
                }
            } catch (Exception ignored) {
            }
        }
        return total > 0 ? total : -1L;
    }

    static String formatDuration(long seconds) {
        if (seconds == Long.MAX_VALUE) {
            return "permanent";
        }
        if (seconds <= 0) {
            return "";
        }
        if (seconds % 86400L == 0) {
            return (seconds / 86400L) + "d";
        }
        if (seconds % 3600L == 0) {
            return (seconds / 3600L) + "h";
        }
        if (seconds % 60L == 0) {
            return (seconds / 60L) + "m";
        }
        return Math.max(1L, Math.round(seconds / 60.0)) + "m";
    }

    private static String chooseDuration(Punishment p, String modelDuration) {
        if (p == null) {
            return modelDuration == null ? "" : modelDuration.trim();
        }
        if ("kick".equals(p.type) || "warn".equals(p.type)) {
            return "";
        }
        if (p.permanent) {
            return "permanent";
        }
        if (p.minSeconds > 0 && p.maxSeconds > 0 && p.minSeconds == p.maxSeconds) {
            return formatDuration(p.minSeconds);
        }
        if (p.minSeconds > 0 && p.maxSeconds > p.minSeconds) {
            // Диапазон из правил («от 30 до 90 дней») — детерминированно берём нижнюю границу (30d).
            return formatDuration(p.minSeconds);
        }
        return modelDuration == null ? "" : modelDuration.trim();
    }

    private static boolean conditionMatches(String condition, String signalLower) {
        if (condition == null || condition.isEmpty() || signalLower == null || signalLower.isEmpty()) {
            return false;
        }
        String clean = condition.toLowerCase(Locale.ROOT).trim();
        String root = clean.length() >= 5 ? clean.substring(0, 5) : clean;
        return !root.isEmpty() && signalLower.contains(root);
    }

    private static Punishment choosePunishment(RuleEntry entry, String modelType, String signal) {
        if (entry.punishments.isEmpty()) {
            return null;
        }
        String signalLower = signal == null ? "" : signal.toLowerCase(Locale.ROOT).replace('ё', 'е');
        for (Punishment p : entry.punishments) {
            if (!p.condition.isEmpty() && conditionMatches(p.condition, signalLower)) {
                return p;
            }
        }
        String type = modelType == null ? "" : modelType.trim().toLowerCase(Locale.ROOT);
        for (Punishment p : entry.punishments) {
            if (p.condition.isEmpty() && p.type.equals(type)) {
                return p;
            }
        }
        for (Punishment p : entry.punishments) {
            if (p.condition.isEmpty()) {
                return p;
            }
        }
        if (entry.punishments.size() == 1) {
            return entry.punishments.get(0);
        }
        // Модель ошиблась с типом: берём первый вариант из правила.
        return entry.punishments.get(0);
    }

    private static String normalizeRuleNumber(String value) {
        if (value == null) {
            return "";
        }
        String s = value.trim();
        while (s.startsWith("п.") || s.startsWith("пункт") || s.startsWith("правило")) {
            s = s.substring(s.startsWith("пункт") ? 5 : (s.startsWith("правило") ? 7 : 2)).trim();
        }
        while (s.endsWith(".") || s.endsWith(")")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        Matcher m = Pattern.compile("(\\d{1,2}(?:\\.\\d{1,2})+)").matcher(s);
        return m.find() ? m.group(1) : "";
    }

    /** Настройки объединения нескольких нарушений из конфига. */
    public static final class Options {
        public final boolean combineRules;
        public final boolean sumDurations;
        public final boolean strictestType;

        public Options(boolean combineRules, boolean sumDurations, boolean strictestType) {
            this.combineRules = combineRules;
            this.sumDurations = sumDurations;
            this.strictestType = strictestType;
        }

        public static Options defaults() {
            return new Options(true, true, true);
        }

        public static Options from(FastBanConfig cfg) {
            if (cfg == null) {
                return defaults();
            }
            return new Options(cfg.combineMultiRules, cfg.sumViolationDurations, cfg.strictestViolationType);
        }
    }

    private static final class Match {
        final RuleEntry entry;
        final double score;

        Match(RuleEntry entry, double score) {
            this.entry = entry;
            this.score = score;
        }
    }

    private static final class Combined {
        final String type;
        final String duration;
        final String rule;
        final String reason;

        Combined(String type, String duration, String rule, String reason) {
            this.type = type;
            this.duration = duration;
            this.rule = rule;
            this.reason = reason;
        }
    }

    private static int severity(String type) {
        if (type == null) {
            return 0;
        }
        return switch (type.trim().toLowerCase(Locale.ROOT)) {
            case "ipban" -> 5;
            case "ban" -> 4;
            case "mute" -> 3;
            case "kick" -> 2;
            case "warn" -> 1;
            default -> 0;
        };
    }

    private static final class Term {
        final String stem;
        final List<String> groups;

        Term(String stem, List<String> groups) {
            this.stem = stem;
            this.groups = groups;
        }
    }

    /** Оценивает пункты правил по тексту запроса (IDF-веса, только пункты с наказанием) и возвращает подходящие. */
    private static List<Match> rankMatches(List<RuleEntry> entries, String query, String modelRule) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        // Пункты без распознанного наказания (общие положения, исключения) не участвуют,
        // если есть хотя бы один пункт с наказанием — иначе 1.13/1.17 лезли в каждый вердикт.
        List<RuleEntry> candidates = new ArrayList<>();
        for (RuleEntry entry : entries) {
            if (!entry.punishments.isEmpty()) {
                candidates.add(entry);
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(entries);
        }
        int n = candidates.size();
        List<List<Term>> entryTerms = new ArrayList<>(n);
        List<Set<String>> entryStems = new ArrayList<>(n);
        List<Set<String>> entryGroups = new ArrayList<>(n);
        Map<String, Integer> dfStem = new HashMap<>();
        Map<String, Integer> dfGroup = new HashMap<>();
        for (RuleEntry entry : candidates) {
            List<Term> ts = terms(entry.text);
            entryTerms.add(ts);
            Set<String> stems = new HashSet<>();
            Set<String> groups = new HashSet<>();
            for (Term t : ts) {
                if (t.stem.length() >= 2) {
                    stems.add(t.stem);
                }
                groups.addAll(t.groups);
            }
            entryStems.add(stems);
            entryGroups.add(groups);
            for (String s : stems) {
                dfStem.merge(s, 1, Integer::sum);
            }
            for (String g : groups) {
                dfGroup.merge(g, 1, Integer::sum);
            }
        }
        List<Term> queryTerms = terms(query);
        String hint = normalizeRuleNumber(modelRule);
        Set<String> explicit = new HashSet<>();
        if (query != null) {
            Matcher m = NUMBER_IN_QUERY.matcher(query);
            while (m.find()) {
                explicit.add(m.group(1));
            }
        }
        List<Match> scored = new ArrayList<>();
        double bestScore = 0.0;
        for (int i = 0; i < candidates.size(); i++) {
            RuleEntry entry = candidates.get(i);
            Set<String> stems = entryStems.get(i);
            Set<String> groups = entryGroups.get(i);
            double score = 0.0;
            for (Term qt : queryTerms) {
                double best = 0.0;
                if (qt.stem.length() >= 2 && stems.contains(qt.stem)) {
                    int df = Math.max(1, dfStem.getOrDefault(qt.stem, 1));
                    best = 1.5 * (1.0 + Math.log((double) n / df));
                }
                for (String g : qt.groups) {
                    if (groups.contains(g)) {
                        int df = Math.max(1, dfGroup.getOrDefault(g, 1));
                        best = Math.max(best, 1.2 * (1.0 + Math.log((double) n / df)));
                    }
                }
                score += best;
            }
            if (!hint.isEmpty() && hint.equals(entry.number)) {
                score += 0.4;
            }
            if (explicit.contains(entry.number)) {
                score += 5.0;
            }
            if (score > 0.0) {
                scored.add(new Match(entry, score));
            }
            if (score > bestScore) {
                bestScore = score;
            }
        }
        if (bestScore < 1.0) {
            return List.of();
        }
        double cutoff = Math.max(1.0, bestScore * 0.65);
        List<Match> out = new ArrayList<>();
        for (Match m : scored) {
            if (m.score >= cutoff) {
                out.add(m);
            }
        }
        // Не больше трёх пунктов за раз, самые сильные; затем возвращаем порядок правил.
        if (out.size() > 3) {
            out.sort((a, b) -> Double.compare(b.score, a.score));
            out = new ArrayList<>(out.subList(0, 3));
            out.sort((a, b) -> Integer.compare(candidates.indexOf(a.entry), candidates.indexOf(b.entry)));
        }
        return out;
    }

    private static Match bestMatch(List<Match> ranked) {
        Match best = null;
        for (Match m : ranked) {
            if (best == null || m.score > best.score) {
                best = m;
            }
        }
        return best;
    }

    private static List<RuleEntry> selectEntries(List<Match> ranked, boolean combineRules) {
        if (ranked == null || ranked.isEmpty()) {
            return List.of();
        }
        if (!combineRules || ranked.size() == 1) {
            Match best = bestMatch(ranked);
            return List.of(best.entry);
        }
        List<RuleEntry> out = new ArrayList<>(ranked.size());
        for (Match m : ranked) {
            out.add(m.entry);
        }
        return out;
    }

    private static String joinNumbers(List<RuleEntry> entries) {
        StringBuilder sb = new StringBuilder();
        for (RuleEntry entry : entries) {
            if (sb.length() > 0) {
                sb.append('+');
            }
            sb.append(entry.number);
        }
        return sb.toString();
    }

    private static Punishment primaryByType(List<Punishment> punishments, String type) {
        Punishment first = null;
        for (Punishment p : punishments) {
            if (p == null) {
                continue;
            }
            if (first == null) {
                first = p;
            }
            if (type != null && p.type.equalsIgnoreCase(type.trim())) {
                return p;
            }
        }
        return first;
    }

    private static Combined combine(List<RuleEntry> selected, String modelType, String modelDuration,
                                    String modelReason, Options opt, String signal) {
        String rule = joinNumbers(selected);
        if (selected.size() == 1) {
            RuleEntry entry = selected.get(0);
            Punishment p = choosePunishment(entry, modelType, signal);
            String type = p != null ? p.type : (modelType == null ? "" : modelType);
            String duration = p != null ? chooseDuration(p, modelDuration)
                    : (modelDuration == null ? "" : modelDuration.trim());
            return new Combined(type, duration, rule, modelReason == null ? "" : modelReason.trim());
        }
        List<Punishment> punishments = new ArrayList<>();
        for (RuleEntry entry : selected) {
            punishments.add(choosePunishment(entry, modelType, signal));
        }
        String finalType;
        if (opt.strictestType) {
            String strictest = null;
            int bestSev = -1;
            for (Punishment p : punishments) {
                if (p == null) {
                    continue;
                }
                int sev = severity(p.type);
                if (sev > bestSev) {
                    bestSev = sev;
                    strictest = p.type;
                }
            }
            finalType = strictest != null ? strictest : (modelType == null ? "" : modelType);
        } else {
            String preferred = null;
            Punishment first = null;
            for (Punishment p : punishments) {
                if (p == null) {
                    continue;
                }
                if (first == null) {
                    first = p;
                }
                if (modelType != null && p.type.equalsIgnoreCase(modelType.trim())) {
                    preferred = p.type;
                    break;
                }
            }
            finalType = preferred != null ? preferred : (first != null ? first.type : (modelType == null ? "" : modelType));
        }
        String duration;
        if (opt.sumDurations) {
            boolean permanent = false;
            boolean any = false;
            long total = 0L;
            for (Punishment p : punishments) {
                if (p == null) {
                    continue;
                }
                String d = chooseDuration(p, "");
                if (d.isEmpty()) {
                    continue;
                }
                long sec = parseDurationSeconds(d);
                if (d.toLowerCase(Locale.ROOT).contains("permanent") || sec == Long.MAX_VALUE) {
                    permanent = true;
                    any = true;
                } else if (sec > 0) {
                    total += sec;
                    any = true;
                }
            }
            if (permanent) {
                duration = "permanent";
            } else if (any) {
                duration = formatDuration(total);
            } else {
                duration = chooseDuration(primaryByType(punishments, finalType), modelDuration);
            }
        } else {
            duration = chooseDuration(primaryByType(punishments, finalType), modelDuration);
        }
        String reason = modelReason == null ? "" : modelReason.trim();
        if (reason.isEmpty()) {
            reason = rule;
        } else if (!reason.contains(rule)) {
            reason = reason + " (" + rule + ")";
        }
        return new Combined(finalType, duration, rule, reason);
    }

    /** Применяет детерминированный матчер к вердикту проверки сообщения. */
    public static GroqResult applyAnalysis(GroqResult result, ServerProfile profile, String targetLine) {
        return applyAnalysis(result, profile, targetLine, Options.defaults());
    }

    public static GroqResult applyAnalysis(GroqResult result, ServerProfile profile, String targetLine,
                                           Options options) {
        if (result == null || !result.violation() || profile == null || targetLine == null || targetLine.isBlank()) {
            return result;
        }
        List<RuleEntry> entries = parseRules(profile.rulesText);
        if (entries.isEmpty()) {
            return result;
        }
        Options opt = options == null ? Options.defaults() : options;
        List<Match> ranked = rankMatches(entries, targetLine, result.rule());
        if (ranked.isEmpty()) {
            // Пункт от модели не существует в правилах — не показываем выдуманный номер.
            if (!containsRule(entries, result.rule())) {
                return new GroqResult(true, result.nick(), result.type(), result.duration(), "",
                        result.triggers(), result.reason(), result.command(), result.explain());
            }
            return result;
        }
        List<RuleEntry> selected = selectEntries(ranked, opt.combineRules);
        // Условие варианта наказания (например, «Признание - 20 дней») проверяем только по самому
        // сообщению нарушителя, а не по пояснению модели: иначе «обнаружены читы» превращалось в признание.
        Combined combined = combine(selected, result.normalizedType(), result.duration(), result.reason(),
                opt, targetLine);
        return new GroqResult(true, result.nick(), combined.type, combined.duration, combined.rule,
                result.triggers(), combined.reason, result.command(), result.explain());
    }

    /** Применяет детерминированный матчер к ответу на вопрос по правилам. */
    public static AskResult applyAsk(AskResult result, ServerProfile profile, List<AiTurn> history, String question) {
        return applyAsk(result, profile, history, question, Options.defaults());
    }

    public static AskResult applyAsk(AskResult result, ServerProfile profile, List<AiTurn> history,
                                     String question, Options options) {
        if (result == null || profile == null || question == null || question.isBlank()) {
            return result;
        }
        boolean clarification = result.needClarification();
        if (!clarification && !result.hasPunishment()) {
            return result;
        }
        List<RuleEntry> entries = parseRules(profile.rulesText);
        if (entries.isEmpty()) {
            return result;
        }
        Options opt = options == null ? Options.defaults() : options;
        StringBuilder query = new StringBuilder(question);
        if (history != null) {
            int from = Math.max(0, history.size() - 4);
            for (int i = from; i < history.size(); i++) {
                AiTurn turn = history.get(i);
                if (turn != null && turn.isUser() && turn.text() != null && !turn.text().isBlank()) {
                    query.append(' ').append(turn.text());
                }
            }
        }
        List<Match> ranked = rankMatches(entries, query.toString(), result.rule());
        if (clarification) {
            // Если правило прямо называет предмет вопроса (например, No Mining Cooldown),
            // не просим уточнение, а сразу отвечаем по найденному пункту.
            Match best = bestMatch(ranked);
            if (best == null || best.score < 1.0) {
                return result;
            }
            List<RuleEntry> selected = selectEntries(ranked, opt.combineRules);
            Combined combined = combine(selected, "none", "", "", opt, query.toString());
            String answer = selected.size() > 1
                    ? Lang.tr("Это прямо указано в правилах (пункты ") + combined.rule + ")."
                    : Lang.tr("Это прямо указано в правилах (пункт ") + combined.rule + ").";
            return new AskResult(false, "", answer, combined.type, combined.duration, combined.rule, "");
        }
        if (ranked.isEmpty()) {
            if (!containsRule(entries, result.rule())) {
                return new AskResult(false, result.question(), result.answer(), result.action(), result.duration(),
                        "", result.reason());
            }
            return result;
        }
        List<RuleEntry> selected = selectEntries(ranked, opt.combineRules);
        Combined combined = combine(selected, result.action(), result.duration(), result.reason(), opt,
                query.toString());
        return new AskResult(false, result.question(), result.answer(), combined.type, combined.duration,
                combined.rule, combined.reason);
    }

    /** Описание каждого пункта из строки вида «3.1+4.8» для вывода в чат отдельными строками. */
    public static List<String> describeRules(String ruleNumbers, String rulesText) {
        if (ruleNumbers == null || ruleNumbers.isBlank() || rulesText == null || rulesText.isBlank()) {
            return List.of();
        }
        List<RuleEntry> entries = parseRules(rulesText);
        List<String> out = new ArrayList<>();
        for (String part : ruleNumbers.split("\\+")) {
            String number = normalizeRuleNumber(part);
            if (number.isEmpty()) {
                continue;
            }
            for (RuleEntry entry : entries) {
                if (entry.number.equals(number)) {
                    out.add(Lang.tr("Пункт ") + entry.number + ": " + ruleSummary(entry.text));
                    break;
                }
            }
        }
        return out;
    }

    /** Короткое описание пункта правил без блока «Наказание». */
    public static String ruleSummary(String text) {
        if (text == null) {
            return "";
        }
        String s = text.trim();
        String lower = s.toLowerCase(Locale.ROOT);
        for (String marker : new String[]{"наказание", "примечание"}) {
            int idx = lower.indexOf(marker);
            if (idx > 0) {
                s = s.substring(0, idx).trim();
                break;
            }
        }
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > 180) {
            int cut = s.lastIndexOf(' ', 180);
            s = s.substring(0, cut > 80 ? cut : 180).trim() + "…";
        }
        return s;
    }

    private static boolean containsRule(List<RuleEntry> entries, String rule) {
        String normalized = normalizeRuleNumber(rule);
        if (normalized.isEmpty()) {
            return false;
        }
        for (RuleEntry entry : entries) {
            if (entry.number.equals(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static List<Term> terms(String text) {
        List<Term> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return out;
        }
        String lower = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        Matcher m = Pattern.compile("[a-zа-я0-9]+").matcher(lower);
        while (m.find()) {
            String token = m.group();
            if (token.length() < 2 || token.chars().allMatch(Character::isDigit)) {
                continue;
            }
            if (STOP_WORDS.contains(token)) {
                continue;
            }
            String stem = stem(token);
            List<String> groups = groupsOf(token);
            if (stem.length() >= 2 || !groups.isEmpty()) {
                out.add(new Term(stem, groups));
            }
        }
        return out;
    }

    private static String stem(String word) {
        String w = word;
        String[] endings = {
                "иями", "ениями", "ого", "его", "ому", "ему", "ыми", "ими", "ую", "юю",
                "ая", "яя", "ое", "ее", "ые", "ие", "ый", "ий", "ой", "ей", "ов", "ев",
                "ии", "ия", "ию", "ией", "иям", "иях", "ием", "ам", "ям", "ах", "ях",
                "ем", "ом", "им", "ым", "ет", "ит", "ут", "ют", "ат", "ят", "ешь", "ишь",
                "ете", "ите", "ать", "ять", "ить", "еть", "уть", "ть", "ться", "тся",
                "ся", "сь", "ла", "ло", "ли", "л", "а", "я", "о", "е", "ы", "и", "у", "ю", "ь", "й"
        };
        for (String ending : endings) {
            if (w.length() - ending.length() >= 3 && w.endsWith(ending)) {
                return w.substring(0, w.length() - ending.length());
            }
        }
        return w;
    }

    private static boolean isCheatToken(String token) {
        if (token.equals("чит") || token.equals("чита") || token.startsWith("читы")
                || token.startsWith("читов") || token.startsWith("читам") || token.startsWith("читах")
                || token.startsWith("чите") || token.startsWith("читер") || token.startsWith("читк")
                || token.startsWith("чито")) {
            return true;
        }
        return token.startsWith("хацк") || token.startsWith("хак")
                || token.startsWith("xray") || token.startsWith("ксер") || token.startsWith("рентген")
                || token.startsWith("fly") || token.startsWith("флай") || token.startsWith("полет")
                || token.startsWith("killaura") || token.startsWith("киллаур") || token.startsWith("aim")
                || token.startsWith("аим") || token.startsWith("autoclick") || token.startsWith("макрос")
                || token.startsWith("speed") || token.startsWith("спид") || token.startsWith("scaffold")
                || token.startsWith("reach") || token.startsWith("esp") || token.startsWith("wallhack")
                || token.startsWith("валлхак") || token.equals("вх") || token.startsWith("инжект")
                || token.startsWith("эксплойт") || token.startsWith("багоюз") || token.startsWith("nuker")
                || token.startsWith("tracers") || token.startsWith("timer");
    }

    private static List<String> groupsOf(String token) {
        List<String> groups = new ArrayList<>(2);
        if (isCheatToken(token)) {
            groups.add("cheat");
        }
        if (token.startsWith("администрац") || token.startsWith("админ") || token.startsWith("модер")
                || token.startsWith("жалоб") || token.startsWith("жалов")
                || (token.startsWith("спор") && !token.startsWith("спорт"))
                || token.startsWith("разбирательств")
                || token.startsWith("тикет") || token.startsWith("обсужден")) {
            groups.add("admin");
        }
        if (token.startsWith("оскорб") || token.equals("мат") || token.startsWith("маты")
                || token.startsWith("матерн") || token.startsWith("матюк") || token.startsWith("ругательств")
                || token.startsWith("токсич") || token.startsWith("дурак") || token.startsWith("дура")
                || token.startsWith("идиот") || token.startsWith("дебил") || token.startsWith("туп")
                || token.startsWith("лох") || token.startsWith("чмо") || token.startsWith("хамств")
                || token.startsWith("унижен") || token.startsWith("быдл") || token.startsWith("жирн")
                || token.startsWith("урод") || token.startsWith("страшн") || token.startsWith("позор")
                || token.startsWith("шлюх") || token.startsWith("проститут") || token.startsWith("сук")
                || token.startsWith("бля") || token.startsWith("пизд") || token.startsWith("хуй")
                || token.startsWith("хуе") || token.startsWith("хуё") || token.startsWith("гандон")
                || token.startsWith("мраз") || token.startsWith("тварь") || token.startsWith("сволоч")
                || token.startsWith("кретин") || token.startsWith("даун") || token.startsWith("придур")
                || token.startsWith("плох")
                || token.startsWith("еб") || token.startsWith("еба") || token.startsWith("нах")) {
            groups.add("insult");
        }
        if (token.startsWith("мам") || token.startsWith("мать")
                || (token.startsWith("матер") && !token.startsWith("материал") && !token.startsWith("материк"))
                || token.startsWith("пап") || token.startsWith("отц") || token.startsWith("отец")
                || token.startsWith("родствен") || token.startsWith("родн") || token.startsWith("близк")
                || token.startsWith("сестр") || (token.startsWith("брат") && !token.startsWith("брать"))
                || token.startsWith("бабушк")
                || token.startsWith("дедушк") || token.startsWith("семь") || token.startsWith("жен")
                || token.startsWith("муж") || token.startsWith("ребен") || token.startsWith("дет")
                || token.startsWith("дочь") || token.startsWith("сын") || token.startsWith("тет")
                || token.startsWith("дяд")) {
            groups.add("family");
        }
        if (token.startsWith("реклам") || token.startsWith("ютуб") || token.startsWith("ютюб")
                || token.startsWith("телеграм") || token.startsWith("дискорд") || token.startsWith("ссылк")
                || token.startsWith("приглаш") || token.startsWith("агитац") || token.startsWith("промо")) {
            groups.add("ads");
        }
        if (token.startsWith("спам") || token.startsWith("флуд") || token.startsWith("капс")
                || token.startsWith("флудит") || token.startsWith("спамит")) {
            groups.add("spam");
        }
        return groups;
    }
}
