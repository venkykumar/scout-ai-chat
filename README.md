# Scout · Read-only support simulator

Scout answers questions about fictional check deposits and withdrawal restrictions. The web client displays the conversation alongside the actual execution trace, source records and model call count for each answer. Run everything in one Spring Boot process.

**Java 25 · Spring Boot 3.5.13 · Spring AI 1.1.4 · Maven · React 18 · TypeScript · Vite**

## Run locally

Install JDK 25 and Maven 3.9+. Maven installs the frontend toolchain inside the project, runs npm ci from the lockfile and packages the web client in the application. The first build needs access to Maven Central, Node.js and npm.

```bash
git clone https://github.com/venkykumar/scout-ai-chat.git
cd scout-ai-chat
mvn clean package
java -jar target/scout-ai-chat-0.1.0-SNAPSHOT.jar
```

Open [http://127.0.0.1:8080](http://127.0.0.1:8080). For development, run `mvn spring-boot:run` instead. The default local mode requires no API key and makes zero model calls.

The simulated date is Tuesday, January 5, 2027. Everything in this demo is fictional. It has no connection to a brokerage, bank or support team. Use synthetic questions only.

## Five-minute walkthrough

1. **Check on hold** opens with “I deposited a $1,000 check yesterday. When can I withdraw it?” Compare the $1,200 total with the $200 available. Select **Deposit** to find the January 7 estimate. Open **Policy** to see why the deposit can appear in the balance before it clears.
2. Select **Execution trace** and expand **Parallel lookups**. Compare with **Withdrawal issue**, which has to read the account reason before looking up the deposit and policy.
3. Choose **Two matching checks**. Select the afternoon check, then ask “Why is it on hold?” The January 8 estimate stays tied to the afternoon check. **Reset** starts the selected scenario over.
4. Try **No release date**. The $500 hold has no estimate. A policy cannot supply a missing customer-specific date.
5. Try **Unknown cause**. The first reads return no evidence. One additional diagnostic round finds the margin requirement. Switch to **No cause found** to see the same budget end in a support draft.

On small screens, open **Execution trace** beneath a reply. Each source link opens the evidence for that turn.

## Architecture

```mermaid
flowchart TD
    UI[React chat and inspector] --> API[ChatController]
    API --> R[IntentRouter]
    R -->|Specific check| P[Read balance, deposits and policy in parallel]
    R -->|Withdrawal issue| A[Read account reason]
    R -->|Unclear or out of scope| S[Clarify, refuse or draft a handoff]
    A -->|Pending check| D[Read deposit and policy in parallel]
    A -->|Unknown| B[Validate a read plan and allow one extra round]
    P --> C[Check evidence and build minimal context]
    D --> C
    B --> C
    C -->|Insufficient evidence| S
    C -->|Supported| T[Local rules or Spring AI proposal]
    T --> V[Verify template and source IDs]
    V --> F[Fill amounts and dates from records]
    F --> UI
```

The orchestrator starts independent reads on Java virtual threads. The request trace describes steps the server actually ran. It contains no model reasoning. Read tools take a fixed demo scope. The browser selects a fixture, never an account ID. The HTTP session retains the current check selection and the latest verified evidence for a draft handoff. Reset or change scenarios to clear that context.

| Source | What it establishes |
| --- | --- |
| A1 · Accounts API | Total and withdrawable balance, reason for a restriction |
| D1 · Deposits API | Matching check amount, clearing status and optional estimate |
| P1 · Policy search | Current check-clearing passage and effective dates |
| M1 · Margin API | Amount reserved for margin in the diagnostic example |

The policy lookup filters a tiny in-memory catalog by topic and validity. It uses no vector database. The router recognizes a limited set of English phrases, whole-dollar amounts, yesterday, January dates and ISO dates. All reads are in-process fixtures. Sessions simulate one signed-in user. This is a local teaching application with no real authentication, audit store, account mutations or ticket delivery.

## Sequence diagram for a check on hold

In the **Check on hold** scenario, the customer asks, “I deposited a $1,000 check yesterday. When can I withdraw it?” Scout knows the deposit type up front, so it can start all three reads together. The Deposits API supplies the January 7 estimate. The policy explains why the balance includes funds that are still clearing.

```mermaid
sequenceDiagram
    participant UI as Web client
    participant S as ScoutAgent
    participant T as DemoTools
    participant C as ResponseChecker
    participant M as Hosted model

    UI->>S: POST /api/chat via ChatController
    S->>S: Route to CHECK_AVAILABILITY
    par Account balance
        S->>T: Read the session account
        T-->>S: A1 · $1,200 total, $200 available
    and Check deposit
        S->>T: Match $1,000 deposited January 4
        T-->>S: D1 · On hold, estimated January 7
    and Policy search
        S->>T: Find the current check policy
        T-->>S: P1 · Checks can appear before clearing
    end
    S->>C: Validate the matched check, balance and policy
    C-->>S: Supported template and source IDs
    opt Hosted mode only
        S->>M: Send verified facts without identifiers
        M-->>S: Propose a template and source IDs
    end
    S->>C: Check the candidate against the records
    C-->>S: Accept or reject
    S->>S: Use the verified fallback if rejected
    S->>S: Fill amounts and date from A1 and D1
    S-->>UI: $200 available now, January 7 estimate, evidence and trace
```

**Try a different outcome.** Select **Two matching checks** to see Scout ask for clarification before choosing a template. With **No release date**, Scout explains the hold without quoting a date, even if a hosted model proposes one.

## Optional hosted models

Set the provider, model ID and corresponding API key in the server environment before starting the application. Keep credentials out of the repository and browser.

| Variable | Value |
| --- | --- |
| APP_AI_PROVIDER | local (default), openai or anthropic |
| APP_AI_MODEL | Model ID available to your provider account, required in hosted mode |
| OPENAI_API_KEY | Required for openai |
| ANTHROPIC_API_KEY | Required for anthropic |

Hosted mode uses Spring AI for structured proposals. The initial example and every reset can trigger paid calls. A standard check uses one call. An unexplained gap uses up to three calls to propose reads, request one extra read and select a template. The model receives a sanitized evidence list or the gap and allowed tool names. It never receives the raw chat text or session identifiers. The server controls access, timeouts, tool selection checks and rendering. A malformed or repeated plan stops at a handoff. Invalid wording proposals fall back to the supported deterministic template. Look at **Response checker** for that decision.

## API

List the scenarios and their opening questions.

```bash
curl -s http://127.0.0.1:8080/api/scenarios
```

Start a conversation, then use the session cookie to ask a follow-up.

```bash
cookies=$(mktemp)
curl -s -c "$cookies" http://127.0.0.1:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"scenario":"CHECK","question":"When will my $1,000 check clear?","reset":true}'

curl -s -b "$cookies" http://127.0.0.1:8080/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"scenario":"CHECK","question":"Why is it on hold?"}'
rm "$cookies"
```

Each reply includes `status`, `answer`, `suggestions`, `trace`, `evidence`, `modelCalls`, `provider` and an optional `handoff`. Unknown fields, blank questions and questions over 500 characters are rejected.

| Scenario ID | Expected result |
| --- | --- |
| CHECK | Verified hold with estimate |
| BROAD | Account-first explanation |
| NO_DATE | Verified hold without a date |
| MULTIPLE | Clarify morning or afternoon |
| MARGIN | Bounded diagnostic finds the reserve |
| UNRESOLVED | Stop after the extra read |
| OUTAGE | No personal claim when the account read fails |
| STALE | Handoff when the policy is expired |
| CONFLICT | Handoff when the deposit and balance disagree |
| DENIED | No account evidence returned |
| AMBIGUOUS | Ask what the customer means before reading any records |

## Development and tests

Run `mvn test` for strict TypeScript checking, a frontend production build, Spring MVC tests, session isolation and adversarial model proposals. Model tests use a stub and require no network credentials. For frontend hot reload with the backend running on port 8080, run `cd frontend && npm ci && npm run dev` with Node 20 and npm installed. Vite proxies /api to Spring Boot.

- [Controller](src/main/java/com/example/scout/controller/ChatController.java) handles session state and HTTP requests.
- [Agent](src/main/java/com/example/scout/agent/ScoutAgent.java) coordinates the reads and bounded diagnostic path.
- [Response checker](src/main/java/com/example/scout/agent/ResponseChecker.java) verifies templates and citations.
- [Demo tools](src/main/java/com/example/scout/tools/DemoTools.java) supplies the synthetic records.
- [Web client](frontend/src) implements chat, scenario selection and inspection.
- [Test suite](src/test/java/com/example/scout/ScoutTest.java) exercises the workflow and failure paths.
