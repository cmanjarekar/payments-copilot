package dev.chetan.copilot.knowledge;

/** A piece of text that can be found by meaning or by keyword. The source is what an answer cites. */
public record Passage(String id, String source, String title, String text) {
}
