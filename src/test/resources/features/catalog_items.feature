# Step 3 of the seller flow: find an item in Amazon's catalogue and read it back.
#
# Tag meaning in this suite:
#   @sandbox  - talks to the real SP-API sandbox. Skipped, not failed, when no
#               credentials are configured.
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
#
# The static sandbox matches searchCatalogItems on exact magic values -- the keyword
# string, the marketplace and the full includedData set. None of those appear in this
# file: the keyword, ASIN and marketplace come from config/sandbox.properties, and the
# includedData set from CatalogClient. A scenario that restated them would be a
# scenario that could silently drift out of agreement with the client.
@catalog
Feature: Searching and reading the Amazon catalogue

  As a selling partner integration
  I want to search the catalogue and read an item back by ASIN
  So that I can match my own listings to Amazon's product records

  # ---------------------------------------------------------------- positive

  @sandbox
  Scenario: The documented sandbox keyword search returns its seeded item
    Given the seller is authenticated with LWA
    When the seller searches the catalog for the sandbox keywords
    Then the response status code is 200
    And the response matches the "catalog-search.schema.json" schema
    And the catalog results include the configured ASIN
    And every catalog result carries an ASIN

  @wiremock
  Scenario: A search reports a result count that matches the items it returned
    # Two independent claims about the same answer. A client that paginates on the
    # count while reading the array drops or duplicates items when they disagree.
    Given the seller holds a stubbed access token
    And the catalog search endpoint is stubbed to return one item
    When the seller searches the catalog for the sandbox keywords
    Then the response status code is 200
    And the response matches the "catalog-search.schema.json" schema
    And the catalog search returns 1 result
    And the reported result count matches the number of items returned

  @wiremock
  Scenario: Catalog returns its payload at the top level, unlike Orders
    # Orders and Sellers nest everything under "payload"; Catalog does not. That
    # inconsistency between SP-API versions is a real parsing bug, and a client that
    # assumes the wrong shape reads null and reports "no results" instead of failing.
    Given the seller holds a stubbed access token
    And the catalog search endpoint is stubbed to return one item
    When the seller searches the catalog for the sandbox keywords
    Then the response status code is 200
    And the catalog payload is at the top level rather than under payload
    And the catalog results include the configured ASIN

  @wiremock
  Scenario: An item looked up by ASIN comes back with its descriptive data
    Given the seller holds a stubbed access token
    And the catalog item endpoint is stubbed to return an item
    When the seller looks up the configured catalog item
    Then the response status code is 200
    And the response matches the "catalog-item.schema.json" schema
    And the catalog item has the configured ASIN
    And the catalog item reports a brand and an item name
    And the catalog item lists at least 1 identifier

  # ---------------------------------------------------------------- negative

  @sandbox @negative
  Scenario: The sandbox refuses a catalog search with no marketplace
    Given the seller is authenticated with LWA
    When the seller searches the catalog without a marketplace
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the error response explains what went wrong

  @wiremock @negative
  Scenario: A catalog search without marketplaceIds is rejected rather than defaulted
    # The failure worth guarding is a client that quietly supplies a default
    # marketplace: it returns plausible results for the wrong region, and nothing
    # about the response says so.
    Given the seller holds a stubbed access token
    And the catalog search endpoint is stubbed to return one item
    When the seller searches the catalog without a marketplace
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "InvalidInput"
    And the error response explains what went wrong

  @wiremock @negative
  Scenario: A well formed ASIN that Amazon does not hold is a 404, not an empty item
    Given the seller holds a stubbed access token
    And the catalog item endpoint is stubbed to hold no such ASIN
    When the seller looks up an ASIN that Amazon does not hold
    Then the response status code is 404
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "NotFound"
