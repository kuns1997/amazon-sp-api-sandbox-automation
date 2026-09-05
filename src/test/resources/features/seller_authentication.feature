# Steps 1, 2 and 13 of the seller flow: obtain a Login with Amazon access token,
# prove it actually opens the marketplace, and prove a fresh one can be obtained.
#
# Tag meaning in this suite:
#   @sandbox  - talks to Amazon (LWA and/or the SP-API sandbox). Skipped, not failed,
#               when no credentials are configured.
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
@auth
Feature: Seller authentication with Login with Amazon

  As a selling partner integration
  I want to exchange my long-lived credentials for a short-lived access token
  So that every Selling Partner API call is authenticated and auditable

  # ---------------------------------------------------------------- positive

  @sandbox
  Scenario: Seller authenticates and receives a usable access token
    Given the seller has SP-API sandbox credentials configured
    When the seller requests an access token from LWA
    Then the response status code is 200
    And the response matches the "lwa-token.schema.json" schema
    And the seller holds a usable access token
    And the access token has not expired

  @sandbox
  Scenario: The access token is short lived, as the contract requires
    Given the seller has SP-API sandbox credentials configured
    When the seller requests an access token from LWA
    Then the response status code is 200
    And the seller holds a usable access token
    And the access token expires within the next 3600 seconds

  @sandbox
  Scenario: The new token opens the configured marketplace
    Given the seller is authenticated with LWA
    When the seller requests their marketplace participations
    Then the response status code is 200
    And the response matches the "marketplace-participations.schema.json" schema
    And at least one marketplace participation is returned
    And the configured marketplace is present in the participation list

  @sandbox
  Scenario: Grantless operations get a scoped client_credentials token
    Given the seller has SP-API sandbox credentials configured
    When the seller requests a grantless token for the notifications scope
    Then the seller holds a usable access token
    And the access token has not expired

  @sandbox
  Scenario: A valid token is reused instead of asking LWA again
    # LWA is itself rate limited, so re-authenticating on every request is a real
    # defect rather than merely an inefficiency.
    Given the seller is authenticated with LWA
    When the seller authenticates with LWA
    Then the seller holds a usable access token
    And LWA was called 1 time

  @sandbox
  Scenario: Seller can force a brand new token when the cached one is unwanted
    Given the seller is authenticated with LWA
    When the seller authenticates again without using the cached token
    Then the seller holds a usable access token
    And LWA was called 2 times

  @wiremock
  Scenario: Token handling works end to end without any Amazon credentials
    Given LWA is stubbed to issue a token that expires in 3600 seconds
    When the seller authenticates with LWA
    Then the seller holds a usable access token
    And the access token has not expired
    And the access token expires within the next 3600 seconds

  @wiremock
  Scenario: Re-authentication issues a genuinely new token
    Given LWA is stubbed to rotate access tokens on every call
    And the seller is authenticated against the stubbed LWA endpoint
    When the seller remembers the current access token
    And the seller authenticates again without using the cached token
    Then the seller holds a different access token than before
    And LWA was called 2 times

  # ---------------------------------------------------------------- negative

  @negative @sandbox
  Scenario: LWA refuses an invalid client secret
    Given the seller has SP-API sandbox credentials configured
    When the seller requests an LWA token with an invalid client secret
    Then the response status code is 401
    And the response matches the "oauth-error.schema.json" schema
    And the OAuth error code is "invalid_client"
    And no access token is held locally

  @negative @sandbox
  Scenario: LWA refuses an invalid refresh token
    Given the seller has SP-API sandbox credentials configured
    When the seller requests an LWA token with an invalid refresh token
    Then the response status code is 400
    And the response matches the "oauth-error.schema.json" schema
    And the OAuth error code is "invalid_grant"
    And no access token is held locally

  @negative @sandbox
  Scenario: LWA refuses an unsupported grant type
    Given the seller has SP-API sandbox credentials configured
    When the seller requests an LWA token with grant type "password"
    Then the response status code is 400
    And the response matches the "oauth-error.schema.json" schema
    And the OAuth error code is "unsupported_grant_type"

  @negative @sandbox
  Scenario: LWA refuses a request with no grant type at all
    Given the seller has SP-API sandbox credentials configured
    When the seller requests an LWA token with no grant type
    Then the response status code is 400
    And the response matches the "oauth-error.schema.json" schema
    And the OAuth error code is "invalid_request"

  @negative @wiremock
  Scenario: An LWA outage fails loudly instead of yielding a null token
    Given LWA is stubbed to be unavailable
    When the seller attempts to authenticate with LWA
    Then authentication failed with a clear message
    And no access token is held locally

  @negative @wiremock
  Scenario: A 200 carrying no access_token is rejected rather than cached
    # A response that parses but holds no credential is worse than an error: a
    # lenient client caches the null and then fails much later, somewhere else.
    Given LWA is stubbed to return a success body with no access token
    When the seller attempts to authenticate with LWA
    Then authentication failed with a clear message
    And no access token is held locally

  @negative @wiremock
  Scenario Outline: LWA grant failures are reported in the documented OAuth shape
    Given LWA is stubbed to reject the grant with status <status> and error "<error>"
    When the seller requests an LWA token with an invalid refresh token
    Then the response status code is <status>
    And the response matches the "oauth-error.schema.json" schema
    And the OAuth error code is "<error>"
    And no access token is held locally

    Examples:
      | status | error                  |
      | 400    | invalid_request        |
      | 400    | invalid_grant          |
      | 400    | unsupported_grant_type |
      | 400    | invalid_scope          |
      | 401    | invalid_client         |
      | 401    | unauthorized_client    |
