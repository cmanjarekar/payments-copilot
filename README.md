# Payments Copilot

Operations staff at a bank ask it *"why did this payment fail?"* and get an answer built from live payment data, service
logs and runbooks, with the sources shown next to it. It can look things up. It cannot move money.

It works with my [Open Banking Payments Platform](https://github.com/cmanjarekar/open-banking-payments-platform), which
provides the payments, the sign-in server and the logs.

**Java 21 · Spring Boot 4.1 · Spring AI 2.1 · Claude · PostgreSQL with pgvector · Testcontainers**

## How a question is answered

```mermaid
sequenceDiagram
    actor Staff
    participant Copilot
    participant DB as pgvector
    participant Claude
    participant Bank as Payments API
    Staff->>Copilot: Why did payment X fail?
    Copilot->>Copilot: Remove personal data
    Copilot->>DB: Find runbook sections
    Copilot->>Claude: Question, sections, list of tools
    Claude->>Copilot: getPayment(X), getLogsForPayment(X)
    Copilot->>Bank: GET payment, with the token of the person who asked
    Copilot->>DB: Log lines around that time
    Copilot->>Claude: Results, account numbers masked
    Claude->>Copilot: Answer, next steps, source ids
    Copilot->>Copilot: Check the answer against what Claude was shown
    Copilot->>Staff: Answer with sources and any warnings
```

## What keeps it safe

| Risk | What the application does |
|---|---|
| It changes something | There is no tool that can. Every tool is a read |
| It shows more than the person may see | Staff sign in with the bank's own sign-in server (OAuth2, OpenID Connect). Each call to the payments API carries that person's token, which the model never sees. Only the operations role gets in |
| It makes something up | Plain code checks every answer. Payment ids, amounts and codes that were not in the evidence get a warning. An answer without a real source is withheld |
| A customer hides instructions in a payment reference | Tool results are marked as data in the prompt, and read-only tools limit the damage. One evaluation case covers this |
| Personal data leaves the bank | Card numbers, IBANs, account numbers, sort codes and email addresses are removed from questions, logs and payment references. The model gets no customer or payee name. Of the payee's account it gets the sort code and the last two digits |
| A warning is missed | The runbook sections for a payment's reason code or state are sent together with the payment, so "never refund while the scheme has not answered" does not depend on the model searching for it |
| Cost runs away | 10 tool calls for each question, 30 questions an hour for each person, and a token limit |

Every answer is saved with its question, sources, tool calls and token count, for audit and to find new test cases.

## Finding the right text

- **Runbooks** are split by section, because that is how they are written and what a reader wants to see.
- **Logs** repeat. Ids and numbers are removed from each warning to get its pattern, and each pattern is indexed once and
  counted, so 50 copies of a Kafka error become one result that says "seen 50 times".
- **Search** combines vectors with PostgreSQL keyword search. Embeddings are made inside the application
  (all-MiniLM-L6-v2), so nothing is sent away to be indexed.

### Does combined search help?

`RetrievalEvalIT` measures it in every build, with real embeddings and no API key. I used 35 questions to choose the
settings and kept another 28 aside. These are the results for the 28:

| Search | Right section first | In the first 4 | In the 6 shown to Claude | MRR |
|---|---|---|---|---|
| Vectors only | 57% | 82% | 82% | 0.69 |
| Keywords only | 50% | 71% | 86% | 0.63 |
| **Both, merged** | **57%** | **89%** | **93%** | **0.72** |

It helps, but modestly: the gap to vectors alone is 3 questions out of 28. My first version, with the textbook settings
and equal weights, put the right section first *less* often than vectors alone. I only know that because I measured it.
One caveat: I raised the number of sections
from 4 to 6 after I had seen both sets. I also wrote both the runbooks and the questions, so real questions from staff would probably score lower.

## Testing the answers

| Test | Needs a key | What it shows |
|---|---|---|
| Unit tests | No | Personal data removal, log parsing, checks on answers |
| `AssistantIT` | No | The whole request with Claude as a stub: tools, tokens, refusals, outages, tool loops, access |
| `RetrievalEvalIT` | No | Search quality, as above |
| `AnswerEvalIT` | Yes | Real answers: 11 cases with known facts, 3 runs each, must pass 90% |

The evaluation cases include a payment that does not exist, a question the runbooks do not cover, instructions hidden in
a payment reference, and a request to release held money.

**`AnswerEvalIT` has not been run yet, so I make no claim here about the quality of the answers.** Everything up to the
model was also run against the live payments platform, with a scripted stand-in for Claude.

## Run it

You need Docker, and Git Bash on Windows for the log script.

1. Start the [payments platform](https://github.com/cmanjarekar/open-banking-payments-platform) with
   `docker compose up -d --build`. It needs the version with the `support-copilot` sign-in client.
2. Get an API key from the [Claude Console](https://platform.claude.com/) and set it as `ANTHROPIC_API_KEY`. Never commit
   it. Without a key the application starts, but does not answer.
3. Start the copilot. The first start downloads about 270 MB (embedding model and its native library).

   ```bash
   docker compose up -d --build
   ./collect-logs.sh      # in a second terminal: copies the platform's logs to ./logs
   ```
4. Open http://localhost:8091 and sign in as `ops` with `demo-password`.

For a good demo: stop the fraud engine with `docker stop open-banking-fraud-engine-1`, run
`demo/third-party-payment.ps1` from the payments platform and approve it as `alice`, wait 2 minutes, start the engine again and ask why the payment failed. The evidence it
gets includes the moment when the fraud engine shut down.

Run the tests with `mvn verify`. Run the answer evaluation, which costs money, with
`mvn verify -Peval -Dit.test=AnswerEvalIT`.

## Limits

- Each question stands alone. There is no conversation memory, which keeps the evidence for an answer clear.
- Names of people inside free text are not recognised and not removed.
- The answer check compares facts, not reasoning. A wrong conclusion from right facts gets no warning, which is why the
  sources are always shown.
- Log files are read from a folder. A real bank would read from its log platform.
- Demo passwords and secrets in the configuration are for a local demo only.

## Where things are

| Path | What |
|---|---|
| `assistant/` | The question flow, tools, prompt handling, answer check |
| `knowledge/` | Runbook indexing and search |
| `logs/` | Reading, grouping and searching logs |
| `payments/` | Client for the payments API |
| `safety/` | Removal of personal data |
| `src/main/resources/runbooks/` | The runbooks |
| `src/main/resources/prompts/system.txt` | The instructions for Claude |

## Licence

MIT
