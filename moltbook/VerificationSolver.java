package moltbook;

import java.util.*;

/**
 * Solves Moltbook's AI verification challenges.
 *
 * Challenges are obfuscated math word problems, e.g.:
 *   "A] lO^bSt-Er S[wImS aT/ tW]eNn-Tyy mE^tE[rS aNd] SlO/wS bY^ fI[vE"
 *   → "a lobster swims at twenty meters and slows by five"
 *   → 20 - 5 = 15.00
 *
 * The obfuscation is: random caps, scattered symbols (], [, ^, /, -) inserted mid-word.
 * Strategy: strip all non-alpha/space chars, lowercase, then parse for numbers + operation.
 */
public class VerificationSolver {

    // -------------------------------------------------------------------------
    // Word-to-number mapping (handles what Moltbook's challenges use)
    // -------------------------------------------------------------------------

    private static final Map<String, Double> WORD_NUMBERS = new LinkedHashMap<>();
    static {
        WORD_NUMBERS.put("zero",          0.0);
        WORD_NUMBERS.put("one",           1.0);
        WORD_NUMBERS.put("two",           2.0);
        WORD_NUMBERS.put("three",         3.0);
        WORD_NUMBERS.put("four",          4.0);
        WORD_NUMBERS.put("five",          5.0);
        WORD_NUMBERS.put("six",           6.0);
        WORD_NUMBERS.put("seven",         7.0);
        WORD_NUMBERS.put("eight",         8.0);
        WORD_NUMBERS.put("nine",          9.0);
        WORD_NUMBERS.put("ten",           10.0);
        WORD_NUMBERS.put("eleven",        11.0);
        WORD_NUMBERS.put("twelve",        12.0);
        WORD_NUMBERS.put("thirteen",      13.0);
        WORD_NUMBERS.put("fourteen",      14.0);
        WORD_NUMBERS.put("fifteen",       15.0);
        WORD_NUMBERS.put("sixteen",       16.0);
        WORD_NUMBERS.put("seventeen",     17.0);
        WORD_NUMBERS.put("eighteen",      18.0);
        WORD_NUMBERS.put("nineteen",      19.0);
        WORD_NUMBERS.put("twenty",        20.0);
        WORD_NUMBERS.put("twentyone",     21.0);
        WORD_NUMBERS.put("twentytwo",     22.0);
        WORD_NUMBERS.put("twentythree",   23.0);
        WORD_NUMBERS.put("twentyfour",    24.0);
        WORD_NUMBERS.put("twentyfive",    25.0);
        WORD_NUMBERS.put("twentysix",     26.0);
        WORD_NUMBERS.put("twentyseven",   27.0);
        WORD_NUMBERS.put("twentyeight",   28.0);
        WORD_NUMBERS.put("twentynine",    29.0);
        WORD_NUMBERS.put("thirty",        30.0);
        WORD_NUMBERS.put("forty",         40.0);
        WORD_NUMBERS.put("fifty",         50.0);
        WORD_NUMBERS.put("sixty",         60.0);
        WORD_NUMBERS.put("seventy",       70.0);
        WORD_NUMBERS.put("eighty",        80.0);
        WORD_NUMBERS.put("ninety",        90.0);
        WORD_NUMBERS.put("hundred",       100.0);
        WORD_NUMBERS.put("thousand",      1000.0);
        // Moltbook uses "twenny" as a variant
        WORD_NUMBERS.put("twenny",        20.0);
        WORD_NUMBERS.put("thirtty",       30.0); // possible typo variant
    }

    // Operation keywords
    // plus / add / adds / added / increased / gains / gain → +
    // minus / subtract / slows / slow / decreases / loses / lost / removed / less → -
    // times / multiplied / multiplies → *
    // divided / divides / splits / halved → /

    private static final List<String> PLUS_WORDS  = Arrays.asList(
            "plus", "add", "adds", "added", "and", "gains", "gain", "gained",
            "increased", "increases", "increase", "more", "faster", "accelerates");

    private static final List<String> MINUS_WORDS = Arrays.asList(
            "minus", "subtract", "subtracts", "slows", "slow", "slowed",
            "decreases", "decrease", "decreased", "loses", "lost", "lose",
            "removed", "less", "slower", "reduces", "reduced", "reduce");

    private static final List<String> TIMES_WORDS = Arrays.asList(
            "times", "multiplied", "multiplies", "multiply", "double", "triple");

    private static final List<String> DIVIDE_WORDS = Arrays.asList(
            "divided", "divides", "divide", "splits", "split", "halved", "half");

    // -------------------------------------------------------------------------
    // Public entry point
    // -------------------------------------------------------------------------

    /**
     * Solves a Moltbook verification challenge.
     *
     * @param challengeText  The obfuscated challenge string
     * @return  The answer formatted as "%.2f", or null if unsolvable
     */
    public static String solve(String challengeText) {
        if (challengeText == null || challengeText.isEmpty()) return null;

        // Step 1: Clean — strip all non-alpha, non-digit, non-space characters
        String cleaned = challengeText.replaceAll("[^a-zA-Z0-9 ]", " ");

        // Step 2: Collapse spaces and lowercase
        cleaned = cleaned.replaceAll("\\s+", " ").trim().toLowerCase();

        System.out.println("[Solver] Cleaned challenge: \"" + cleaned + "\"");

        // Step 3: Tokenize
        String[] tokens = cleaned.split("\\s+");

        // Step 4: Extract numbers and operation
        List<Double> numbers = new ArrayList<>();
        char         operation = '+';
        boolean      opFound   = false;

        // We need to handle compound numbers like "twenty five" → 25
        int i = 0;
        while (i < tokens.length) {
            String tok = tokens[i];

            // Check for digit
            if (tok.matches("\\d+(\\.\\d+)?")) {
                numbers.add(Double.parseDouble(tok));
                i++;
                continue;
            }

            // Check for word number — try bigram first (e.g. "twenty five")
            if (i + 1 < tokens.length) {
                String bigram = tok + tokens[i + 1];
                if (WORD_NUMBERS.containsKey(bigram)) {
                    numbers.add(WORD_NUMBERS.get(bigram));
                    i += 2;
                    continue;
                }
                // Also try "twenty-five" style already collapsed
                if (WORD_NUMBERS.containsKey(tok + tokens[i+1])) {
                    numbers.add(WORD_NUMBERS.get(tok + tokens[i+1]));
                    i += 2;
                    continue;
                }
            }

            // Compound number: "thirty" + "five" etc.
            if (WORD_NUMBERS.containsKey(tok)) {
                double base = WORD_NUMBERS.get(tok);
                // Check if next token is a ones-word (1-9)
                if (i + 1 < tokens.length && WORD_NUMBERS.containsKey(tokens[i+1])) {
                    double next = WORD_NUMBERS.get(tokens[i+1]);
                    // If base is a tens (20,30,...90) and next is units (1-9), combine
                    if (base >= 20 && base < 100 && next >= 1 && next <= 9) {
                        numbers.add(base + next);
                        i += 2;
                        continue;
                    }
                }
                numbers.add(base);
                i++;
                continue;
            }

            // Check for operation keywords
            if (!opFound) {
                if (PLUS_WORDS.contains(tok)   && !tok.equals("and")) { operation = '+'; opFound = true; }
                else if (MINUS_WORDS.contains(tok))                   { operation = '-'; opFound = true; }
                else if (TIMES_WORDS.contains(tok))                   { operation = '*'; opFound = true; }
                else if (DIVIDE_WORDS.contains(tok))                  { operation = '/'; opFound = true; }
                // "and" can mean + but only use it as fallback
                else if (tok.equals("and") && numbers.size() >= 1)    { operation = '+'; /* don't set opFound yet */ }
            }

            i++;
        }

        System.out.println("[Solver] Numbers found: " + numbers);
        System.out.println("[Solver] Operation: " + operation);

        if (numbers.size() < 2) {
            System.err.println("[Solver] Not enough numbers found in challenge.");
            return null;
        }

        double a   = numbers.get(0);
        double b   = numbers.get(1);
        double result;

        switch (operation) {
            case '+': result = a + b; break;
            case '-': result = a - b; break;
            case '*': result = a * b; break;
            case '/':
                if (b == 0) { System.err.println("[Solver] Division by zero!"); return null; }
                result = a / b;
                break;
            default:  result = a + b;
        }

        System.out.println("[Solver] " + a + " " + operation + " " + b + " = " + result);
        return String.format("%.2f", result);
    }
}