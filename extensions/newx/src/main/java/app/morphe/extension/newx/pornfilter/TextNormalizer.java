package app.morphe.extension.newx.pornfilter;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Produces the normalised views the keyword matcher scans. Every view is lower-case, NFKC, has
 * separators collapsed to single spaces and is wrapped in one leading and one trailing space, so a
 * word boundary is simply a space. Views differ in how aggressively they undo obfuscation:
 * diacritic folding, elongation target (1 or 2 letters), alternative leetspeak mapping and
 * spaced-out-letter squeezing. Most natural text collapses to one or two distinct views.
 */
public final class TextNormalizer {
    /** A normalised rendering of the input. {@code folded} marks diacritics-stripped views. */
    public static final class View {
        public final String text;
        public final boolean folded;

        View(String text, boolean folded) {
            this.text = text;
            this.folded = folded;
        }
    }

    private static final Pattern INVISIBLE = Pattern.compile("[\\u00AD\\u0307\\u0640\\u064B-\\u065F\\u0670\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\uFEFF\\uFE0E\\uFE0F]");
    private static final Map<Character, Character> LOOKALIKE = new LinkedHashMap<>();
    private static final Map<Character, String> LATIN_SPECIAL = new LinkedHashMap<>();

    static {
        String cyr = "\u0430a\u0441c\u0435e\u043Eo\u0440p\u0445x\u0443y\u0456i\u0458j\u0455s\u04BBh\u043Ak\u043Cm\u0442t\u043Dh\u0432b\u0501d\u04CFl";
        for (int i = 0; i < cyr.length(); i += 2) LOOKALIKE.put(cyr.charAt(i), cyr.charAt(i + 1));
        String grk = "\u03B1a\u03B5e\u03B9i\u03BAk\u03BDv\u03BFo\u03C1p\u03C4t\u03C5u\u03C7x";
        for (int i = 0; i < grk.length(); i += 2) LOOKALIKE.put(grk.charAt(i), grk.charAt(i + 1));
        LATIN_SPECIAL.put('\u00DF', "ss");
        LATIN_SPECIAL.put('\u00F8', "o");
        LATIN_SPECIAL.put('\u0111', "d");
        LATIN_SPECIAL.put('\u0142', "l");
        LATIN_SPECIAL.put('\u00E6', "ae");
        LATIN_SPECIAL.put('\u0153', "oe");
        LATIN_SPECIAL.put('\u0131', "i");
    }

    private TextNormalizer() {}

    /** Distinct normalised views of {@code raw}, preserving-diacritics views first. */
    public static List<View> views(String raw) {
        List<View> out = new ArrayList<>(4);
        if (raw == null || raw.isEmpty()) return out;
        List<String> seen = new ArrayList<>(16);
        for (int fold = 0; fold < 2; fold++) {
            for (int elong = 2; elong >= 1; elong--) {
                for (int alt = 0; alt < 2; alt++) {
                    for (int squeeze = 0; squeeze < 2; squeeze++) {
                        String v = build(raw, fold == 1, elong, alt == 1, squeeze == 1);
                        String key = fold + "|" + v;
                        if (v.length() > 2 && !seen.contains(key)) {
                            seen.add(key);
                            out.add(new View(v, fold == 1));
                        }
                    }
                }
            }
        }
        return out;
    }

    /** Canonical form of a bundled entry: same leet/punctuation mapping as the text views, diacritics preserved. */
    public static String normalizeEntry(String entry) {
        if (entry == null) return "";
        String s = Normalizer.normalize(entry, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        s = INVISIBLE.matcher(s).replaceAll("");
        // Same run-collapse as the text views (elongation target 2), so entries such as "xxx" stay matchable.
        return collapseSpaces(collapseRuns(leetAndPunctuation(s, false), 2));
    }

    /** True if the string contains a letter from a script written without (or with particle-attached) word spaces. */
    static boolean hasNoSpaceScript(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            Character.UnicodeScript sc = Character.UnicodeScript.of(cp);
            if (sc == Character.UnicodeScript.HAN || sc == Character.UnicodeScript.HIRAGANA
                    || sc == Character.UnicodeScript.KATAKANA || sc == Character.UnicodeScript.THAI
                    || sc == Character.UnicodeScript.HANGUL) {
                return true;
            }
        }
        return false;
    }

    static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 0x7F) return false;
        return true;
    }

    private static String build(String raw, boolean fold, int elong, boolean alt, boolean squeeze) {
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        s = INVISIBLE.matcher(s).replaceAll("");
        if (fold) s = foldLatin(s);
        s = foldMixedScript(s);
        s = leetAndPunctuation(s, alt);
        if (squeeze) s = squeezeSingles(s);
        s = collapseRuns(s, elong);
        return " " + collapseSpaces(s) + " ";
    }

    private static String foldLatin(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            String special = LATIN_SPECIAL.get(c);
            if (special != null) {
                sb.append(special);
            } else if ((c >= '\u00C0' && c <= '\u024F') || (c >= '\u1E00' && c <= '\u1EFF')) {
                String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
                sb.append(d.charAt(0));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Maps Cyrillic/Greek look-alikes to Latin, but only inside tokens that already contain Latin letters. */
    private static String foldMixedScript(String s) {
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        int n = s.length();
        while (i < n) {
            if (Character.isWhitespace(s.charAt(i))) {
                out.append(s.charAt(i++));
                continue;
            }
            int j = i;
            boolean latin = false;
            boolean lookalike = false;
            while (j < n && !Character.isWhitespace(s.charAt(j))) {
                char c = s.charAt(j);
                if (c >= 'a' && c <= 'z') latin = true;
                if (LOOKALIKE.containsKey(c)) lookalike = true;
                j++;
            }
            for (int k = i; k < j; k++) {
                char c = s.charAt(k);
                Character m = (latin && lookalike) ? LOOKALIKE.get(c) : null;
                out.append(m != null ? m : c);
            }
            i = j;
        }
        return out.toString();
    }

    private static char leetDigit(char c, boolean alt) {
        switch (c) {
            case '0': return 'o';
            case '1': return alt ? 'l' : 'i';
            case '3': return 'e';
            case '4': return 'a';
            case '5': return 's';
            case '7': return 't';
            case '8': return 'b';
            case '9': return 'g';
            default: return 0;
        }
    }

    private static char leetSymbol(char c, boolean alt) {
        switch (c) {
            case '@': return 'a';
            case '$': return 's';
            case '!': return alt ? 'l' : 'i';
            case '+': return 't';
            case '|': return alt ? 'l' : 'i';
            default: return 0;
        }
    }

    /** For each UTF-16 index: does its maximal letter/digit run contain at least one letter? */
    private static boolean[] mixedTokens(String s) {
        int n = s.length();
        boolean[] mixed = new boolean[n];
        int i = 0;
        while (i < n) {
            if (!Character.isLetterOrDigit(s.charAt(i))) {
                i++;
                continue;
            }
            int j = i;
            boolean hasLetter = false;
            while (j < n && Character.isLetterOrDigit(s.charAt(j))) {
                if (Character.isLetter(s.charAt(j))) hasLetter = true;
                j++;
            }
            for (int k = i; k < j; k++) mixed[k] = hasLetter;
            i = j;
        }
        return mixed;
    }

    private static String leetAndPunctuation(String s, boolean alt) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        int n = s.length();
        boolean[] mixed = mixedTokens(s);
        for (int i = 0; i < n; ) {
            int cp = s.codePointAt(i);
            int len = Character.charCount(cp);
            char prev = i > 0 ? s.charAt(i - 1) : ' ';
            char next = i + len < n ? s.charAt(i + len) : ' ';
            boolean prevAlnum = Character.isLetterOrDigit(prev);
            boolean nextAlnum = Character.isLetterOrDigit(next);
            if (Character.isLetter(cp) || isMark(cp)) {
                sb.appendCodePoint(cp);
            } else if (Character.isDigit(cp)) {
                char m = cp < 128 ? leetDigit((char) cp, alt) : 0;
                sb.append(m != 0 && mixed[i] ? m : (char) cp);
            } else if (cp < 128 && leetSymbol((char) cp, alt) != 0) {
                char m = leetSymbol((char) cp, alt);
                char c = (char) cp;
                if (prevAlnum && nextAlnum) {
                    sb.append(m);
                } else if (c == '$' && !prevAlnum && Character.isLetter(next)) {
                    sb.append(m);
                } else if (c == '@' && !prevAlnum && Character.isLetter(next)) {
                    sb.append(alt ? m : ' '); // leading @ is normally a mention
                } else {
                    sb.append(' ');
                }
            } else if (isSymbolEmoji(cp)) {
                sb.append(' ').appendCodePoint(cp).append(' ');
            } else {
                sb.append(' ');
            }
            i += len;
        }
        return sb.toString();
    }

    private static String squeezeSingles(String s) {
        String[] tokens = collapseSpaces(s).split(" ");
        StringBuilder out = new StringBuilder(s.length());
        int i = 0;
        while (i < tokens.length) {
            int j = i;
            while (j < tokens.length && isSingleLetterOrDigit(tokens[j])) j++;
            if (j - i >= 3) {
                for (int k = i; k < j; k++) out.append(tokens[k]);
                out.append(' ');
                i = j;
            } else {
                out.append(tokens[i]).append(' ');
                i++;
            }
        }
        return out.toString();
    }

    private static boolean isSingleLetterOrDigit(String t) {
        if (t.isEmpty() || t.codePointCount(0, t.length()) != 1) return false;
        return Character.isLetterOrDigit(t.codePointAt(0));
    }

    private static String collapseRuns(String s, int target) {
        StringBuilder sb = new StringBuilder(s.length());
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            int j = i + 1;
            while (j < n && s.charAt(j) == c) j++;
            int run = j - i;
            int keep = (Character.isLetter(c) && run >= 3) ? target : run;
            for (int k = 0; k < keep; k++) sb.append(c);
            i = j;
        }
        return sb.toString();
    }

    private static String collapseSpaces(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean space = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!space) sb.append(' ');
                space = true;
            } else {
                sb.append(c);
                space = false;
            }
        }
        int len = sb.length();
        if (len > 0 && sb.charAt(len - 1) == ' ') sb.setLength(len - 1);
        return sb.toString();
    }

    private static boolean isMark(int cp) {
        int t = Character.getType(cp);
        return t == Character.NON_SPACING_MARK || t == Character.COMBINING_SPACING_MARK || t == Character.ENCLOSING_MARK;
    }

    private static boolean isSymbolEmoji(int cp) {
        return Character.getType(cp) == Character.OTHER_SYMBOL;
    }
}
