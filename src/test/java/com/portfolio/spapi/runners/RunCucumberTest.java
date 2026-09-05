package com.portfolio.spapi.runners;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

/**
 * The single entry point Surefire runs.
 *
 * <p>Everything else — plugins, strictness, parallelism — lives in
 * {@code src/test/resources/junit-platform.properties} so there is one place to
 * look. Only feature discovery and glue are declared here, because {@code @Suite}
 * needs them as annotations.
 *
 * <p>Tag filtering is intentionally not hardcoded. It arrives as the
 * {@code cucumber.filter.tags} system property from Surefire, which makes
 * {@code ./mvnw test -Dcucumber.filter.tags="@orders and @negative"} work without
 * a second runner class per tag.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "com.portfolio.spapi")
public class RunCucumberTest {
}
