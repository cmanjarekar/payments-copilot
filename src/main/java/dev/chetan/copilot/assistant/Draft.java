package dev.chetan.copilot.assistant;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/** The answer as the model writes it, before it has been checked. */
record Draft(
        @JsonPropertyDescription("false if the runbooks and tools do not answer the question")
        boolean answered,
        @JsonPropertyDescription("The answer in plain text")
        String answer,
        @JsonPropertyDescription("What the person should do, in order. Empty if nothing")
        List<String> nextSteps,
        @JsonPropertyDescription("The ids of the passages and tool results that the answer relies on")
        List<String> sources) {
}
