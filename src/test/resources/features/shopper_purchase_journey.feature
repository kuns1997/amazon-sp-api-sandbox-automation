# The shopper journey against a LIVE Amazon storefront: sign in, search, add to
# basket, and reach the order review screen.
#
# Tag meaning in this suite:
#   @shop - drives a real browser against a real storefront with real credentials.
#           Skipped, not failed, when SHOP_USER_EMAIL / SHOP_USER_PASSWORD are absent.
#
# ---------------------------------------------------------------------------
# Read this before running it
# ---------------------------------------------------------------------------
#
# 1. NO ORDER IS EVER PLACED. The journey stops at the review screen, and that limit is
#    structural rather than a matter of care: CheckoutPage has no method that clicks the
#    final button. A suite is exactly the kind of thing that gets re-run by accident, in
#    a loop, by CI, at 3am -- and one click further costs real money on real hardware
#    shipped to a real address.
#
# 2. THESE SCENARIOS ARE EXCLUDED FROM CI, and from the default local run. They depend
#    on a third party's markup, a live session and a real account. A suite whose green
#    depends on Amazon not having redesigned a header this week is not a signal anyone
#    should act on, and mixing that into CI devalues every other result in it.
#
# 3. THEY WILL OFTEN BE INTERRUPTED. Amazon challenges automated sign-ins with CAPTCHAs,
#    OTP prompts and identity verification. Nothing here attempts to defeat any of that;
#    the steps detect it and say so. That is the honest ceiling on automating someone
#    else's authenticated UI, and it is exactly why the rest of this suite drives a
#    local dashboard instead.
#
# 4. CREDENTIALS COME FROM THE ENVIRONMENT ONLY. Never from a committed file:
#      export SHOP_USER_EMAIL='...' SHOP_USER_PASSWORD='...'
#      ./mvnw test -Dcucumber.filter.tags="@shop" -DSP_API_UI_HEADLESS=false
#    Headed is recommended, so a challenge can be completed by hand.
@shop
Feature: Shopping the storefront as a signed-in customer

  As a returning customer
  I want to sign in, find a product and take it to checkout
  So that I can buy it with one deliberate final click

  # ---------------------------------------------------------------- sign in

  Scenario: A returning customer signs in and is recognised
    Given the shopper opens the storefront
    When the shopper signs in with their account
    Then the shopper is recognised by name

  # ---------------------------------------------------------------- search

  Scenario: Searching surfaces the product the customer wanted
    Given the shopper is signed in
    When the shopper searches for the configured product
    Then the search returns at least 1 result

  Scenario: Opening a result lands on that product's page
    # Guards the mis-click: search pages are dense with sponsored tiles and carousels,
    # and clicking the wrong one lands on a plausible page for a different product.
    Given the shopper is signed in
    When the shopper searches for the configured product
    And the shopper opens the first matching product
    Then the opened product matches what was searched for

  # ---------------------------------------------------------------- basket

  Scenario: Adding a product puts exactly one item in the basket
    Given the shopper is signed in
    When the shopper searches for the configured product
    And the shopper opens the first matching product
    And the shopper adds the product to their basket
    Then the basket holds 1 item

  # ---------------------------------------------------------------- checkout

  Scenario: The customer reaches the order review screen without placing the order
    # The full journey, and the furthest this suite will ever go. The final assertion
    # is that the order COULD be placed -- not that it was.
    Given the shopper is signed in
    When the shopper searches for the configured product
    And the shopper opens the first matching product
    And the shopper adds the product to their basket
    And the shopper opens their basket
    And the shopper proceeds to checkout
    Then the shopper reaches the order review screen
    And the order summary and delivery address are shown
    And the order is ready to be placed but is not placed
