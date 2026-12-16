package dev.chetan.copilot.assistant;

import dev.chetan.copilot.CopilotProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class QuestionController {

    record Question(@NotBlank @Size(max = 1000) String question) {
    }

    record Feedback(boolean helpful) {
    }

    record Me(String name, boolean ready) {
    }

    record AnswerView(UUID id, String outcome, String answer, List<String> nextSteps, List<Evidence.Source> sources,
                      List<String> warnings, List<Evidence.ToolCall> toolCalls, int inputTokens, int outputTokens,
                      double seconds) {
    }

    private static final Logger log = LoggerFactory.getLogger(QuestionController.class);

    private final Assistant assistant;
    private final QuestionLog questions;
    private final int questionsPerHour;

    QuestionController(Assistant assistant, QuestionLog questions, CopilotProperties properties) {
        this.assistant = assistant;
        this.questions = questions;
        this.questionsPerHour = properties.questionsPerHour();
    }

    @GetMapping("/me")
    Me me(@AuthenticationPrincipal OidcUser user) {
        return new Me(user.getName(), assistant.isReady());
    }

    @PostMapping("/questions")
    AnswerView ask(@Valid @RequestBody Question request, @AuthenticationPrincipal OidcUser user,
                   @RegisteredOAuth2AuthorizedClient("bank") OAuth2AuthorizedClient client) {
        if (questions.askedInTheLastHour(user.getName()) >= questionsPerHour) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "You have asked " + questionsPerHour + " questions in the last hour. Try again later.");
        }
        Assistant.Answer a = assistant.answer(request.question(), client.getAccessToken().getTokenValue());
        UUID id = questions.save(user.getName(), a);
        return new AnswerView(id, a.outcome().name(), a.content().answer(), a.content().nextSteps(),
                a.content().sources(), a.content().warnings(), a.toolCalls(), a.inputTokens(), a.outputTokens(),
                a.took().toMillis() / 1000.0);
    }

    @PostMapping("/questions/{id}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void feedback(@PathVariable UUID id, @RequestBody Feedback feedback, @AuthenticationPrincipal OidcUser user) {
        if (!questions.rate(id, user.getName(), feedback.helpful())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Question not found");
        }
    }

    @ExceptionHandler(Assistant.UnavailableException.class)
    ProblemDetail unavailable(Assistant.UnavailableException e) {
        log.warn("{} {}", e.getMessage(), e.getCause() == null ? "" : e.getCause().toString());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    org.springframework.http.ResponseEntity<ProblemDetail> problem(ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode()).body(e.getBody());
    }
}
