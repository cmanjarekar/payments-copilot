package dev.chetan.copilot.assistant;

import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.messages.OutputConfig;
import dev.chetan.copilot.CopilotProperties;
import dev.chetan.copilot.knowledge.HybridSearch;
import dev.chetan.copilot.knowledge.Passage;
import dev.chetan.copilot.logs.LogService;
import dev.chetan.copilot.payments.PaymentsClient;
import dev.chetan.copilot.safety.Redactor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/** Answers one question: remove personal data, find runbooks, let the model look things up, check what it says. */
@Service
public class Assistant {

    enum Outcome {
        ANSWERED, NOT_ANSWERED, WITHHELD, REFUSED
    }

    record Answer(Outcome outcome, String question, AnswerCheck.Checked content, List<Evidence.ToolCall> toolCalls,
                  int inputTokens, int outputTokens, Duration took) {
    }

    /** The model could not be used. The message can be shown to staff. */
    static class UnavailableException extends RuntimeException {
        UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(Assistant.class);

    private static final String INCOMPLETE = "Claude did not finish its answer. Try a shorter or simpler question.";

    private final ChatClient chat;
    private final String systemPrompt;
    private final HybridSearch search;
    private final LogService logs;
    private final PaymentsClient payments;
    private final JsonMapper json;
    private final boolean ready;

    Assistant(ChatClient.Builder chat, @Value("classpath:prompts/system.txt") Resource systemPrompt,
              @Value("${spring.ai.anthropic.api-key}") String apiKey, CopilotProperties properties,
              HybridSearch search, LogService logs, PaymentsClient payments, JsonMapper json) throws IOException {
        this.chat = chat.defaultOptions(AnthropicChatOptions.builder()
                        .model(properties.model())
                        .maxTokens(properties.maxTokens())
                        .thinkingAdaptive()
                        .effort(OutputConfig.Effort.of(properties.effort())))
                .build();
        this.systemPrompt = systemPrompt.getContentAsString(StandardCharsets.UTF_8);
        this.search = search;
        this.logs = logs;
        this.payments = payments;
        this.json = json;
        this.ready = !apiKey.isBlank() && !apiKey.equals("not-set");
    }

    boolean isReady() {
        return ready;
    }

    Answer answer(String asked, String accessToken) {
        if (!ready) {
            throw new UnavailableException("No Claude API key is configured. Set ANTHROPIC_API_KEY and restart.", null);
        }
        long start = System.nanoTime();
        String question = Redactor.redact(asked);
        Evidence evidence = new Evidence(question);
        List<Passage> passages = search.search(HybridSearch.Kind.RUNBOOK, question, CopilotTools.PASSAGES);
        evidence.addPassages(passages);
        CopilotTools tools = new CopilotTools(payments.as(accessToken), search, logs, json, evidence);
        try {
            // Messages are passed as objects, not as templates: braces in a question must stay just text
            ResponseEntity<ChatResponse, Draft> response = chat.prompt()
                    .messages(new SystemMessage(systemPrompt), new UserMessage(prompt(question, passages)))
                    .tools(tools)
                    .call()
                    .responseEntity(Draft.class, spec -> spec.useProviderStructuredOutput());
            Usage usage = response.response().getMetadata().getUsage();
            Draft draft = response.entity();
            if (draft == null) {
                Generation result = response.response().getResult();
                // Spring AI returns no result at all, and no reason, for a refusal that comes before any text
                if (result != null && result.getMetadata().getFinishReasonCategory() != FinishReasonCategory.FILTERED) {
                    throw new UnavailableException(INCOMPLETE, null);
                }
                log.warn("The model declined to answer");
                AnswerCheck.Checked declined = new AnswerCheck.Checked(false,
                        "The model declined to answer this question. Try to word it differently.", List.of(),
                        List.of(), List.of());
                return new Answer(Outcome.REFUSED, question, declined, evidence.toolCalls(), usage.getPromptTokens(),
                        usage.getCompletionTokens(), since(start));
            }
            AnswerCheck.Checked checked = AnswerCheck.check(draft, evidence);
            Outcome outcome = checked.answered() ? Outcome.ANSWERED
                    : checked.answer().equals(AnswerCheck.WITHHELD) ? Outcome.WITHHELD : Outcome.NOT_ANSWERED;
            return new Answer(outcome, question, checked, evidence.toolCalls(), usage.getPromptTokens(),
                    usage.getCompletionTokens(), since(start));
        } catch (JacksonException e) {
            throw new UnavailableException(INCOMPLETE, e); // usually cut off at the token limit
        } catch (UnauthorizedException e) {
            throw new UnavailableException("Claude did not accept the API key.", e);
        } catch (BadRequestException | PermissionDeniedException e) {
            // Waiting does not help: for example, the account has no credit left. The log has the reason
            throw new UnavailableException("Claude rejected the request. Ask an administrator to check the account and "
                    + "the log.", e);
        } catch (AnthropicException e) {
            throw new UnavailableException("Claude cannot be reached at the moment. Try again in a minute.", e);
        }
    }

    private static Duration since(long start) {
        return Duration.ofNanos(System.nanoTime() - start);
    }

    private static String prompt(String question, List<Passage> passages) {
        StringBuilder text = new StringBuilder("<runbook_passages>\n");
        for (Passage p : passages) {
            text.append("<passage source=\"").append(p.source()).append("\">\n").append(p.text())
                    .append("\n</passage>\n");
        }
        return text.append("</runbook_passages>\n\n<question>\n").append(question).append("\n</question>").toString();
    }
}
