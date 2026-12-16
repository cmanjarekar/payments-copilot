package dev.chetan.copilot.logs;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads Spring Boot's standard log format, with or without the prefix that "docker compose logs" adds. Lines that do
 * not start a new entry, such as a stack trace, belong to the entry above them.
 */
final class LogParser {

    private static final Pattern COMPOSE_PREFIX = Pattern.compile("^[\\w.-]+-\\d+\\s+\\| ?");
    private static final Pattern ENTRY = Pattern.compile(
            "^(\\d{4}-\\d\\d-\\d\\dT[\\d:.]+(?:Z|[+-]\\d\\d:\\d\\d))\\s+(TRACE|DEBUG|INFO|WARN|ERROR)\\s+\\d+ --- "
                    + "(?:\\[[^]]*]\\s*)*(\\S+)\\s*: ?(.*)$");
    private static final int MAX_CONTINUATION_LINES = 12; // the top of a stack trace says what happened

    private LogParser() {
    }

    static List<LogLine> parse(String service, String text) {
        List<LogLine> entries = new ArrayList<>();
        int continued = 0;
        for (String raw : text.split("\\r?\\n")) {
            String line = COMPOSE_PREFIX.matcher(raw).replaceFirst("");
            Matcher m = ENTRY.matcher(line);
            if (m.matches()) {
                entries.add(new LogLine(service, OffsetDateTime.parse(m.group(1)).toInstant(), m.group(2),
                        m.group(3), m.group(4)));
                continued = 0;
            } else if (!entries.isEmpty() && !line.isBlank() && continued < MAX_CONTINUATION_LINES) {
                LogLine last = entries.removeLast();
                entries.add(new LogLine(last.service(), last.at(), last.level(), last.logger(),
                        last.message() + "\n" + line.strip()));
                continued++;
            }
        }
        return entries;
    }

    /** The message without the parts that differ each time, so that repeats of one problem look the same. */
    static String pattern(LogLine line) {
        return line.level() + " " + line.logger() + " " + line.message()
                .replaceAll("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}", "<id>")
                .replaceAll("@[0-9a-f]{5,}", "@<hash>")
                .replaceAll("\\d+", "<n>");
    }
}
