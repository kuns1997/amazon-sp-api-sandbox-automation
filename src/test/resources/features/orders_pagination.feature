# Step 5 of the seller flow: read the order list, including the parts that only
# break once a result set is large enough to be split across pages.
#
# Tag meaning in this suite:
#   @sandbox  - talks to the real SP-API sandbox. Skipped, not failed, when no
#               credentials are configured.
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
#
# Why both: the static sandbox issues a real NextToken for its documented magic
# value, so the happy path is proven against Amazon itself. But it will not reject a
# follow-up request that dropped the original query parameters, and it has no seller
# with an empty order history. Those are real contract behaviours, so they are
# stubbed rather than left untested.
@orders @pagination
Feature: Paging through the seller's orders

  As a selling partner integration
  I want to page through order results with NextToken
  So that I read every order exactly once, however many there are

  # ---------------------------------------------------------------- positive

  @sandbox
  Scenario: A truncated result set advertises a NextToken
    Given the seller is authenticated with LWA
    When the seller requests the first page of orders for test case "TEST_CASE_200_NEXT_TOKEN"
    Then the response status code is 200
    And the response matches the "orders-list.schema.json" schema
    And the orders page carries a NextToken
    And every order on the page has an Amazon order id

  @sandbox
  Scenario: A complete result set advertises no NextToken
    # The stopping condition. Without this, a client cannot tell "last page" from
    # "page whose token I failed to read", and either loops or truncates.
    Given the seller is authenticated with LWA
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 200
    And the response matches the "orders-list.schema.json" schema
    And the orders page carries no NextToken
    And the orders page contains at least 1 order

  @sandbox
  Scenario: Following a NextToken returns the next page
    Given the seller is authenticated with LWA
    When the seller requests the first page of orders for test case "TEST_CASE_200_NEXT_TOKEN"
    And the seller requests the next page of orders
    Then the response status code is 200
    And the response matches the "orders-list.schema.json" schema
    And every order on the page has an Amazon order id

  @wiremock
  Scenario: Walking a two page result set reads every order exactly once
    # The assertion that makes pagination trustworthy: a page count and a total can
    # both look right while one page was read twice and another skipped entirely.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to return two pages
    When the seller walks every page of orders for test case "TEST_CASE_200_NEXT_TOKEN"
    Then 2 pages of orders were fetched
    And 3 orders were collected in total
    And no order id appears on more than one page

  @wiremock
  Scenario: The final page of a walk stops the traversal
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to return two pages
    When the seller requests the first page of orders for test case "TEST_CASE_200_NEXT_TOKEN"
    And the seller requests the next page of orders
    Then the response status code is 200
    And the orders page carries no NextToken
    And the orders page contains exactly 2 orders

  # ---------------------------------------------------------------- boundary

  @wiremock @boundary
  Scenario: An empty result set is a valid answer, not a failure
    # A seller with no orders in the window is normal. Clients that treat "no rows"
    # as an error are a recurring source of false alarms.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to return an empty page of orders
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 200
    And the response matches the "orders-list.schema.json" schema
    And the orders page contains exactly 0 orders
    And the orders page carries no NextToken

  # ---------------------------------------------------------------- negative

  @wiremock @negative
  Scenario: Dropping the original query parameters on the follow-up request is rejected
    # The classic pagination bug. NextToken is opaque, so it looks like it carries the
    # query with it; Amazon requires the original parameters to be resent alongside it.
    # The symptom is a hard failure on page 2, which a suite that reads one page never sees.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to return two pages
    When the seller requests the first page of orders for test case "TEST_CASE_200_NEXT_TOKEN"
    And the seller requests the next page of orders without resending the original query parameters
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "InvalidInput"
    And the error response explains what went wrong

  @wiremock @negative
  Scenario: A NextToken the service never issued is refused
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to return two pages
    When the seller requests orders for test case "TEST_CASE_200" with a NextToken that was never issued
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "InvalidInput"

  @wiremock @negative
  Scenario: Omitting the required MarketplaceIds is refused
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to return two pages
    When the seller requests orders for test case "TEST_CASE_200" without the required MarketplaceIds
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "InvalidInput"

  @sandbox @negative
  Scenario: The sandbox reports its documented 400 case in the SP-API error envelope
    Given the seller is authenticated with LWA
    When the seller requests the first page of orders for test case "TEST_CASE_400"
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the error response explains what went wrong

  @wiremock @negative
  Scenario: Orders cannot be read without a credential
    # Proves the client genuinely stops sending x-amz-access-token, rather than
    # proving a field in the test helper is null.
    Given the orders endpoint is stubbed to require an access token
    When the seller requests the first page of orders for test case "TEST_CASE_200"
    Then the response status code is 401
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "Unauthorized"
