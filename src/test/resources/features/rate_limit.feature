# Step 7 of the seller flow: what SP-API says when it refuses, and what the client
# manages to read from it.
#
# Tag meaning in this suite:
#   @sandbox  - talks to the real SP-API sandbox. Skipped, not failed, when no
#               credentials are configured.
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
#
# Why both, and why the split is exactly here: the sandbox will not return a 429 on
# demand. Waiting for a real throttle is a flaky test wearing an integration test's
# clothes, so the 429 contract is proven against WireMock, while header *parsing* is
# proven against whatever Amazon actually sends. Neither pretends to be the other.
@rate_limit
Feature: Handling SP-API throttling

  As a selling partner integration
  I want to recognise throttling and read how long to wait
  So that being slowed down never becomes being shut out

  # ---------------------------------------------------------------- throttled

  @wiremock
  Scenario: A throttled call is refused with the documented throttling envelope
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to throttle 1 time then succeed, asking for 2 seconds
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 429
    And the response matches the "rate-limit-error.schema.json" schema
    And the response is classified as throttled
    And the SP-API error code is "QuotaExceeded"

  @wiremock
  Scenario: A throttled call states how long the client should wait
    # When the server says how long to wait, honouring it beats any backoff formula:
    # the formula is guessing and the server is not.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to throttle 1 time then succeed, asking for 5 seconds
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 429
    And the response asks the client to wait 5 seconds
    And the response carries an Amazon request id

  # ---------------------------------------------------------------- not throttled

  @wiremock
  Scenario: A successful call advertises a readable request rate
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to succeed with a rate limit header
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 200
    And the advertised rate limit is a positive number of requests per second
    And the response is not classified as throttled

  @wiremock @negative
  Scenario: A client error is not mistaken for throttling
    # Retrying a 400 cannot succeed, so misclassifying one as throttling turns a
    # single bad request into a burst of them against an already unhappy endpoint.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to always fail with status 400
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 400
    And the response is not classified as throttled
    And the SP-API error code is "InvalidInput"

  # ---------------------------------------------------------------- live headers

  @sandbox
  Scenario: Whatever rate limit the sandbox advertises can be parsed
    # Amazon documents x-amzn-RateLimit-Limit as informational and explicitly not
    # guaranteed on every response, so its absence is legal and is not asserted
    # against. What is asserted is that a header which *is* present parses -- an
    # unreadable header is worse than a missing one, because missing is handled.
    Given the seller is authenticated with LWA
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 200
    And any advertised rate limit is readable
    And the response is not classified as throttled
    And the response carries an Amazon request id
