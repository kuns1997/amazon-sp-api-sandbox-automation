# Step 8 of the seller flow: recovering from a failure that is worth retrying, and
# stopping cleanly on one that is not.
#
# Tag meaning in this suite:
#   @wiremock - fully hermetic. Runs on any machine, including forked pull requests.
#
# Every scenario here is @wiremock, and that is a deliberate limit rather than an
# omission. Proving "fails twice, then succeeds" needs an endpoint that can be told to
# fail exactly twice. The sandbox cannot, so a @sandbox version of these scenarios
# would either never exercise the retry path or would wait for a failure that may
# never arrive -- and a sandbox hiccup could then mask a real regression in the retry
# logic, which is precisely what this feature exists to catch.
#
# The delays are computed rather than slept through, except where a scenario says
# otherwise. That is faster, and it is also a stronger assertion: the exact delay is
# checked, instead of being inferred from a stopwatch that a loaded CI runner can make
# lie in either direction.
@retry
Feature: Retrying failed calls with exponential backoff

  As a selling partner integration
  I want to retry the failures that a retry can fix, and only those
  So that a transient fault does not become an outage and a permanent one does not
  become a flood

  # ---------------------------------------------------------------- recovery

  @wiremock
  Scenario: A transient server error is recovered on a later attempt
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to fail 2 times with status 503 then succeed
    When the seller requests orders retrying up to 4 times with a 100 ms backoff
    Then the call eventually succeeded
    And 3 attempts were made in total
    And the delays applied were "100, 200" milliseconds

  @wiremock
  Scenario: Backoff grows exponentially rather than staying flat
    # A flat retry curve is barely better than no backoff: it keeps the same pressure
    # on an endpoint that is already struggling.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to fail 3 times with status 500 then succeed
    When the seller requests orders retrying up to 5 times with a 50 ms backoff
    Then the call eventually succeeded
    And the delays between attempts doubled each time
    And 4 attempts were made in total

  @wiremock
  Scenario: A throttled call waits as long as the server asked, not as long as the formula says
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to throttle 1 time then succeed, asking for 3 seconds
    When the seller requests orders retrying up to 3 times with a 100 ms backoff
    Then the call eventually succeeded
    And the client honoured the server's Retry-After
    And the delays applied were "3000" milliseconds

  @wiremock
  Scenario: The backoff really does wait, not merely calculate
    # One scenario exercises the wall clock so the delay is not purely notional
    # everywhere. The backoff is tiny on purpose: proving the mechanism runs does not
    # require proving it slowly.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to fail 1 time with status 503 then succeed
    When the seller requests orders retrying up to 2 times, actually waiting
    Then the call eventually succeeded
    And 2 attempts were made in total

  # ---------------------------------------------------------------- giving up

  @wiremock
  Scenario: Retrying stops once the attempt budget is spent
    # Stopping is the safety property. A client that retries indefinitely against a
    # failing endpoint stops being a client and becomes the outage.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to always fail with status 503
    When the seller requests orders retrying up to 3 times with a 50 ms backoff
    Then the retry budget was exhausted
    And 3 attempts were made in total
    And the response status code is 503
    And the delays applied were "50, 100" milliseconds

  @wiremock
  Scenario: Backoff is capped so a caller looks patient rather than hung
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to always fail with status 503
    When the seller requests orders retrying up to 3 times with a 5000 ms backoff
    Then the retry budget was exhausted
    And no single delay exceeded 8000 milliseconds
    And the delays applied were "5000, 8000" milliseconds

  # ---------------------------------------------------------------- not worth retrying

  @wiremock @negative
  Scenario: A bad request is answered once and not asked again
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to always fail with status 400
    When the seller requests orders retrying up to 4 times with a 50 ms backoff
    Then the response status code is 400
    And no retry was attempted
    And 1 attempt was made in total

  @wiremock @negative
  Scenario: A refused credential is not retried with the same credential
    # Retrying a 403 re-sends the credential that was just rejected. It cannot
    # succeed, and it spends rate limit finding that out repeatedly.
    Given the seller holds a stubbed access token
    And the orders endpoint is stubbed to always fail with status 403
    When the seller requests orders retrying up to 4 times with a 50 ms backoff
    Then the response status code is 403
    And no retry was attempted
    And the SP-API error code is "Unauthorized"
