# Browser coverage of the Seller Dashboard -- a small operator console over the same
# sandbox fixtures the API scenarios assert against.
#
# Tag meaning in this suite:
#   @ui - drives a real Chrome against a local dashboard on loopback. Fully hermetic:
#         no Amazon endpoint is contacted and no credentials are needed.
#
# The tag sits on the Feature, so it applies to every scenario below and is not
# repeated on each one.
#
# Why the dashboard is local rather than Seller Central: SP-API has no user interface,
# and Seller Central is behind a login wall with bot detection that Amazon's terms
# forbid automating. Driving a local console over the same committed fixtures is the
# honest version of this coverage -- it exercises a page object model, explicit waits
# and screenshot-on-failure evidence against a rendering layer that is pinned to the
# same contract as the API tests, so a fixture change breaks both together.
#
# What these scenarios are for: the gap between "the API returned the right JSON" and
# "the operator saw the right thing". Every failure below is a rendering or state bug
# that no amount of API testing would catch.
@ui
Feature: Reviewing orders and stock on the Seller Dashboard

  As a seller operating the business day to day
  I want to see my orders and stock levels on one page
  So that I know what has to ship and what I can still sell

  # ---------------------------------------------------------------- orders

  Scenario: The dashboard opens before any data is requested
    Given the seller opens the dashboard
    Then the dashboard is titled "Seller Dashboard"

  Scenario: Loading orders renders one row per order
    Given the seller opens the dashboard
    When the seller loads their orders
    Then the dashboard shows 2 orders
    And the dashboard lists order "TEST-ORDER-1001"
    And the dashboard lists order "TEST-ORDER-1002"
    And the dashboard reports "2 orders"

  Scenario: Each order's status and channel reach the right row
    # A row count proves rendering happened. This proves it rendered the right thing --
    # which is where an off-by-one row or a field read from the wrong record shows up.
    Given the seller opens the dashboard
    When the seller loads their orders
    Then the dashboard shows 2 orders
    And order "TEST-ORDER-1001" is shown as "Unshipped"
    And order "TEST-ORDER-1001" is shown as fulfilled by "MFN"
    And order "TEST-ORDER-1002" is shown as "Shipped"
    And order "TEST-ORDER-1002" is shown as fulfilled by "AFN"

  # ---------------------------------------------------------------- inventory

  Scenario: Loading inventory renders one row per stocked SKU
    Given the seller opens the dashboard
    When the seller loads their inventory
    Then the dashboard shows 1 stocked SKU
    And the dashboard lists seller SKU "SANDBOX-SKU-001"
    And the dashboard reports "1 SKU"

  # ---------------------------------------------------------------- empty state

  Scenario: A seller with no orders is told so, rather than shown an empty table
    # A table with headers and no rows leaves an operator unable to tell "nothing to
    # ship today" from "this page is broken".
    Given the seller opens the dashboard
    And the seller has no orders in the window
    When the seller loads their orders
    Then the dashboard explains that there are no orders
    And the dashboard reports "0 orders"

  # ---------------------------------------------------------------- failure state

  Scenario: An API failure surfaces as an error rather than as an empty page
    Given the seller opens the dashboard
    When the orders API fails while the dashboard is open
    Then the dashboard shows an error banner
    And no order table is shown

  Scenario: The error banner names the API failure so it can be escalated
    # "Something went wrong" is not actionable. Surfacing the SP-API error code is what
    # lets an operator tell throttling from an outage without opening a browser console.
    Given the seller opens the dashboard
    When the orders API fails while the dashboard is open
    Then the dashboard shows an error banner
    And the error banner names the underlying API error "QuotaExceeded"
