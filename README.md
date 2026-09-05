# amazon-sp-api-sandbox-automation

API test automation for the **Amazon Selling Partner API (SP-API) sandbox** — built with Java 17, REST Assured, Cucumber BDD, JUnit 5, Allure, Jackson and JSON Schema validation, running in GitHub Actions.

This suite goes past happy-path CRUD. It covers the things that actually break integrations with a large commerce API: OAuth token lifecycle, malformed credentials, cursor pagination, fulfilment-state divergence, throttling, and retry-with-backoff under upstream failure.

---

## ⚠️ Sandbox only

This project talks **exclusively** to the SP-API sandbox.

- No production Amazon endpoint is ever called.
- No orders are placed, and no real customer or seller data is used.
- `ConfigManager` **rejects any base URL whose host does not begin with `sandbox.`** — a stray production hostname fails fast at startup instead of reaching the live API.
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
| Reporting | Allure 2.25.0 |
| JSON | Jackson 2.16.2 |
| Schema validation | `io.rest-assured:json-schema-validator` |
| Failure injection | WireMock 3.5.4 |
| CI | GitHub Actions |

---

## Prerequisites

- **A JDK 17 or newer.** No Maven install needed — `./mvnw` bootstraps it on first run.
- **SP-API sandbox credentials are optional.** Scenarios tagged `@live` skip with a clear message when credentials are absent, so a fresh clone runs green immediately.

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
./mvnw test -Dcucumber.filter.tags="@auth"               # one area
./mvnw test -Dcucumber.filter.tags="@negative"           # negative paths only
./mvnw test -Dcucumber.filter.tags="@orders and @negative"
./mvnw test -Dcucumber.filter.tags="not @live"           # offline only, no credentials
```

On Windows `cmd`/PowerShell use `mvnw.cmd` instead of `./mvnw`.

### Tags

| Tag | Covers |
|---|---|
| `@auth` | LWA access-token generation and token lifecycle |
| `@catalog` | Catalog item search and lookup |
| `@inventory` | FBA inventory summaries |
| `@orders` | Order retrieval and `NextToken` pagination |
| `@shipments` | Shipment / fulfilment-status validation |
| `@rate_limit` | `x-amzn-RateLimit-Limit` header handling and 429 classification |
| `@retry` | Exponential backoff, jitter, max-retry exhaustion |
| `@negative` | Invalid / missing / expired tokens, bad params, error-body shape |
| `@live` | Requires real sandbox credentials; skips cleanly without them |
| `@wip` | Excluded from the default run |

### Reports

```bash
./mvnw test
./mvnw allure:serve      # opens the Allure report in a browser
```

---

## Project structure

```
src/test/java/com/portfolio/spapi/
├── config/       ConfigManager, Region        — env-var config + sandbox-host guard
├── auth/         LwaClient, AccessToken, TokenCache
├── clients/      SpApiClient, OrdersClient, CatalogClient, InventoryClient
├── resilience/   RetryPolicy, RetryableExecutor
├── ratelimit/    RateLimitHeader
├── wiremock/     WireMockLifecycle           — deterministic 429 / 5xx injection
├── context/      TestContext                 — per-scenario state (PicoContainer)
├── hooks/        Hooks                       — token bootstrap, stub lifecycle, Allure
├── support/      SchemaValidator, Json
├── stepdefs/     Auth, Catalog, Inventory, Orders, Shipment, RateLimit, Retry, Error
└── runners/      RunCucumberTest             — JUnit 5 @Suite

src/test/resources/
├── features/     one .feature per capability, tagged as above
├── schemas/      JSON Schemas asserted against every response body
└── config/       non-secret defaults only
```

---

## Sandbox test-case reference

The SP-API **static** sandbox matches on exact magic parameter values rather than
real data, so these strings are load-bearing. Verified against the official
[`amzn/selling-partner-api-models`](https://github.com/amzn/selling-partner-api-models)
model files.

| Operation | Request | Expected |
|---|---|---|
| `GET /orders/v0/orders` | `CreatedAfter=TEST_CASE_200`, `MarketplaceIds=ATVPDKIKX0DER` | 2 orders, no `NextToken` |
| `GET /orders/v0/orders` | `CreatedAfter=TEST_CASE_200_NEXT_TOKEN` | page 1 + `NextToken=2YgYW55IGNhcm5hbCBwbGVhc3VyZS4` |
| `GET /orders/v0/orders` | same + that `NextToken` echoed back | final page, no `NextToken` |
| `GET /orders/v0/orders` | `CreatedAfter=TEST_CASE_400` | `400` / `InvalidInput` |
| `GET /orders/v0/orders/{id}` | `TEST_CASE_200` | `Unshipped` / `MFN` / `EasyShipShipmentStatus=PendingPickUp` |
| `GET /orders/v0/orders/{id}` | `TEST_CASE_IBA_200` | `Shipped` / `AFN` / `EUR` |
| `GET /orders/v0/orders/{id}` | `TEST_CASE_400` | `400` / `InvalidInput` |
| `GET /catalog/2022-04-01/items` | `keywords=samsung,tv` + `marketplaceIds=ATVPDKIKX0DER` + 9 `includedData` values | 1 result, ASIN `B07N4M94X4` |
| `GET /catalog/2022-04-01/items` | same but `marketplaceIds=""` | `400`, "missing or invalid parameters" |

Two consequences worth knowing before you read the tests:

- **FBA Inventory is a _dynamic_ sandbox** (`"x-amzn-api-sandbox": {"dynamic": {}}`), not static. There is no seeded data, so `inventorySummaries` can legitimately come back **empty**. Inventory tests therefore assert schema and structure — never specific quantities.
- **Fulfilment-status coverage rides on Orders.** `TEST_CASE_200` (MFN / Unshipped) versus `TEST_CASE_IBA_200` (AFN / Shipped) yields two genuinely different fulfilment states without needing a second API.

---

## Requirement coverage

| # | Requirement | Where | Tag |
|---|---|---|---|
| 1 | LWA OAuth access-token generation | `LwaClient`, `auth_token.feature` | `@auth` |
| 2 | Invalid / missing / expired token handling | `auth_negative.feature` | `@auth @negative` |
| 3 | Catalog item lookup | `catalog_items.feature` | `@catalog` |
| 4 | Inventory retrieval | `inventory_summaries.feature` | `@inventory` |
| 5 | Order retrieval with pagination | `orders_pagination.feature` | `@orders` |
| 6 | Shipment / fulfilment-status validation | `fulfilment_status.feature` | `@shipments` |
| 7 | Rate-limit response handling | `rate_limit.feature` | `@rate_limit` |
| 8 | Retry with exponential backoff | `retry_backoff.feature` | `@retry` |
| 9 | JSON schema validation | `SchemaValidator` + `schemas/` | all |
| 10 | Error-response validation | `ErrorSteps`, `error-response.schema.json` | `@negative` |

### Why WireMock is here

The sandbox will not return `429` on demand, so requirements 7 and 8 cannot be
proven against it deterministically. Throttling and backoff are verified against
WireMock scenario stubs (`429`-then-`200`, and repeated `503` to exhaust retries),
while header parsing is asserted against real sandbox responses. Live-API tests
and failure-injection tests are tagged separately so a sandbox hiccup can never
mask a genuine retry-logic regression.

---

## CI

`.github/workflows/ci.yml` runs on push and pull request:

- **offline job** — everything tagged `not @live`. No secrets, always runs, including on forks.
- **live-sandbox job** — `@live` scenarios, using repository secrets for the LWA credentials. Skips cleanly when the secrets are not configured.

Allure results are uploaded as a build artifact from both jobs.

Configure these repository secrets to enable the live job:
`SP_API_LWA_CLIENT_ID`, `SP_API_LWA_CLIENT_SECRET`, `SP_API_LWA_REFRESH_TOKEN`.

---

## Future improvements

- Circuit-breaker coverage: stop calling an upstream entirely after N consecutive failures instead of retrying forever.
- Contract-drift detection by diffing live sandbox responses against the committed schemas in CI.
- Grantless (`client_credentials`) token flow for the Notifications API.
- Extend fulfilment coverage to Shipping API v2 once its sandbox cases are confirmed.
