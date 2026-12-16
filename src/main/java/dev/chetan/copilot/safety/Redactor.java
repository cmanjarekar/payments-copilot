package dev.chetan.copilot.safety;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes personal data that people paste into questions, or that ends up in logs, before it is stored or sent to the
 * model. Payment ids stay, because they are needed to look a payment up and mean nothing outside the bank.
 */
public final class Redactor {

    // Not preceded or followed by a letter, digit or dash, so parts of a UUID never match
    private static final String START = "(?<![\\w-])";
    private static final String END = "(?![\\w-])";

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern IBAN = Pattern.compile(START + "[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){3,7}(?: ?[A-Z0-9]{1,3})?" + END);
    private static final Pattern CARD = Pattern.compile(START + "\\d(?:[ -]?\\d){12,18}" + END);
    private static final Pattern SORT_CODE = Pattern.compile(START + "\\d{2}-\\d{2}-\\d{2}" + END);
    private static final Pattern ACCOUNT = Pattern.compile(START + "\\d{8}" + END);

    private Redactor() {
    }

    public static String redact(String text) {
        String result = EMAIL.matcher(text).replaceAll("[email]");
        result = IBAN.matcher(result).replaceAll("[iban]");
        result = CARD.matcher(result).replaceAll(m -> passesLuhn(m.group())
                ? "[card number]" : Matcher.quoteReplacement(m.group()));
        result = SORT_CODE.matcher(result).replaceAll("[sort code]");
        return ACCOUNT.matcher(result).replaceAll("[account number]");
    }

    /** Keeps the last two digits, enough for staff to recognise an account they are already looking at. */
    public static String mask(String accountNumber) {
        return accountNumber == null || accountNumber.length() < 4
                ? "**" : "******" + accountNumber.substring(accountNumber.length() - 2);
    }

    /** The check digit test that every card number passes, and nine out of ten other numbers fail. */
    private static boolean passesLuhn(String number) {
        String digits = number.replaceAll("\\D", "");
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            if (i % 2 == 1) {
                digit = digit * 2 > 9 ? digit * 2 - 9 : digit * 2;
            }
            sum += digit;
        }
        return sum % 10 == 0;
    }
}
