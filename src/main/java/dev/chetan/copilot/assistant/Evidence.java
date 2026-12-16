package dev.chetan.copilot.assistant;

import dev.chetan.copilot.knowledge.Passage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything the model was shown while answering one question. The answer is checked against it afterwards. */
class Evidence {

    record Source(String id, String title, String text) {
    }

    record ToolCall(String tool, String input, boolean ok) {
    }

    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final List<ToolCall> toolCalls = new ArrayList<>();
    private final StringBuilder seen = new StringBuilder();

    Evidence(String question) {
        seen.append(question).append('\n');
    }

    synchronized void addSource(String id, String title, String text) {
        sources.putIfAbsent(id, new Source(id, title, text));
        seen.append(text).append('\n');
    }

    void addPassages(List<Passage> passages) {
        passages.forEach(p -> addSource(p.source(), p.title(), p.text()));
    }

    synchronized void addToolCall(String tool, String input, boolean ok) {
        toolCalls.add(new ToolCall(tool, input, ok));
    }

    synchronized Source source(String id) {
        return sources.get(id);
    }

    synchronized List<ToolCall> toolCalls() {
        return List.copyOf(toolCalls);
    }

    synchronized String seen() {
        return seen.toString();
    }
}
