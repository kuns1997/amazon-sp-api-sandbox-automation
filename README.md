# amazon-sp-api-sandbox-automation

Test automation for the **Amazon Selling Partner API (SP-API) sandbox** — Java 17, REST Assured, Cucumber BDD, JUnit 5, Selenium, WireMock, Allure, and JSON Schema validation, running in GitHub Actions.

This suite goes past happy-path CRUD. It covers the things that actually break integrations with a large commerce API: OAuth token lifecycle, malformed credentials, cursor pagination, fulfilment-state divergence, throttling, and retry-with-backoff under upstream failure.

---

## ⚠️ Sandbox only

This project talks **exclusively** to the SP-API sandbox.

- No production Amazon endpoint is ever called.
- No orders are placed, and no real customer or seller data is used.
- `ConfigManager` **rejects any base URL whose host does not begin with `sandbox.`** (loopback is allowed, for the local stub and dashboard) — a stray production hostname fails fast at startup instead of reaching the live API.
- All sandbox responses are canned fixtures served by Amazon, not real records.

Credentials live in environment variables only. `.env` is gitignored; `.env.example` contains placeholders and nothing else.

---

## Tech stack

| Concern | Choice |
|---|---|
| Language | Java 17 (`maven.compiler.release=17`) |
| Build | Maven, via the committed Maven Wrapper (`./mvnw`) |
| HTTP client | REST Assured 5.4.0 |
| BDD | Cucumber 7.15.0 (JUnit Platform engine + PicoContainer DI) |
| Test engine | JUnit 5 (Jupiter 5.10.2) |
| Browser | Selenium 4.25.0 (Chrome, headless by default) |
| Reporting | Allure 2.25.0 + Cucumber HTML/JSON |
| JSON | Jackson 2.16.2 |
| Schema validation | `io.rest-assured:json-schema-validator` |
| Failure injection | WireMock 3.5.4 |
| CI | GitHub Actions, and a Jenkins pipeline (`Jenkinsfile`) |

---

## Prerequisites

- **A JDK 17 or newer.** No Maven install needed — `./mvnw` bootstraps it on first run.
- **Google Chrome**, for the `@ui` scenarios. Selenium 4.6+ resolves a matching driver itself; there is no driver binary to install or commit.
- **SP-API sandbox credentials are optional.** Scenarios tagged `@sandbox` skip with a clear message when credentials are absent, so a fresh clone runs green immediately.

To get credentials you need a registered Amazon developer profile and a self-authorised SP-API application (Seller Central → Apps & Services → Develop apps). That approval is a process on Amazon's side, not something this repo can shortcut.

---

## Setup

```bash
git clone <this-repo>
cd amazon-sp-api-sandbox-automation
cp .env.example .env      # then fill in your own sandbox values
```

Point the wrapper at your JDK if `java` is not on your `PATH`:

```bash
export JAVA_HOME="/c/Users/<you>/.jdks/<your-jdk>"   # Git Bash on Windows
```

Secrets are read from the process environment. Load `.env` into your shell before running:

```bash
set -a && . ./.env && set +a
```

---

## Running tests

```bash
./mvnw test                                              # everything runnable
./mvnw test -Dcucumber.filter.tags="not @sandbox"        # offline only, no credentials
./mvnw test -Dcucumber.filter.tags="@auth"               # one area
./mvnw test -Dcucumber.filter.tags="@orders and @negative"
./mvnw test -Dcucumber.filter.tags="@ui"                 # browser scenarios only
```

On Windows `cmd`/PowerShell use `mvnw.cmd` instead of `./mvnw`.

To watch the browser scenarios rather than run them headless:

```bash
./mvnw test -Dcucumber.filter.tags="@ui" -DSP_API_UI_HEADLESS=false
```

### Tags

Every scenario declares **one execution-environment tag**, and `FeatureFileTest` fails the build if any scenario does not. An untagged scenario neither skips cleanly without credentials nor gets a stub, so on a fresh clone it fails with a configuration error that reads exactly like a genuine regression.

| Tag | Meaning | In CI? |
|---|---|---|
| `@sandbox` | Talks to the real SP-API sandbox. **Skips**, not fails, without credentials | yes |
| `@wiremock` | Hermetic, against a local WireMock stub of SP-API | yes |
| `@ui` | Hermetic, drives Chrome against the local dashboard and storefront on loopback | yes |
| `@shop` | Drives **live Amazon** with real shopper credentials. Skips without them | **no** |
| `@external` | Drives **saucedemo.com**, a third party's deployed site | **no** |

`@shop` and `@external` are excluded from CI and from the default `./mvnw test`, because
both depend on markup this repository does not control. Their red can mean "someone else
redeployed" rather than "this code is wrong", and a merge gate that fires on that teaches
people to ignore it. Run them deliberately:

```bash
./mvnw test -Dcucumber.filter.tags="@external"
./mvnw test -Dcucumber.filter.tags="@shop" -DSP_API_UI_HEADLESS=false
```

Area tags, used for filtering:

| Tag | Covers |
|---|---|
| `@auth` | LWA access-token generation and token lifecycle |
| `@catalog` | Catalog item search and lookup |
| `@inventory` | FBA inventory summaries |
| `@orders` / `@pagination` | Order retrieval and `NextToken` pagination |
| `@shipments` | Fulfilment-status validation |
| `@rate_limit` | `x-amzn-RateLimit-Limit` handling and 429 classification |
| `@retry` | Exponential backoff, retry-after precedence, attempt exhaustion |
| `@checkout` | The storefront purchase journey, ending in a placed order |
| `@negative` | Invalid / missing / expired credentials, bad params, error-body shape |
| `@boundary` | Empty result sets and other edge cases |
| `@wip` | Excluded from the default run — and `FeatureFileTest` fails if any scenario carries it |

### Reports

```bash
./mvnw test
./mvnw allure:serve      # opens the Allure report in a browser
```

Cucumber's own HTML and JSON reports land in `target/cucumber-reports/`.

Failed scenarios attach evidence automatically: the redacted response body, headers and Amazon `x-amzn-RequestId` for API scenarios, and a **screenshot plus the rendered DOM** for `@ui` scenarios. Access tokens are redacted everywhere, including in failure messages — REST Assured's `enableLoggingOfRequestAndResponseIfValidationFails()` is deliberately **not** used, because it dumps live credentials into CI logs.

---

## Project structure

```
src/test/java/com/portfolio/spapi/
├── config/       ConfigManager, Region        — env-var config + sandbox-host guard
├── auth/         LwaClient, LwaCredentials, AccessToken, TokenCache
├── clients/      SpApiClient, OrdersClient, CatalogClient, InventoryClient, SellersClient
├── session/      SellerSession               — log in / log out through the token cache
├── resilience/   RetryPolicy, RetryableExecutor, RetryAttempt
├── ratelimit/    RateLimitHeader
├── wiremock/     WireMockLifecycle, SpApiStubs — deterministic 429 / 5xx / 404 injection
├── ui/           LocalUiServer, BrowserSession — local dashboard + shared Chrome
├── pages/        BasePage, SellerDashboardPage — Page Object Model
├── context/      TestContext                 — per-scenario state (PicoContainer)
├── hooks/        Hooks, UiHooks              — token bootstrap, stubs, Allure evidence
├── support/      SchemaValidator, Json, Fixtures, Redact
├── features/     FeatureFileTest             — feature-file hygiene checks
├── stepdefs/     Auth, Sellers, Orders, Catalog, Inventory, Fulfilment,
│                 RateLimit, Retry, Error, Response, Dashboard, + stub steps
└── runners/      RunCucumberTest             — JUnit 5 @Suite

src/test/resources/
├── features/     one .feature per capability, tagged as above
├── schemas/      JSON Schemas asserted against every response body
├── fixtures/     canned bodies, served by the stubs and the dashboard
├── ui/           dashboard.html              — the local Seller Dashboard
└── config/       non-secret defaults only
```

---

## Sandbox test-case reference

The SP-API **static** sandbox matches on exact magic parameter values rather than
real data, so these strings are load-bearing. Verified against the official
[`amzn/selling-partner-api-models`](https://github.com/amzn/selling-partner-api-models)
model files.

**None of these values appear in a feature file or a step definition.** They live in
`config/sandbox.properties` and are addressed by name through `SandboxCase`, so a
scenario reads `for the "paginated" case` rather than `TEST_CASE_200_NEXT_TOKEN`. Two
reasons: the magic value says nothing about what the case is *for*, and restating it in
a dozen scenarios means a rename is a find-and-replace with no compiler to catch a miss.
Test data — the ASIN, seller SKU and search keywords — is externalised the same way and
read via `ConfigManager`, so pointing the suite at different seeded data needs no code
change.

Expected values stay in the scenarios. `order "TEST-ORDER-1001" is shown as "Unshipped"`
is a specification, not configuration; reading it from the same fixture the dashboard
renders would make the assertion say only that the fixture equals itself.

| Operation | Request | Expected |
|---|---|---|
| `GET /orders/v0/orders` | `CreatedAfter=TEST_CASE_200`, `MarketplaceIds=ATVPDKIKX0DER` | 2 orders, no `NextToken` |
| `GET /orders/v0/orders` | `CreatedAfter=TEST_CASE_200_NEXT_TOKEN` | page 1 + `NextToken=2YgYW55IGNhcm5hbCBwbGVhc3VyZS4` |
| `GET /orders/v0/orders` | same + that `NextToken` echoed back | final page, no `NextToken` |
| `GET /orders/v0/orders` | `CreatedAfter=TEST_CASE_400` | `400` / `InvalidInput` |
| `GET /orders/v0/orders/{id}` | `TEST_CASE_200` | `Unshipped` / `MFN` / `EasyShipShipmentStatus=PendingPickUp` |
| `GET /orders/v0/orders/{id}` | `TEST_CASE_IBA_200` | `Shipped` / `AFN` |
| `GET /orders/v0/orders/{id}` | `TEST_CASE_400` | `400` / `InvalidInput` |
| `GET /catalog/2022-04-01/items` | `keywords=samsung,tv` + `marketplaceIds=ATVPDKIKX0DER` + 9 `includedData` values | 1 result, ASIN `B07N4M94X4` |
| `GET /catalog/2022-04-01/items` | same but `marketplaceIds` omitted | `400`, invalid input |

Two consequences worth knowing before you read the tests:

- **FBA Inventory is a _dynamic_ sandbox** (`"x-amzn-api-sandbox": {"dynamic": {}}`), not static. There is no seeded data, so `inventorySummaries` can legitimately come back **empty**. `@sandbox` inventory scenarios therefore assert schema and structure — never a specific quantity. Quantities are asserted against WireMock, where the data is fixed.
- **Fulfilment-status coverage rides on Orders.** `TEST_CASE_200` (MFN / Unshipped) versus `TEST_CASE_IBA_200` (AFN / Shipped) yields two genuinely different fulfilment states without needing a second API.

---

## Requirement coverage

| # | Requirement | Feature file | Tag |
|---|---|---|---|
| 1 | LWA OAuth access-token generation | `seller_authentication.feature` | `@auth` |
| 2 | Invalid / missing / expired token handling | `seller_authentication.feature` | `@auth @negative` |
| 3 | Catalog item search and lookup | `catalog_items.feature` | `@catalog` |
| 4 | Inventory retrieval | `inventory_summaries.feature` | `@inventory` |
| 5 | Order retrieval with pagination | `orders_pagination.feature` | `@orders` |
| 6 | Fulfilment-status validation | `fulfilment_status.feature` | `@shipments` |
| 7 | Rate-limit response handling | `rate_limit.feature` | `@rate_limit` |
| 8 | Retry with exponential backoff | `retry_backoff.feature` | `@retry` |
| 9 | Browser coverage of the operator view | `seller_dashboard.feature` | `@ui` |
| 9a | Purchase journey ending in a placed order, API-verified | `storefront_purchase.feature` | `@ui @checkout` |
| 9b | Purchase journey against a live third-party site | `saucedemo_checkout.feature` | `@external` |
| 9c | Purchase journey against live Amazon, stopping at review | `shopper_purchase_journey.feature` | `@shop` |
| 10 | JSON schema validation | `SchemaValidator` + `schemas/` | all |
| 11 | Error-response validation | `ErrorSteps` + `sp-api-error.schema.json` | `@negative` |

### Why WireMock is here

The sandbox will not return `429` on demand, and it cannot be told to fail exactly
twice and then succeed. Requirements 7 and 8 therefore cannot be proven against it
deterministically — waiting for a real throttle is a flaky test wearing an integration
test's clothes. Throttling and backoff are verified against WireMock scenario stubs,
while header parsing is asserted against real sandbox responses. Live-API tests and
failure-injection tests are tagged separately so a sandbox hiccup can never mask a
genuine retry-logic regression.

### Why the browser tests drive a local dashboard

SP-API is a REST API with no user interface of its own, and Seller Central cannot be
automated: it sits behind a login wall with bot detection, and driving it would be
against Amazon's terms. So `@ui` scenarios drive a small **Seller Dashboard**
(`src/test/resources/ui/dashboard.html`) served on loopback, which renders the *same
committed fixtures* the API scenarios assert against.

That is scaffolding, and worth naming as such. What it demonstrates is real — a Page
Object Model with no locator outside the page class, explicit waits rather than sleeps,
screenshot-and-DOM evidence on failure, and a rendering layer pinned to the same
fixtures as the API tests, so a contract change breaks both together. What it is not is
a test of anything Amazon ships.

The scenarios cover the gap between "the API returned the right JSON" and "the operator
saw the right thing": per-row field mapping, the empty-result state, and whether an API
failure surfaces as a named error or as a blank page.

---

## CI

`.github/workflows/ci.yml` runs on push and pull request:

- **offline job** — everything tagged `not @sandbox`: unit tests, `@wiremock` and `@ui`. No secrets, so it also runs on forked pull requests.
- **live-sandbox job** — `@sandbox` scenarios, using repository secrets. Skips with an explicit note in the job summary when the secrets are not configured, rather than failing or passing silently.

Allure results are uploaded as a build artifact from both jobs; Cucumber reports
(including UI failure screenshots) are uploaded when the offline job fails.

Configure these repository secrets to enable the live job:
`SP_API_LWA_CLIENT_ID`, `SP_API_LWA_CLIENT_SECRET`, `SP_API_LWA_REFRESH_TOKEN`.

---

## Running in Jenkins

`Jenkinsfile` at the repo root defines a declarative pipeline that mirrors the GitHub
Actions workflow: same tag split, same "offline always runs, live needs credentials"
rule. Two CI systems that disagree about what a green build means are worse than one.

### One-time Jenkins setup

**1. Plugins** — *Manage Jenkins → Plugins → Available*:

| Plugin | Why |
|---|---|
| **Allure** | Publishes the report. Without it the `allure` step fails the build. |
| **Timestamper** | The pipeline's `timestamps()` option. Missing it fails the build at load time, before any stage runs. |
| **Workspace Cleanup** | The pipeline's `cleanWs()` step. |
| Pipeline | Usually preinstalled |
| Git | Usually preinstalled |

The middle two are easy to overlook because the failure they produce — a Groovy error
about an unknown method, before a single stage starts — reads like a broken `Jenkinsfile`
rather than a missing plugin.

**2. Tools** — *Manage Jenkins → Tools*. The pipeline references these **by name**, so
the names must match or be changed in the `environment` block:

| Type | Name to use | Notes |
|---|---|---|
| JDK | `jdk17` | Install automatically, or point at a local JDK 17+ |
| Allure Commandline | `allure` | *Allure Commandline installations* → Add → install automatically, version 2.25.0 |

**3. Chrome** — the `@ui` scenarios drive real Chrome. Install it on whichever node runs
the job. There is no driver to install: Selenium Manager resolves a matching
chromedriver itself.

**4. Credentials** (optional, only for the `all` suite) — *Manage Jenkins → Credentials*,
add three **Secret text** entries with these exact IDs:

```
sp-api-lwa-client-id
sp-api-lwa-client-secret
sp-api-lwa-refresh-token
```

They are bound as environment variables at run time and never appear in the console log
or as build parameters.

### Creating the job

*New Item → Pipeline* → under **Pipeline**, choose *Pipeline script from SCM*, set SCM to
Git, point it at this repository, and set **Script Path** to `Jenkinsfile`.

### Running it

The job takes two parameters:

| Parameter | Meaning |
|---|---|
| `SUITE` | `offline` (default — unit + `@wiremock` + `@ui`, no credentials), `all` (adds `@sandbox`), `ui-only`, `api-only` |
| `HEADLESS` | Leave ticked. A Jenkins agent normally has no display, so unticking it makes every `@ui` scenario fail with `SessionNotCreatedException`. |

### The Allure report

Published automatically on every build, pass or fail, from `target/allure-results`. A
link appears in the build sidebar and on the job page, with trend graphs across builds
once you have more than one.

Ordering in the `post` block is deliberate: JUnit results are recorded **before** the
Allure step, so a misconfigured Allure tool costs you the report but not the test
results. Failed `@ui` scenarios carry a screenshot and the rendered DOM as attachments;
the Cucumber HTML report is archived as a build artifact alongside.

### If the build fails before any test runs

Almost always a missing tool rather than a broken test:

- `./mvnw: Permission denied` (exit 126) — the wrapper lost its executable bit. Fix with
  `git update-index --chmod=+x mvnw`.
- `No such DSL method 'allure'` / `'timestamps'` / `'cleanWs'` — the matching **plugin**
  is not installed. These fail at pipeline-load time, so no stage appears in the build.
- `No tool named allure found` — the plugin is installed but the **Allure Commandline**
  tool is not configured, or is named something else.
- Every `@ui` scenario fails with `SessionNotCreatedException` — no Chrome on the agent,
  or `HEADLESS` was unticked.

---

## Feature-file hygiene, enforced

`FeatureFileTest` runs as an ordinary JUnit test and fails the build on:

- two scenarios sharing a name;
- two scenarios with an identical sequence of steps — the check that catches a copied
  scenario someone renamed;
- a scenario with no execution-environment tag;
- a scenario with no `Then` step, which passes as long as nothing throws;
- any scenario parked behind `@wip`.

Enforcing this in a test rather than in review means it stays true. A reviewer notices a
duplicate on the day it is added; a test notices it on the day it is added and every day
after.

---

## Known gaps

Stated rather than quietly omitted:

- `InventoryClient.getSummariesWithoutGranularity()` is written but not yet asserted
  against. It is the "missing required parameter" case, and the dynamic FBA sandbox's
  exact response has not been confirmed against live credentials — an assertion guessed
  at here would be worse than none.
- `@ui` scenarios share one Chrome instance across the run, with cookies deleted and the
  browser returned to a blank page between scenarios. `localStorage` and
  `sessionStorage` are deliberately **not** cleared — the dashboard writes neither. That
  is a speed trade-off documented in `BrowserSession`, and it would need revisiting the
  moment the dashboard grows a login or any persisted client state.

## Future improvements

- Circuit-breaker coverage: stop calling an upstream entirely after N consecutive failures instead of retrying forever.
- Contract-drift detection by diffing live sandbox responses against the committed schemas in CI.
- Extend fulfilment coverage to Shipping API v2 once its sandbox cases are confirmed.
