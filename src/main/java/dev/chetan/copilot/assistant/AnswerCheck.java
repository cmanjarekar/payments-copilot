package dev.chetan.copilot.assistant;

import dev.chetan.copilot.assistant.Evidence.Source;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Checks an answer with plain code, because a model that made something up will also say that it is sure. Facts that can
 * be compared exactly (ids, amounts, codes and sources) must have appeared in what the model was shown.
 */
final class AnswerCheck {

    record Checked(boolean answered, String answer, List<String> nextSteps, List<Source> sources,
                   List<String> warnings) {
    }

    static final String WITHHELD = "The assistant could not back up its answer with a runbook or live data, so the "
            + "answer is not shown. Try asking about one payment or one reason code.";

    private static final Pattern ID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern AMOUNT = Pattern.compile("£\\s?(\\d[\\d,]*(?:\\.\\d{2})?)");
    private static final Pattern CODE = Pattern.compile("\\b(?:[A-Z]{2}\\d{2}|FRAD|PDNG|ACSP|ACSC|RJCT|AWAU)\\b");

    private AnswerCheck() {
    }

    static Checked check(Draft draft, Evidence evidence) {
        List<String> nextSteps = draft.nextSteps() == null ? List.of() : draft.nextSteps();
        List<String> cited = draft.sources() == null ? List.of() : draft.sources().stream().distinct().toList();
        List<Source> sources = cited.stream().map(evidence::source).filter(Objects::nonNull).toList();
        List<String> warnings = new ArrayList<>();
        if (sources.size() < cited.size()) {
            warnings.add("The assistant named a source that does not exist. It was removed.");
        }
        if (!draft.answered()) {
            return new Checked(false, draft.answer(), nextSteps, sources, warnings);
        }
        if (sources.isEmpty()) {
            return new Checked(false, WITHHELD, List.of(), List.of(), warnings);
        }
        String said = draft.answer() + "\n" + String.join("\n", nextSteps);
        String seen = evidence.seen();
        addUnsupported(warnings, "payment id", ID, said.toLowerCase(Locale.ROOT), seen.toLowerCase(Locale.ROOT));
        addUnsupported(warnings, "code", CODE, said, seen);
        String numbers = seen.replace(",", "");
        AMOUNT.matcher(said).results().map(m -> m.group(1)).distinct()
                .filter(a -> !containsAmount(numbers, a.replace(",", "")))
                .forEach(a -> warnings.add("Check the amount £" + a + ". It is not in the sources."));
        return new Checked(true, draft.answer(), nextSteps, sources, warnings);
    }

    private static void addUnsupported(List<String> warnings, String what, Pattern pattern, String said, String seen) {
        pattern.matcher(said).results().map(m -> m.group()).distinct().filter(v -> !seen.contains(v))
                .forEach(v -> warnings.add("Check the " + what + " " + v + ". It is not in the sources."));
    }

    /** 1200 and 1200.00 are the same amount; 200 is not found inside 1200. */
    private static boolean containsAmount(String text, String amount) {
        String whole = amount.replaceFirst("\\.00$", "");
        String pattern = whole.contains(".") ? Pattern.quote(whole) : Pattern.quote(whole) + "(?:\\.00)?";
        return Pattern.compile("(?<![\\d.])" + pattern + "(?![\\d]|\\.\\d)").matcher(text).find();
    }
}
