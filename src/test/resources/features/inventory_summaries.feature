# Step 4 of the seller flow: read FBA stock levels.
#
# Tag meaning in this suite:
#   @sandbox  - talks to the real SP-API sandbox. Skipped, not failed, when no
#               credentials are configured.
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
#
# FBA Inventory is a *dynamic* sandbox ("x-amzn-api-sandbox": {"dynamic": {}}), not a
# static one. There is no seeded data behind it, so inventorySummaries can legitimately
# come back empty and quantities are whatever the account happens to hold.
#
# That is why the split below is not arbitrary: @sandbox scenarios assert the response
# *contract*, and @wiremock scenarios assert specific numbers. Asserting
# "fulfillableQuantity is 12" against a dynamic sandbox produces a test that passes
# today and fails next week with no defect behind it -- which teaches people to ignore
# the suite, and is worse than not testing it at all.
@inventory
Feature: Reading FBA inventory summaries

  As a selling partner integration
  I want to read my fulfilment stock levels
  So that I never promise a buyer inventory that is not there

  # ---------------------------------------------------------------- contract

  @sandbox
  Scenario: The sandbox returns a well formed inventory envelope
    Given the seller is authenticated with LWA
    When the seller requests their FBA inventory summaries
    Then the response status code is 200
    And the response matches the "inventory-summaries.schema.json" schema
    And the inventory response carries a summaries array
    And each inventory summary's quantities are internally consistent

  @sandbox
  Scenario: Narrowing inventory to one seller SKU stays within contract
    Given the seller is authenticated with LWA
    When the seller requests FBA inventory for seller SKU "SANDBOX-SKU-001"
    Then the response status code is 200
    And the response matches the "inventory-summaries.schema.json" schema
    And the inventory response carries a summaries array

  # ---------------------------------------------------------------- fixed data

  @wiremock
  Scenario: A stocked SKU reports its quantities
    Given the seller holds a stubbed access token
    And the inventory endpoint is stubbed to return one summary
    When the seller requests their FBA inventory summaries
    Then the response status code is 200
    And the response matches the "inventory-summaries.schema.json" schema
    And the inventory response contains exactly 1 summary
    And the inventory summary for "SANDBOX-SKU-001" reports 12 fulfillable units
    And every inventory summary identifies a seller SKU

  @wiremock
  Scenario: Inventory is reported at the granularity that was requested
    # A service that silently widened the granularity returns numbers that look
    # plausible and describe a different scope than the caller asked for -- the kind
    # of defect that reaches a stock report as an over-count nobody can explain.
    Given the seller holds a stubbed access token
    And the inventory endpoint is stubbed to return one summary
    When the seller requests their FBA inventory summaries
    Then the response status code is 200
    And the inventory response echoes the requested marketplace granularity

  @wiremock
  Scenario: A summary's total and its breakdown agree with each other
    # totalQuantity is reported alongside the breakdown rather than derived from it,
    # so the two can disagree. Whichever a downstream report reads then decides
    # whether stock looks available. A schema cannot catch this; arithmetic can.
    Given the seller holds a stubbed access token
    And the inventory endpoint is stubbed to return one summary
    When the seller requests their FBA inventory summaries
    Then the response status code is 200
    And each inventory summary's quantities are internally consistent
    And every inventory summary identifies a seller SKU
