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

Open [http://127.0.0.1:8080](http://127.0.0.1:8080). For development, run `mvn spring-boot:run` instead. The default local configuration requires no API key and makes zero model calls.

The simulated date is Tuesday, January 5, 2027. Everything in this demo is fictional. It has no connection to a brokerage, bank or support team. Use synthetic questions only.

## Five-minute walkthrough

1. **Check on hold** opens with “I deposited a $1,000 check yesterday. When can I withdraw it?” Compare the $1,200 total with the $200 available. Select **Deposit** to find the January 7 estimate. Open **Policy** to see why the deposit can appear in the balance before it clears.
2. Select **Execution trace** and expand **HTTP requests** for the methods, routes, statuses and elapsed times. Expand **Parallel lookups** to see the evidence from each call. Compare with **Withdrawal issue**, which has to read the account reason before looking up the deposit and policy.
3. Choose **Two matching checks**. Select the afternoon check, then ask “Why is it on hold?” The January 8 estimate stays tied to the afternoon check. **Reset** starts the selected scenario over.
4. Try **No release date**. The $500 hold has no estimate. A policy cannot supply a missing customer-specific date.
5. Try **Unknown cause**. The first reads return no evidence. One additional diagnostic round finds the margin requirement. Switch to **No cause found** to see the same budget end in a support draft.
6. Try **Deposits API down**. The deposit lookup returns HTTP 503. Scout keeps the verified balance for the support draft and withholds any release date.

On small screens, open **Execution trace** beneath a reply. Each source link opens the evidence for that turn.

## Architecture

```mermaid
flowchart TD
    UI[React chat and inspector] --> API[ChatController]
    API --> R[IntentRouter]
    R -->|General policy| Q[Search approved passages and quote or hand off]
    Q --> UI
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

Scout runs in **one Spring Boot process**. The [HTTP client](src/main/java/com/example/scout/client/ServiceClient.java) sends real requests to the embedded server over loopback. Independent reads run on virtual threads. The [banking controller](src/main/java/com/example/scout/controller/BankingController.java) reads synthetic records for the current session. The [policy controller](src/main/java/com/example/scout/controller/PolicyController.java) searches indexed Markdown without a session cookie.

The browser chooses a scenario. Resetting or changing scenarios clears the check selection and previous evidence. **HTTP requests** lists calls in completion order, omitting query strings, deposit IDs and cookies. The trace records observable operations only.

The router recognizes a limited set of English phrases, whole-dollar amounts, yesterday, January dates and ISO dates. Sessions simulate one signed-in user. This teaching application has no real authentication, audit store, account mutations or ticket delivery.

## Implementation coverage

| Component | What runs in this repository | What a production service would still need |
| --- | --- | --- |
| Session and access | One demo account, per-read scope checks and a session-bound check selection | Real identity, authorization and isolation across customers |
| Routing and tools | English rules, parallel HTTP reads, a validated read plan and one extra diagnostic round | Live services, broader intent coverage and freshness checks |
| Policy retrieval | Versioned Markdown, heading-based chunks, scoped vector search and source details | A publishing and index refresh service for frequently changing articles |
| Answer verification | Code checks evidence before the model call, verifies the returned template and citations, then fills in values | Evaluation on reviewed support cases, including follow-up conversations |
| Escalation | Clarification, refusal, a security route and a support draft | An authenticated handoff to a person, delivery confirmation and a case history |
| Operations | Per-request limits, tool trace, optional diagnostic logs and regression tests | Durable audit events, spend and token quotas, latency alerts and verified resolution metrics |

The [request budget](src/main/java/com/example/scout/agent/RunBudget.java) allows six distinct reads and three hosted chat calls within eight seconds of orchestration. Each read has a two-second budget. The HTTP client uses a 700 ms connection timeout and a 1.5 second read timeout. A read timeout or exhausted budget ends the workflow with a handoff. A provider may still finish an in-flight request after cancellation.

For a sanitized log summary, start the JAR with `--logging.level.com.example.scout.agent.Run=DEBUG`. Each line includes intent, outcome, tool names, chat call count, policy ID, evidence IDs and elapsed milliseconds. It omits the question, account identifiers and balances. A verified template is a source check. Customer resolution is a separate outcome.

## Where Scout calls the LLM

**Local mode is the default and makes zero chat model calls.** In [hosted mode](#optional-hosted-models), [ScoutAgent](src/main/java/com/example/scout/agent/ScoutAgent.java) calls [ModelGateway](src/main/java/com/example/scout/agent/ModelGateway.java). Both `plan()` and `select()` use Spring AI’s `ChatModel.call(prompt)` inside `ask()`. The **Hosted LLM** arrows below show each request and response.

| Scenario | Hosted chat calls | What the model decides |
| --- | ---: | --- |
| Verified check hold | 1 | Select a template and cite the verified records |
| Unknown cause, explained in the first round | 2 | Propose reads, then select a template and citations |
| Unknown cause, explained by margin | 3 | Propose reads, request the margin check, then select a template and citations |
| General policy question | 0 | Scout quotes the matching passage directly |

Scout routes the question, validates each plan, calls the APIs and fills in amounts and dates. The model receives the balance gap and allowed read names for planning, or sanitized evidence for answer selection. If the evidence is insufficient, Scout skips answer selection. The **Execution trace** counts chat calls for the turn. Optional startup embeddings are separate.

## Sequence diagram for a check on hold

“I deposited a $1,000 check yesterday. When can I withdraw it?” Scout starts three independent reads. The **only hosted LLM call** comes after Scout verifies the balance, deposit and policy. The January 7 estimate comes from the Deposits API.

```mermaid
sequenceDiagram
    participant UI as Web client
    participant S as Scout
    participant B as Banking APIs
    participant P as Policy search
    participant L as Hosted LLM
    UI->>S: POST /api/chat
    S->>S: Route to CHECK_AVAILABILITY
    par Balance
        S->>B: GET /api/me/account/balance
        B-->>S: A1 · $1,200 total, $200 available
    and Check by amount and date
        S->>B: GET /api/me/deposits
        B-->>S: D1 · $1,000 check, January 7 estimate
    and Policy by topic
        S->>P: POST /api/policies/search
        P->>P: Filter and rank Markdown passages
        P-->>S: P1 · Check clearing rule
    end
    S->>S: Verify A1, D1 and P1 agree
    alt Hosted chat
        S->>L: Call 1 · select() with verified facts and policy
        L-->>S: CHECK_HOLD_WITH_ESTIMATE and A1, D1, P1
        S->>S: Validate proposal or use fallback
    else Local chat
        S->>S: Choose the supported template
    end
    S->>S: Insert amounts from A1 and estimate from D1
    S-->>UI: $200 available now, January 7 estimate and sources
```

**Try a different outcome.** Select **Two matching checks** to see Scout ask for clarification before choosing a template. With **No release date**, Scout explains the hold without quoting a date, even if a hosted model proposes one.

## Sequence diagram for a withdrawal issue

“Why can’t I withdraw my money?” Scout reads the balance first. If the reason points to a check, Scout already knows which APIs to call. If the reason is unknown, hosted mode can ask the LLM to plan the investigation.

```mermaid
sequenceDiagram
    participant S as Scout
    participant A as Accounts API
    participant D as Deposits API
    participant P as Policy search
    participant L as Hosted LLM
    S->>A: GET /api/me/account/balance
    A-->>S: A1 · Balance, reason and optional reference
    alt Pending check with a reference
        par Referenced deposit
            S->>D: GET /api/me/deposits/{id}
            D-->>S: D1 · Check and estimate if known
        and Clearing policy
            S->>P: POST /api/policies/search
            P-->>S: P1 · Current rule
        end
        S->>S: Reconcile deposit with the balance gap
        opt Hosted chat with verified evidence
            S->>L: Call 1 · select() with A1, D1 and P1 facts
            L-->>S: Template and source IDs
        end
        S->>S: Validate and render the answer
    else Unknown reason
        S->>S: Start the diagnostic flow below
    end
```

### Unknown cause with three hosted LLM calls

This **Unknown cause** example starts after the balance lookup. The first plan selects all four allowed reads. A hosted model can choose a subset. Scout rejects invalid or repeated reads and drafts a handoff if the plan fails validation.

```mermaid
sequenceDiagram
    participant S as Scout
    participant B as Banking APIs
    participant L as Hosted LLM
    S->>L: Call 1 · plan() with $1,000 gap and allowed reads
    L-->>S: DEPOSITS, TRADES, TRANSFERS, RESTRICTIONS
    S->>S: Validate the plan and reserve the reads
    par Check deposits
        S->>B: GET /api/me/deposits
    and Trades
        S->>B: GET /api/me/trades/unsettled
    and Transfers
        S->>B: GET /api/me/transfers/pending
    and Account restrictions
        S->>B: GET /api/me/restrictions
    end
    B-->>S: All four reads succeed with no holds
    S->>L: Call 2 · plan() with only MARGIN allowed
    L-->>S: MARGIN
    S->>S: Validate the final read
    S->>B: GET /api/me/margin/requirements
    B-->>S: M1 · $1,000 margin reserve
    S->>S: Verify M1 matches the A1 gap
    S->>L: Call 3 · select() with A1 and M1 facts
    L-->>S: MARGIN_RESTRICTION and A1, M1
    S->>S: Validate citations and render verified amounts
```

In local mode, Java selects the reads and template directly. With **Unsettled trade**, T1 explains the gap in the first round, so Scout skips margin. With **No cause found**, the margin read returns zero and Scout drafts a handoff without calling `select()`. A failed request never counts as a zero balance.

## Policy retrieval and RAG

Choose **Policy search** and ask “What is a release estimate?” Open **Policy** under the reply. The **Evidence** tab shows the exact passage, Markdown file, section, version, validity dates, retrieval method and cosine similarity. Expand **Policy search** in the trace to see the search terms. For a personal check question, expand **Parallel lookups** instead.

| Try this question | Evidence Scout needs |
| --- | --- |
| What is a release estimate? | P1 from the release estimates section, without reading an account |
| How do margin reserves work? | P1 from the margin article |
| What is the wire transfer policy? | P1 from the wire article |
| Why is my check on hold? | A1 for the balance, D1 for the held check and P1 for the clearing rule |

### From Markdown to an answer

```mermaid
flowchart TD
    subgraph Startup
        A[Approved Markdown and version manifest] --> B[Split at section headings]
        B --> C[Encode passages and standard search queries]
        C --> D[In-memory vector index]
    end
    subgraph Request
        E[Route the question] --> F[Choose a query without customer data]
        F --> G[Filter by topic, product, region, language and date]
        G --> H[Rank up to five passages by cosine similarity]
        H --> I{Applicable passage?}
        I -->|No| J[Offer support]
        I -->|General question| K[Quote P1 directly]
        I -->|Personal check| L[Combine P1 with A1 and D1]
        L --> M[Select and verify a response template]
    end
    D --> G
```

**Ingestion.** The [catalog](src/main/resources/policies/catalog.json) lists approved versions of the [check](src/main/resources/policies/checks.md), [margin](src/main/resources/policies/margin.md) and [wire](src/main/resources/policies/wires.md) articles. Each second-level heading starts a passage. Keep a rule and its exceptions together. Split sections longer than 1,800 characters before indexing. Rebuild and restart after editing an article or changing its version.

**Retrieval.** The router maps supported phrases to a small set of [standard queries](src/main/java/com/example/scout/rag/PolicyQuery.java). Scout encodes these queries alongside the passages at startup. No raw customer text goes to the embedding service. At request time the index checks the simulated cash product, US region, English language and effective dates. The start date is inclusive and the expiry date is exclusive. The expired article exercises the stale-policy path. Similarity ranks passages. For a personal hold, only the check availability rule can support the explanation.

**Generation.** With hosted chat enabled, Scout sends the retrieved P1 passage alongside selected A1 and D1 facts to Spring AI. The model proposes a template and citations. Server code verifies both and fills in the amounts and any date. This is constrained retrieval-augmented generation (RAG). With local chat, code chooses the template directly. General policy questions always quote the selected passage, so they require no chat model or personal records.

### Choose retrieval and chat independently

| Setting | Behavior |
| --- | --- |
| `SCOUT_RETRIEVAL=local` (default) | Local TF-IDF vectors score word overlap. No API key or external database is needed. |
| `SCOUT_RETRIEVAL=openai` | Spring AI requests semantic embeddings for the approved demo passages and standard queries in a startup batch. Requires `OPENAI_API_KEY` and can incur charges on each restart. |
| `SCOUT_EMBEDDING_MODEL` | Defaults to `text-embedding-3-small`. Use an embedding model supported by your account. |

Both modes use exact in-memory cosine search. For a larger corpus, benchmark indexing time, retrieval latency and top-five recall before introducing persistent storage such as pgvector. Embedding failures during initialization fail startup. Scout never silently changes retrieval modes.

## Optional hosted models

Set the provider, model ID and corresponding API key in the server environment before starting the application. Keep credentials out of the repository and browser.

| Variable | Value |
| --- | --- |
| APP_AI_PROVIDER | local (default), openai or anthropic |
| APP_AI_MODEL | Model ID available to your provider account, required in hosted mode |
| OPENAI_API_KEY | Required for OpenAI chat or embeddings |
| ANTHROPIC_API_KEY | Required for anthropic |

Hosted mode uses Spring AI for structured proposals. The initial example and every reset can trigger paid calls. A standard check uses one chat call. The UI counts chat calls per turn and excludes startup embeddings. An unexplained gap uses up to three calls to propose reads, request one extra read and select a template. The model receives a sanitized evidence list or the gap and allowed tool names. It never receives the raw chat text or session identifiers. The server controls access, timeouts, tool selection checks and rendering. A malformed or repeated plan stops at a handoff. Invalid wording proposals fall back to the supported deterministic template. Look at **Response checker** for that decision.

## API

The UI uses `GET /api/scenarios` to load examples and `POST /api/chat` for each turn. Scout uses the eight HTTP routes below. All money fields use whole US dollars in this demo.

| Method | Route | Request and result |
| --- | --- | --- |
| GET | `/api/me/account/balance` | A1 returns total, available, reason and optional deposit reference |
| GET | `/api/me/deposits` | Filter by `type=CHECK`, positive `amount`, ISO `depositedOn` and `time=morning` or `afternoon`. One match supplies D1 |
| GET | `/api/me/deposits/{id}` | D1 returns a single check with a nullable release estimate. An unknown ID returns 404 |
| GET | `/api/me/trades/unsettled` | T1 reports unsettled trade proceeds |
| GET | `/api/me/transfers/pending` | F1 reports funds reserved for transfers |
| GET | `/api/me/restrictions` | R1 reports funds blocked by an account restriction |
| GET | `/api/me/margin/requirements` | M1 reports the margin reserve |
| POST | `/api/policies/search` | P1 returns the best eligible passage and retrieval metadata, or `{"match":null}` |

Start with a valid chat turn to create a demo session. Banking calls require its `JSESSIONID`. A missing session returns 401 and the denied scenario returns 403. Supplying an account identifier or duplicate filters returns 400. The four hold endpoints return `kind`, `amount` and `currency`, with zero for an inactive hold. The outage scenarios return 503 from the affected API.

Policy search accepts `query` with one of `CHECK`, `ESTIMATE`, `MULTIPLE`, `WIRE` or `MARGIN`. The optional demo flag `archiveOnly` exercises expiry checks. No account ID, chat text or session is required.

### Try the routes locally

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
curl -s -b "$cookies" http://127.0.0.1:8080/api/me/account/balance
curl -s -b "$cookies" 'http://127.0.0.1:8080/api/me/deposits?type=CHECK&amount=1000&depositedOn=2027-01-04'
curl -s -b "$cookies" http://127.0.0.1:8080/api/me/deposits/CHK-47
rm "$cookies"

curl -s http://127.0.0.1:8080/api/policies/search \
  -H 'Content-Type: application/json' -d '{"query":"CHECK"}'
```

Each reply includes `status`, `answer`, `suggestions`, `trace`, `evidence`, `modelCalls`, `provider` and an optional `handoff`. Unknown fields, blank questions and questions over 500 characters are rejected.

| Scenario ID | Expected result |
| --- | --- |
| CHECK | Verified hold with estimate |
| POLICY | Quote a retrieved passage without reading account records |
| BROAD | Account-first explanation |
| NO_DATE | Verified hold without a date |
| MULTIPLE | Clarify morning or afternoon |
| TRADE | T1 confirms unsettled proceeds |
| TRANSFER | F1 confirms a pending transfer |
| RESTRICTED | R1 confirms an account restriction |
| DEPOSIT_OUTAGE | Retain A1 and hand off when the deposit lookup fails |
| MARGIN | Bounded diagnostic finds the reserve |
| UNRESOLVED | Stop after the extra read |
| OUTAGE | No personal claim when the account read fails |
| STALE | Handoff when the policy is expired |
| CONFLICT | Handoff when the deposit and balance disagree |
| DENIED | No account evidence returned |
| AMBIGUOUS | Ask what the customer means before reading any records |

## Development and tests

Run `mvn test` for strict TypeScript checking, a frontend production build, Spring MVC tests, real HTTP calls on a random loopback port, session isolation, retrieval ranking, policy version checks, budget limits and adversarial model proposals. Model tests use stubs and require no network credentials. For frontend hot reload with the backend running on port 8080, run `cd frontend && npm ci && npm run dev` with Node 20 and npm installed. Vite proxies /api to Spring Boot.

- [Controller](src/main/java/com/example/scout/controller/ChatController.java) handles session state and HTTP requests.
- [Agent](src/main/java/com/example/scout/agent/ScoutAgent.java) coordinates the reads and bounded diagnostic path.
- [Response checker](src/main/java/com/example/scout/agent/ResponseChecker.java) verifies templates and citations.
- [Policy index](src/main/java/com/example/scout/rag/PolicyIndex.java) filters and ranks the approved passages.
- [HTTP tests](src/test/java/com/example/scout/ServiceApiTest.java) verify overlapping requests, cookie isolation, filters, timeouts and partial failures.
- [Demo tools](src/main/java/com/example/scout/tools/DemoTools.java) supply the synthetic records.
- [Web client](frontend/src) implements chat, scenario selection and inspection.
- [Test suite](src/test/java/com/example/scout/ScoutTest.java) exercises the workflow and failure paths.
