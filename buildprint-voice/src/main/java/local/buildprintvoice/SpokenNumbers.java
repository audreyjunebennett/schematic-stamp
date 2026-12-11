package local.buildprintvoice;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns spoken numbers inside a phrase into digits so "calm mountain three",
 * "calm mountain number 3" and "lemon bridge one hundred and sixty two" match
 * the catalog names "calm mountain 3" and "lemon bridge 162".
 *
 * Pure Java (no Minecraft types) so it can be compiled and checked on its own.
 */
final class SpokenNumbers {
    private static final List<String> UNITS = List.of("zero", "one", "two", "three", "four", "five", "six",
            "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen");
    private static final List<String> TENS = List.of("", "", "twenty", "thirty", "forty", "fifty", "sixty",
            "seventy", "eighty", "ninety");

    private SpokenNumbers() {}

    /** Replace each run of number words with digits; drop a "number"/"no" filler before a number. */
    static String digits(String phrase) {
        String[] words = phrase.strip().split(" +");
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < words.length) {
            int[] parsed = parse(words, i);
            if (parsed != null) {
                if (!out.isEmpty() && (out.getLast().equals("number") || out.getLast().equals("no"))) out.removeLast();
                out.add(Integer.toString(parsed[0]));
                i = parsed[1];
            } else {
                out.add(words[i]);
                i++;
            }
        }
        return String.join(" ", out);
    }

    /** Parse a number starting at words[start]; returns {value, nextIndex} or null. */
    private static int[] parse(String[] words, int start) {
        int i = start;
        if (i < words.length && words[i].matches("[0-9]{1,4}")) return new int[] {Integer.parseInt(words[i]), i + 1};
        int value = 0;
        boolean any = false;
        // hundreds: "one hundred (and)"
        if (i + 1 < words.length && unit(words[i]) > 0 && unit(words[i]) < 10 && words[i + 1].equals("hundred")) {
            value = unit(words[i]) * 100;
            i += 2;
            any = true;
            if (i < words.length && words[i].equals("and")) {
                if (i + 1 < words.length && (unit(words[i + 1]) >= 0 || TENS.indexOf(words[i + 1]) >= 2)) i++;
            }
        }
        if (i < words.length && TENS.indexOf(words[i]) >= 2) {
            value += TENS.indexOf(words[i]) * 10;
            i++;
            any = true;
            if (i < words.length && unit(words[i]) > 0 && unit(words[i]) < 10) {
                value += unit(words[i]);
                i++;
            }
        } else if (i < words.length && unit(words[i]) >= 0) {
            value += unit(words[i]);
            i++;
            any = true;
        }
        return any ? new int[] {value, i} : null;
    }

    private static int unit(String word) {
        return switch (word) {
            case "won" -> 1;
            case "to", "too" -> -1; // too ambiguous inside names ("to" the tower); only digits/words count
            default -> UNITS.indexOf(word);
        };
    }

    /** Name without a trailing variant number: "calm mountain 3" -> "calm mountain". */
    static String family(String name) {
        return name.replaceFirst(" [0-9]+$", "");
    }

    static void check(String spoken, String expected) {
        String got = digits(spoken);
        if (!got.equals(expected)) throw new IllegalStateException("'" + spoken + "' -> '" + got + "', expected '" + expected + "'");
    }

    /** Self-test: java SpokenNumbers.java */
    public static void main(String[] args) {
        check("calm mountain three", "calm mountain 3");
        check("calm mountain 3", "calm mountain 3");
        check("calm mountain number three", "calm mountain 3");
        check("calm mountain number 12", "calm mountain 12");
        check("lemon bridge one hundred sixty two", "lemon bridge 162");
        check("lemon bridge one hundred and sixty two", "lemon bridge 162");
        check("lemon bridge one hundred", "lemon bridge 100");
        check("dancing candle forty two", "dancing candle 42");
        check("dancing candle twenty", "dancing candle 20");
        check("dancing candle eleven", "dancing candle 11");
        check("japanese house dancing candle seven", "japanese house dancing candle 7");
        check("dancing candle", "dancing candle");
        check("brave orca", "brave orca");
        if (!family("calm mountain 3").equals("calm mountain")) throw new IllegalStateException("family");
        if (!family("brave orca").equals("brave orca")) throw new IllegalStateException("family plain");
        System.out.println("SpokenNumbers OK");
    }
}
