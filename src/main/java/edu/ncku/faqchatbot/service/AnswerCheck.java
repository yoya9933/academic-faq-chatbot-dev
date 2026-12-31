package edu.ncku.faqchatbot.service;

import edu.ncku.faqchatbot.model.SourceReference;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Decides, without a model, whether a model's wording stays within the records it was given. Being too strict is
 * safe: the student then sees the official text instead.
 */
final class AnswerCheck {

    // 34 recorded answers: made-up ones shared about 20% of their wording with the records, correct ones 40% and up.
    private static final double MIN_SHARED_WORDING = 0.35d;
    private static final String UNITS = "個?學期|學年|年級|年|個?月|日|個?工作天|天|週|小時|學分|元|份|張|次|門|名|號|%";
    private static final Pattern QUANTITY = Pattern.compile("\\d+(?:\\.\\d+)?(?:" + UNITS + ")?");
    private static final Pattern CHINESE_NUMBER = Pattern.compile("[一二兩三四五六七八九](?=" + UNITS + "|分之)");
    private static final Pattern LIST_NUMBER = Pattern.compile("(?m)^\\s*\\d+[.、)）]\\s*");
    private static final Pattern ASKS_QUANTITY = Pattern.compile("幾|多少|多久");
    // plain() has already turned 三分之一 into 3分之一 and 一張 into 1張.
    private static final Pattern STATES_QUANTITY = Pattern.compile("\\d|免費|不限");
    private static final Pattern FORBIDS = Pattern.compile("不可以|不能|不得");
    private static final Pattern RESTRICTS =
            Pattern.compile("不可|不能|不得|無法|不予|不提供|不開放|不接受|不受理|不含|不列入|僅限|只能|為限|除外");

    private AnswerCheck() {
    }

    static boolean isSupported(String reply, String question, List<SourceReference> sources) {
        String records = plain(sources.stream().map(source -> source.question() + "。" + source.answer())
                .collect(Collectors.joining("。")));
        String answer = plain(LIST_NUMBER.matcher(reply).replaceAll(""));
        String known = records + "。" + plain(question);
        return quantitiesAreQuoted(answer, plain(question), sources)
                && (!ASKS_QUANTITY.matcher(question).find() || STATES_QUANTITY.matcher(answer).find())
                && (!FORBIDS.matcher(answer).find() || RESTRICTS.matcher(records).find())
                && !contradicts(answer, plain(sources.getFirst().answer()))
                && sharedWording(answer, known) >= MIN_SHARED_WORDING;
    }

    /** Numbers of one sentence must come from one record: two records mixed together make a new, false rule. */
    private static boolean quantitiesAreQuoted(String answer, String question, List<SourceReference> sources) {
        return Pattern.compile("[。；！？]").splitAsStream(answer).allMatch(sentence -> sources.stream()
                .map(source -> plain(source.question() + "。" + source.answer()) + "。" + question)
                .anyMatch(record -> QUANTITY.matcher(sentence).results().allMatch(quantity -> states(record, quantity.group()))));
    }

    /** 1月 is not stated by 11月, nor 20 by 200. */
    private static boolean states(String known, String quantity) {
        String end = Character.isDigit(quantity.charAt(quantity.length() - 1)) ? "(?!\\d)" : "";
        return Pattern.compile("(?<!\\d)" + Pattern.quote(quantity) + end).matcher(known).find();
    }

    private static boolean contradicts(String answer, String official) {
        return answer.startsWith("可以") && official.startsWith("不可以")
                || answer.startsWith("不可以") && official.startsWith("可以");
    }

    private static double sharedWording(String answer, String known) {
        String words = answer.replaceAll("[^\\p{L}\\p{N}]", "");
        String knownWords = known.replaceAll("[^\\p{L}\\p{N}]", "");
        return words.length() < 2 ? 0 : IntStream.range(0, words.length() - 1)
                .filter(i -> knownWords.contains(words.substring(i, i + 2)))
                .count() / (double) (words.length() - 1);
    }

    /** 兩個學期 and 2 個學期 become the same text; 2 學年 stays different. */
    private static String plain(String text) {
        return CHINESE_NUMBER.matcher(text.replaceAll("[\\s,]", ""))
                .replaceAll(number -> String.valueOf("零一二三四五六七八九".indexOf(number.group().replace('兩', '二'))));
    }
}
