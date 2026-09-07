# The purchase journey on saucedemo.com, sign-in through a completed order.
#
# Tag meaning in this suite:
#   @external - drives a real browser against a third party's deployed site. Excluded
#               from CI and the default run; run it deliberately.
#
# Why this exists alongside storefront_purchase.feature, which covers the same journey:
# they prove different things. The local storefront is hermetic and cross-checked
# through the Orders API, so it can gate a merge. This one exercises a real page load,
# real network latency, and markup this repository does not control -- a different kind
# of confidence, and not one worth blocking a merge on, because its red can mean
# "Sauce Labs redeployed" rather than "this code is wrong".
#
# The order IS completed here, unlike the Amazon @shop flow. Sauce Labs publish this
# site to be automated, the credentials are printed on its own login page, and nothing
# is charged. There is nothing to protect against.
#
#   ./mvnw test -Dcucumber.filter.tags="@external"
#   ./mvnw allure:serve
@external
Feature: Buying a product on the demo shop

  As a shopper on a public demo storefront
  I want to sign in, fill a cart and check out
  So that the whole journey is proven against a real deployed site

  # ---------------------------------------------------------------- sign in

  Scenario: A valid shopper reaches the product listing
    Given the shopper opens the demo shop
    When the shopper signs in to the demo shop
    Then the demo shop shows the product listing

  @negative
  Scenario: A wrong password is refused
    Given the shopper opens the demo shop
    When the shopper signs in with the wrong password to the demo shop
    Then the demo shop refuses the sign in

  @negative
  Scenario: A locked out account is told why, not merely refused
    # "Wrong username or password" for a locked account sends the user round a loop
    # resetting a password that was never the problem.
    Given the shopper opens the demo shop
    When a locked out shopper tries to sign in
    Then the demo shop refuses the sign in
    And the error explains the account is locked

  # ---------------------------------------------------------------- cart

  Scenario: Adding a product updates the badge and the tile together
    # The badge is global state; the tile is the thing the shopper clicked. A page that
    # moves one without the other lets the same item be added twice unnoticed.
    Given the shopper is signed in to the demo shop
    When the shopper adds the demo product to the cart
    Then the demo cart badge shows 1
    And the product tile offers to remove it

  Scenario: Removing the product empties the cart again
    Given the shopper has the demo product in their cart
    When the shopper removes the demo product from the cart
    Then the demo cart badge is empty

  Scenario: The cart lists what was added
    Given the shopper has the demo product in their cart
    When the shopper opens the cart
    Then the demo cart holds 1 line
    And the demo cart holds 1 unit
    And the demo cart lists the demo product

  # ---------------------------------------------------------------- checkout

  @negative
  Scenario: Checkout will not proceed without a postcode
    Given the shopper has the demo product in their cart
    When the shopper opens the cart
    And the shopper starts checkout
    And the shopper submits checkout with no postcode
    Then checkout is refused with a message

  Scenario: The overview totals the order before the shopper commits
    Given the shopper has the demo product in their cart
    When the shopper opens the cart
    And the shopper starts checkout
    And the shopper enters their checkout details
    Then the checkout overview shows a subtotal
    And the checkout overview shows a total

  # ---------------------------------------------------------------- the full journey

  Scenario: A shopper completes an order end to end
    Given the shopper has the demo product in their cart
    When the shopper opens the cart
    And the shopper starts checkout
    And the shopper enters their checkout details
    And the shopper notes the order total
    And the shopper finishes the order
    Then the order is completed
    And the confirmation explains what happens next
