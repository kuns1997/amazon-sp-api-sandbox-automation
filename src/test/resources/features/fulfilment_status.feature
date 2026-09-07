# Step 6 of the seller flow: read one order and decide what still has to happen to it.
#
# Tag meaning in this suite:
#   @sandbox  - talks to the real SP-API sandbox. Skipped, not failed, when no
#               credentials are configured.
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
#
# Fulfilment coverage rides on Orders rather than on a separate shipping API, because
# the two documented sandbox order cases already give two genuinely different states:
#
#   "merchant fulfilled"  MFN, still Unshipped, carries an Easy Ship status
#   "Amazon fulfilled"    AFN, already Shipped, carries no Easy Ship status
#
# The scenarios below name those cases rather than the sandbox's magic order ids.
# SandboxCase owns the translation, and config/sandbox.properties owns the values.
#
# The divergence is the point. A client written against only the first shape reads a
# null for EasyShipShipmentStatus and either throws or reports a shipped order as
# outstanding, so the *absence* is asserted as deliberately as the presence.
@shipments
Feature: Reading an order's fulfilment status

  As a selling partner integration
  I want to know who ships an order and whether it has shipped
  So that I act on the orders that still owe a buyer a delivery

  # ---------------------------------------------------------------- merchant fulfilled

  @sandbox
  Scenario: The sandbox reports its merchant fulfilled order as unshipped
    Given the seller is authenticated with LWA
    When the seller requests order detail for the "merchant fulfilled" case
    Then the response status code is 200
    And the response matches the "order.schema.json" schema
    And the order is fulfilled by "MFN"
    And the order status is "Unshipped"
    And the order carries an Amazon order id

  @wiremock
  Scenario: A merchant fulfilled order still owes the buyer a shipment
    Given the seller holds a stubbed access token
    And the order detail endpoint is stubbed with both fulfilment states
    When the seller requests order detail for the "merchant fulfilled" case
    Then the response status code is 200
    And the response matches the "order.schema.json" schema
    And the order is fulfilled by "MFN"
    And the order still owes the buyer a shipment
    And the order reports an Easy Ship status of "PendingPickUp"
    And the order total is priced in "USD"

  # ---------------------------------------------------------------- Amazon fulfilled

  @sandbox
  Scenario: The sandbox reports its Amazon fulfilled order as shipped
    Given the seller is authenticated with LWA
    When the seller requests order detail for the "Amazon fulfilled" case
    Then the response status code is 200
    And the response matches the "order.schema.json" schema
    And the order is fulfilled by "AFN"
    And the order status is "Shipped"
    And the order carries an Amazon order id

  @wiremock
  Scenario: An Amazon fulfilled order is shipped in full and carries no Easy Ship status
    # Easy Ship is a merchant-fulfilled programme, so this field is absent rather than
    # empty. Asserting the absence is what stops a client treating "no status" as
    # "not yet shipped" on every AFN order it ever sees.
    Given the seller holds a stubbed access token
    And the order detail endpoint is stubbed with both fulfilment states
    When the seller requests order detail for the "Amazon fulfilled" case
    Then the response status code is 200
    And the response matches the "order.schema.json" schema
    And the order is fulfilled by "AFN"
    And the order has been shipped in full
    And the order reports no Easy Ship status
    And the order total is priced in "EUR"

  # ---------------------------------------------------------------- negative

  @sandbox @negative
  Scenario: The sandbox reports its documented order lookup failure
    Given the seller is authenticated with LWA
    When the seller requests order detail for the "invalid order id" case
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the error response explains what went wrong

  @wiremock @negative
  Scenario: An invalid order id is refused in the SP-API error envelope
    Given the seller holds a stubbed access token
    And the order detail endpoint is stubbed with both fulfilment states
    When the seller requests order detail for the "invalid order id" case
    Then the response status code is 400
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "InvalidInput"

  @wiremock @negative
  Scenario: An order id that does not exist is a 404 rather than an empty order
    # The dangerous alternative is a 200 carrying an empty payload, which a client
    # reads as a real order with every field missing.
    Given the seller holds a stubbed access token
    And the order detail endpoint is stubbed with both fulfilment states
    When the seller requests order detail for the "unknown order id" case
    Then the response status code is 404
    And the response matches the "sp-api-error.schema.json" schema
    And the SP-API error code is "NotFound"
