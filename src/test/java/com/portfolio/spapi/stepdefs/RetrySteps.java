package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.OrdersClient;
import com.portfolio.spapi.config.SandboxCase;
import com.portfolio.spapi.context.TestContext;
import com.portfolio.spapi.resilience.RetryPolicy;
import com.portfolio.spapi.resilience.RetryableExecutor;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThanOrEqualTo;

/**
 * Retry and exponential-backoff steps.
 *
 * <p>Almost every scenario here uses {@link RetryableExecutor#recording}, which computes
 * the delays it would have applied without actually sleeping. That is not only a speed
 * decision — though a realistic policy spends around 3.5 seconds asleep per exhausted
 * call, and a dozen such scenarios would be most of the suite's runtime spent proving
 * nothing. It is a stronger assertion: the computed delay is checked exactly, rather
 * than inferred from a stopwatch that a loaded CI runner can make lie in either
 * direction.
 *
 * <p>One scenario deliberately uses {@link RetryableExecutor#realTime} with a small
 * backoff, so the wall-clock effect is genuinely exercised somewhere rather than
 * assumed everywhere.
 *
 * <p>Jitter is switched off in these policies. Randomised delays are right in
 * production — they stop a fleet of clients retrying in lockstep — and wrong in an
 * assertion, where they would make the expected delay a range and the test
 * intermittently red.
 */
public class RetrySteps {

    /** Backoff small enough that a real-time scenario stays fast. */
    private static final long FAST_BACKOFF_MS = 20L;

    private final TestContext context;
    private final OrdersClient orders;

    public RetrySteps(TestContext context) {
        this.context = context;
        this.orders = new OrdersClient(context);
    }

    // ---- When -------------------------------------------------------------

    @When("the seller requests orders retrying up to {int} times with a {int} ms backoff")
    public void theSellerRequestsOrdersRetrying(int maxAttempts, long initialBackoffMs) {
        runWith(RetryableExecutor.recording(policy(maxAttempts, initialBackoffMs)));
    }

    @When("the seller requests orders retrying up to {int} times, actually waiting")
    public void theSellerRequestsOrdersRetryingForReal(int maxAttempts) {
        runWith(RetryableExecutor.realTime(policy(maxAttempts, FAST_BACKOFF_MS)));
    }

    // ---- Then: outcome ----------------------------------------------------

    @Then("the call eventually succeeded")
    public void theCallEventuallySucceeded() {
        assertThat("The retrying call never reached a 200. Body: "
                        + context.lastResponse().getBody().asString(),
                context.lastResponse().statusCode(), equalTo(200));
        assertThat("The call returned 200 but the executor reported itself exhausted, "
                        + "which means the success was not what stopped the retrying",
                context.requireRetryExecutor().isExhausted(), is(false));
    }

    @Then("the retry budget was exhausted")
    public void theRetryBudgetWasExhausted() {
        assertThat("The executor stopped for some reason other than running out of "
                        + "attempts. Trace: " + context.requireRetryExecutor().describe(),
                context.requireRetryExecutor().isExhausted(), is(true));
    }

    @Then("{int} attempts were made in total")
    public void attemptsWereMadeInTotal(int expected) {
        assertAttemptCount(expected);
    }

    /** Singular phrasing, so the one-attempt scenarios read as English. */
    @Then("{int} attempt was made in total")
    public void oneAttemptWasMadeInTotal(int expected) {
        assertAttemptCount(expected);
    }

    /**
     * A non-retryable status must stop the executor immediately.
     *
     * <p>This is the assertion that keeps retrying from doing harm. Retrying a 400 or a
     * 403 cannot succeed — the request is wrong, not unlucky — so a client that retries
     * it burns its rate limit re-asking a question already answered, and turns one bad
     * request into several.
     */
    @Then("no retry was attempted")
    public void noRetryWasAttempted() {
        RetryableExecutor executor = context.requireRetryExecutor();

        assertThat("The client retried a status that cannot succeed on a second attempt, "
                        + "which wastes rate limit re-asking an answered question. Trace: "
                        + executor.describe(),
                executor.retryCount(), equalTo(0));
    }

    // ---- Then: the backoff curve ------------------------------------------

    @Then("the delays between attempts doubled each time")
    public void theDelaysDoubled() {
        List<Long> delays = context.requireRetryExecutor().appliedDelaysMs();

        assertThat("Expected at least two delays to compare. Trace: "
                        + context.requireRetryExecutor().describe(),
                delays.size(), greaterThanOrEqualTo(2));

        for (int i = 1; i < delays.size(); i++) {
            long previous = delays.get(i - 1);
            long current = delays.get(i);
            assertThat("Backoff did not double between attempt " + i + " and " + (i + 1)
                            + ": " + previous + "ms then " + current + "ms. A flat retry "
                            + "curve is barely better than no backoff, because it keeps the "
                            + "same pressure on an endpoint that is already struggling.",
                    current, equalTo(previous * 2));
        }
    }

    @Then("the delays applied were {string} milliseconds")
    public void theDelaysAppliedWere(String csv) {
        List<Long> expected = java.util.Arrays.stream(csv.split(","))
                .map(String::trim)
                .map(Long::valueOf)
                .toList();

        assertThat("Wrong backoff curve. Trace: " + context.requireRetryExecutor().describe(),
                context.requireRetryExecutor().appliedDelaysMs(),
                contains(expected.toArray(new Long[0])));
    }

    /**
     * When the server states a wait, that wait wins over the computed curve.
     */
    @Then("the client honoured the server's Retry-After")
    public void theClientHonouredRetryAfter() {
        RetryableExecutor executor = context.requireRetryExecutor();

        assertThat("The server sent a Retry-After and the client ignored it in favour of "
                        + "its own backoff curve. The formula is guessing; the server is not. "
                        + "Trace: " + executor.describe(),
                executor.honouredRetryAfter(), is(true));
    }

    @Then("no single delay exceeded {int} milliseconds")
    public void noSingleDelayExceeded(long capMs) {
        List<Long> delays = context.requireRetryExecutor().appliedDelaysMs();

        delays.forEach(delay -> assertThat(
                "A backoff delay of " + delay + "ms exceeded the " + capMs + "ms cap. "
                        + "Without a ceiling, doubling reaches delays long enough that the "
                        + "caller looks hung rather than patient.",
                delay, lessThanOrEqualTo(capMs)));
    }

    // ---- Internals --------------------------------------------------------

    private void assertAttemptCount(int expected) {
        RetryableExecutor executor = context.requireRetryExecutor();

        assertThat("Wrong number of attempts. Trace: " + executor.describe(),
                executor.attemptCount(), equalTo(expected));
    }

    /** Jitter off: see the class comment. */
    private RetryPolicy policy(int maxAttempts, long initialBackoffMs) {
        return RetryPolicy.fromConfig()
                .withMaxAttempts(maxAttempts)
                .withInitialBackoffMs(initialBackoffMs)
                .withoutJitter();
    }

    /**
     * Runs the call under the executor and records both, tolerating exhaustion.
     *
     * <p>An exhausted executor that threw is an expected outcome for the
     * "gives up safely" scenarios, so the exception is stashed rather than allowed to
     * abort the scenario before any Then step runs.
     */
    private void runWith(RetryableExecutor executor) {
        context.setRetryExecutor(executor);
        try {
            Response response = executor.execute(
                    () -> orders.getOrdersNoRecord(SandboxCase.ORDERS_SINGLE_PAGE.value()));
            context.setLastResponse(response);
        } catch (RetryableExecutor.RetryExhaustedException exhausted) {
            context.setLastError(exhausted);
        }
    }
}
