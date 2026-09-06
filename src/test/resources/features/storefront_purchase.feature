# The complete purchase journey on the local Sandbox Storefront: sign in, browse, add
# to basket, checkout, pay, and place the order.
#
# Tag meaning in this suite:
#   @ui - drives a real Chrome against a local storefront on loopback. Fully hermetic:
#         no Amazon endpoint is contacted and no credentials are needed.
#
# Why the order can actually be placed here, when the @shop scenarios stop at the
# review screen: the "payment gateway" is a prefix check in LocalUiServer. One card
# number is accepted, one is declined, and nothing is charged. Against a real
# storefront that final click spends real money, so it is not automated there.
#
# The scenario worth reading is the last one. It is the only place in this suite where
# the browser and the API assert on the same fact: Selenium reads the order number off
# the confirmation screen, and REST Assured then finds that exact id in the Orders API.
# Neither half is enough on its own -- an order that fails to persist renders the same
# confirmation page as one that succeeds.
@ui @checkout
Feature: Buying a product on the storefront

  As a signed-in customer
  I want to put a product in my basket and pay for it
  So that the order actually exists, and not merely on the screen that told me so

  # ---------------------------------------------------------------- sign in

  Scenario: A customer signs in and is greeted by name
    Given the customer opens the storefront
    When the customer signs in with valid credentials
    Then the storefront greets the customer by name

  @negative
  Scenario: A wrong password is refused rather than waved through
    Given the customer opens the storefront
    When the customer signs in with the wrong password
    Then the storefront refuses the sign in

  # ---------------------------------------------------------------- basket

  Scenario: The catalogue offers the seeded products
    Given the customer is signed in to the storefront
    Then the catalogue shows 3 products

  Scenario: Adding a product puts one line in the basket
    # The badge updates from the catalogue, but the basket rows only exist once the
    # basket is opened -- so the line count has to be asserted there, not here.
    Given the customer is signed in to the storefront
    When the customer adds "iPhone 17 Pro" to their basket
    Then the basket badge shows 1
    When the customer opens their basket
    Then the basket holds 1 line

  Scenario: Adding the same product twice keeps one line and counts two units
    # The classic basket bug: quantity and line count are different numbers, and a
    # client that conflates them either shows a duplicate row or undercounts the units.
    Given the customer is signed in to the storefront
    When the customer adds "iPhone 17 Pro" to their basket
    And the customer adds "iPhone 17 Pro" to their basket
    Then the basket badge shows 2
    When the customer opens their basket
    Then the basket holds 1 line

  Scenario: Removing the last item empties the basket and says so
    Given the customer has "iPhone 17 Pro" in their basket
    When the customer opens their basket
    And the customer removes the first item from their basket
    Then the basket is empty

  # ---------------------------------------------------------------- checkout

  Scenario: The price does not change between the basket and checkout
    # Where a customer ends up paying a different number than the one they agreed to.
    Given the customer has "iPhone 17 Pro" in their basket
    When the customer opens their basket
    And the customer notes the basket total
    And the customer proceeds to checkout
    Then the checkout total matches the basket total

  @negative
  Scenario: A declined card fails loudly and records no order
    # The worst possible outcome is the split one: the customer sees an error and the
    # seller sees an order. This asserts both halves.
    Given the customer has "iPhone 17 Pro" in their basket
    When the customer opens their basket
    And the customer proceeds to checkout
    And the customer enters their delivery address
    And the customer enters a card that will be declined
    And the customer places the order
    Then the payment is declined with a message
    And no order was placed

  # ---------------------------------------------------------------- the full journey

  Scenario: A customer buys a product and the order reaches the backend
    Given the customer has "iPhone 17 Pro" in their basket
    When the customer opens their basket
    And the customer proceeds to checkout
    And the customer enters their delivery address
    And the customer enters a card that will be accepted
    And the customer places the order
    Then the order is confirmed on screen
    And the confirmation shows an order number
    And the order appears in the Orders API
    And the order is reported as unshipped by the API
