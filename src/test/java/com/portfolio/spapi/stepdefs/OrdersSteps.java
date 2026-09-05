package com.portfolio.spapi.stepdefs;

import com.portfolio.spapi.clients.OrdersClient;
import com.portfolio.spapi.config.SandboxCase;
import com.portfolio.spapi.context.TestContext;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.restassured.response.Response;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.lessThan;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/**
 * Orders v0 pagination steps.
 *
 * <p>Pagination is worth this much attention because its defects are invisible from a
 * single request. A client that reads page one correctly and then drops the original
 * query parameters looks entirely healthy against a small result set, and fails only
 * once a seller has enough orders to be truncated — which is to say, in production and
 * not in the test suite.
 *
 * <p>The three failure modes asserted here are the ones that actually occur:
 * <ul>
 *   <li>silently stopping after the first page, so later orders are never seen;</li>
 *   <li>re-reading the same page, so orders are counted twice;</li>
 *   <li>never stopping, because a {@code NextToken} is echoed back unchanged.</li>
 * </ul>
 * The first two are caught by the collected-id assertions, the third by
 * {@link #MAX_PAGES}.
 */
public class OrdersSteps {

    /** A NextToken that is well formed but was never issued by the service. */
    private static final String UNISSUED_NEXT_TOKEN =
            "TOKEN-THAT-WAS-NEVER-ISSUED-BY-THE-SERVICE";

    /**
     * Hard stop on a pagination walk.
     *
     * <p>Without it, a service (or stub) that returns the same {@code NextToken} forever
     * turns the walk into an infinite loop, and the symptom is a build that hangs until
     * CI times out rather than a test that fails with a reason. Ten pages is far more
     * than any scenario here legitimately needs.
     */
    private static final int MAX_PAGES = 10;

    private static final String CREATED_AFTER = "orders.createdAfter";
    private static final String NEXT_TOKEN = "orders.nextToken";
    private static final String PAGES_FETCHED = "orders.pagesFetched";
    private static final String COLLECTED_IDS = "orders.collectedOrderIds";

    private final TestContext context;
    private final OrdersClient orders;

    public OrdersSteps(TestContext context) {
        this.context = context;
        this.orders = new OrdersClient(context);
    }

    // ---- When: reading pages ----------------------------------------------

    @When("the seller requests the first page of orders for the {string} case")
    public void theSellerRequestsTheFirstPageOfOrders(String caseName) {
        String createdAfter = SandboxCase.valueOfLabel(caseName);
        context.put(CREATED_AFTER, createdAfter);
        rememberNextToken(orders.getOrders(createdAfter));
    }

    /**
     * Follows the token from the previous page, resending the original parameters as
     * Amazon requires.
     */
    @When("the seller requests the next page of orders")
    public void theSellerRequestsTheNextPageOfOrders() {
        rememberNextToken(orders.getOrdersPage(createdAfter(), requireNextToken()));
    }

    @When("the seller requests the next page of orders without resending the original query parameters")
    public void theSellerRequestsTheNextPageDroppingOriginalParameters() {
        orders.getNextPageDroppingOriginalParams(requireNextToken());
    }

    @When("the seller requests orders for the {string} case with a NextToken that was never issued")
    public void theSellerRequestsOrdersWithAnUnissuedNextToken(String caseName) {
        String createdAfter = SandboxCase.valueOfLabel(caseName);
        context.put(CREATED_AFTER, createdAfter);
        orders.getOrdersWithBadNextToken(createdAfter, UNISSUED_NEXT_TOKEN);
    }

    @When("the seller requests orders for the {string} case without the required MarketplaceIds")
    public void theSellerRequestsOrdersWithoutMarketplaceIds(String caseName) {
        String createdAfter = SandboxCase.valueOfLabel(caseName);
        context.put(CREATED_AFTER, createdAfter);
        orders.getOrdersWithoutMarketplace(createdAfter);
    }

    /**
     * Walks the whole result set, following each {@code NextToken} until a page arrives
     * without one.
     *
     * <p>Every page is asserted to be a 200 as it arrives rather than at the end. A walk
     * that quietly stopped on a 400 would otherwise report a plausible-looking page
     * count, and the scenario would pass while having read half the data.
     */
    @When("the seller walks every page of orders for the {string} case")
    public void theSellerWalksEveryPageOfOrders(String caseName) {
        String testCase = SandboxCase.valueOfLabel(caseName);
        context.put(CREATED_AFTER, testCase);

        List<String> collected = new ArrayList<>();
        Set<String> tokensSeen = new LinkedHashSet<>();
        int pages = 0;
        String token = null;

        while (true) {
            Response page = token == null
                    ? orders.getOrders(testCase)
                    : orders.getOrdersPage(testCase, token);

            assertThat("Page " + (pages + 1) + " of the walk failed, so the remaining "
                            + "orders were never read. Body: " + page.getBody().asString(),
                    page.statusCode(), equalTo(200));

            pages++;
            collected.addAll(orderIdsOn(page));

            token = page.jsonPath().getString("payload.NextToken");
            if (token == null || token.isBlank()) {
                break;
            }
            assertThat("The service returned a NextToken it had already issued, so the "
                            + "walk would loop forever on the same page.",
                    tokensSeen.add(token), is(true));
            assertThat("Pagination did not terminate within " + MAX_PAGES + " pages. "
                            + "Treating this as a failure rather than looping keeps a broken "
                            + "NextToken from hanging the build.",
                    pages, lessThan(MAX_PAGES));
        }

        context.put(PAGES_FETCHED, pages);
        context.put(COLLECTED_IDS, collected);
        context.put(NEXT_TOKEN, "");
    }

    // ---- Then: page contents ----------------------------------------------

    @Then("the orders page contains at least {int} order(s)")
    public void theOrdersPageContainsAtLeast(int minimum) {
        assertThat("Fewer orders on the page than the scenario requires",
                orderIdsOn(context.lastResponse()).size(), greaterThanOrEqualTo(minimum));
    }

    @Then("the orders page contains exactly {int} order(s)")
    public void theOrdersPageContainsExactly(int expected) {
        assertThat("Wrong number of orders on the page",
                orderIdsOn(context.lastResponse()), hasSize(expected));
    }

    /**
     * The order id is the only field a caller can use to correlate, deduplicate or
     * fetch detail, so a page of orders missing one is unusable even though the schema
     * would accept an empty string.
     */
    @Then("every order on the page has an Amazon order id")
    public void everyOrderHasAnAmazonOrderId() {
        List<String> ids = orderIdsOn(context.lastResponse());

        assertThat("No orders on the page to check", ids, is(not(empty())));
        ids.forEach(id -> assertThat("An order came back with a blank AmazonOrderId, "
                        + "which cannot be correlated or looked up",
                id != null && !id.isBlank(), is(true)));
    }

    // ---- Then: pagination contract ----------------------------------------

    @Then("the orders page carries a NextToken")
    public void theOrdersPageCarriesANextToken() {
        String token = context.lastResponse().jsonPath().getString("payload.NextToken");

        assertThat("Expected a NextToken so the next page could be requested, but the "
                        + "response advertised none", token, notNullValue());
        assertThat("NextToken is present but blank, which is unusable",
                token.isBlank(), is(false));
    }

    @Then("the orders page carries no NextToken")
    public void theOrdersPageCarriesNoNextToken() {
        assertThat("The final page still advertised a NextToken, so a client walking "
                        + "the result set would request a page that does not exist",
                context.lastResponse().jsonPath().getString("payload.NextToken"), nullValue());
    }

    @Then("{int} page(s) of orders were fetched")
    public void pagesOfOrdersWereFetched(int expected) {
        assertThat("Wrong number of pages walked",
                context.get(PAGES_FETCHED, Integer.class), equalTo(expected));
    }

    @Then("{int} order(s) were collected in total")
    public void ordersWereCollectedInTotal(int expected) {
        assertThat("The walk collected the wrong number of orders: " + collectedIds(),
                collectedIds(), hasSize(expected));
    }

    /**
     * The assertion that makes a pagination walk trustworthy.
     *
     * <p>A page count and a total can both be right while the same page was read twice
     * and another skipped. Duplicate ids are the direct evidence, and duplicated orders
     * are the sort of defect that reaches a downstream report as double-counted revenue.
     */
    @Then("no order id appears on more than one page")
    public void noOrderIdAppearsTwice() {
        List<String> all = collectedIds();
        Set<String> unique = new HashSet<>(all);

        assertThat("The walk returned the same order more than once, so a page was "
                        + "re-read. Collected " + all.size() + " orders but only "
                        + unique.size() + " distinct ids: " + all,
                unique, hasSize(all.size()));
    }

    // ---- Internals --------------------------------------------------------

    private List<String> orderIdsOn(Response response) {
        List<String> ids = response.jsonPath().getList("payload.Orders.AmazonOrderId");
        return ids == null ? List.of() : ids;
    }

    /** Records the token from the page just read, so a follow-up step can send it. */
    private void rememberNextToken(Response response) {
        String token = response.statusCode() == 200
                ? response.jsonPath().getString("payload.NextToken")
                : null;
        context.put(NEXT_TOKEN, token == null ? "" : token);
    }

    private String requireNextToken() {
        String token = context.get(NEXT_TOKEN, String.class);
        if (token.isBlank()) {
            throw new IllegalStateException(
                    "No NextToken was captured, so there is no next page to request. "
                            + "The previous step must have read a truncated page first.");
        }
        return token;
    }

    private String createdAfter() {
        return context.get(CREATED_AFTER, String.class);
    }

    @SuppressWarnings("unchecked")
    private List<String> collectedIds() {
        return (List<String>) context.get(COLLECTED_IDS, List.class);
    }
}
