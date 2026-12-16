package dev.chetan.copilot.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One passage for each "##" section: that is how runbooks are written, and what a reader wants to be shown. */
final class RunbookSplitter {

    record Section(String source, String title, String text) {
    }

    private RunbookSplitter() {
    }

    static List<Section> split(String fileName, String markdown) {
        String name = fileName.replaceFirst("\\.md$", "");
        String[] parts = markdown.replace("\r\n", "\n").split("(?m)^## ");
        String document = parts[0].strip().replaceFirst("^# ", "").lines().findFirst().orElse(name);
        List<Section> sections = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            String heading = parts[i].lines().findFirst().orElse("").strip();
            String body = parts[i].substring(parts[i].indexOf('\n') + 1).strip();
            String title = document + ": " + heading;
            // The title is indexed with the text, so a section still makes sense away from its document
            sections.add(new Section(name + "#" + slug(heading), title, title + "\n\n" + body));
        }
        return sections;
    }

    private static String slug(String heading) {
        return heading.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}
