package com.portfolio.spapi.features;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the feature files themselves, rather than the code behind them.
 *
 * <p>Duplicated scenarios are a slow-acting problem. Two scenarios that assert the same
 * thing under different names both pass, so nothing signals the redundancy; the cost
 * arrives later, when a contract changes and someone updates one of them and not the
 * other. From then on the suite holds two contradictory claims about the same
 * behaviour, and whichever fails first looks like a regression.
 *
 * <p>Enforcing it here rather than in review means it stays true. A reviewer notices a
 * duplicate on the day it is added; a test notices it on the day it is added and every
 * day after.
 *
 * <p>The parsing is deliberately literal — Gherkin keywords at the start of a line —
 * because these checks must be readable by whoever a failure lands on. A scenario whose
 * indentation defeats the parser will simply not be compared, which errs toward silence
 * rather than toward a false accusation.
 */
@DisplayName("Feature file hygiene")
class FeatureFileTest {

    private static final Path FEATURES = Path.of("src", "test", "resources", "features");

    private static final Set<String> STEP_KEYWORDS =
            Set.of("Given", "When", "Then", "And", "But", "*");

    /**
     * Tags that mark a scenario's execution environment. Every scenario needs one.
     *
     * <ul>
     *   <li>{@code @sandbox} — talks to Amazon; skips cleanly without credentials.</li>
     *   <li>{@code @wiremock} — hermetic, against a local stub of SP-API.</li>
     *   <li>{@code @ui} — hermetic, drives a browser against the local dashboard.</li>
     *   <li>{@code @shop} — drives a live storefront with real credentials; skips
     *       without them, and is excluded from CI and the default run.</li>
     *   <li>{@code @external} — drives a third party's deployed site; excluded from CI
     *       and the default run, because its red can mean "they redeployed".</li>
     * </ul>
     */
    private static final Set<String> EXECUTION_TAGS =
            Set.of("@sandbox", "@wiremock", "@ui", "@shop", "@external");

    // ---- The checks -------------------------------------------------------

    @Test
    @DisplayName("no two scenarios share a name")
    void scenarioNamesAreUnique() {
        Map<String, List<String>> byName = new TreeMap<>();
        forEachScenario((file, scenario) ->
                byName.computeIfAbsent(scenario.name, k -> new ArrayList<>()).add(file));

        List<String> clashes = byName.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> "  \"" + e.getKey() + "\" appears in " + e.getValue())
                .toList();

        assertTrue(clashes.isEmpty(),
                "Scenario names must be unique across the suite, so a failure report "
                        + "identifies one scenario rather than several:"
                        + System.lineSeparator() + String.join(System.lineSeparator(), clashes));
    }

    /**
     * The check that actually finds redundant coverage. Renaming a copied scenario
     * defeats a name check but not this one.
     */
    @Test
    @DisplayName("no two scenarios have an identical sequence of steps")
    void scenarioBodiesAreUnique() {
        Map<String, List<String>> byBody = new LinkedHashMap<>();
        forEachScenario((file, scenario) -> byBody
                .computeIfAbsent(String.join(" | ", scenario.steps), k -> new ArrayList<>())
                .add(file + ": \"" + scenario.name + "\""));

        List<String> duplicates = byBody.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .filter(e -> !e.getKey().isBlank())
                .map(e -> "  identical steps in:" + System.lineSeparator()
                        + e.getValue().stream().map(v -> "    " + v)
                        .collect(Collectors.joining(System.lineSeparator())))
                .toList();

        assertTrue(duplicates.isEmpty(),
                "Two scenarios run exactly the same steps, so one of them proves nothing "
                        + "the other did not. Delete the redundant one, or make the difference "
                        + "real:" + System.lineSeparator()
                        + String.join(System.lineSeparator(), duplicates));
    }

    /**
     * Every scenario must declare whether it needs Amazon or runs hermetically.
     *
     * <p>An untagged scenario is the dangerous case: it neither skips cleanly without
     * credentials nor gets a stub server, so on a fresh clone it fails with a
     * configuration error that reads exactly like a genuine regression.
     */
    @Test
    @DisplayName("every scenario declares whether it needs Amazon or runs hermetically")
    void everyScenarioDeclaresItsEnvironment() {
        List<String> untagged = new ArrayList<>();
        forEachScenario((file, scenario) -> {
            if (scenario.tags.stream().noneMatch(EXECUTION_TAGS::contains)) {
                untagged.add("  " + file + ": \"" + scenario.name + "\"");
            }
        });

        assertTrue(untagged.isEmpty(),
                "These scenarios carry none of " + EXECUTION_TAGS + ", so on a machine "
                        + "with no credentials they fail rather than skip:"
                        + System.lineSeparator() + String.join(System.lineSeparator(), untagged));
    }

    @Test
    @DisplayName("every scenario asserts something")
    void everyScenarioHasAThenStep() {
        List<String> assertionless = new ArrayList<>();
        forEachScenario((file, scenario) -> {
            if (scenario.steps.stream().noneMatch(s -> s.startsWith("Then "))) {
                assertionless.add("  " + file + ": \"" + scenario.name + "\"");
            }
        });

        assertTrue(assertionless.isEmpty(),
                "A scenario with no Then step passes as long as nothing throws, which "
                        + "makes it a smoke test wearing a specification's clothes:"
                        + System.lineSeparator()
                        + String.join(System.lineSeparator(), assertionless));
    }

    @Test
    @DisplayName("the features directory is actually being read")
    void featuresExist() {
        List<Path> files = featureFiles();
        assertFalse(files.isEmpty(),
                "No .feature files found under " + FEATURES.toAbsolutePath()
                        + ". Every other check in this class would vacuously pass.");
    }

    @Test
    @DisplayName("no scenario is left disabled by a @wip tag")
    void nothingIsParkedAsWorkInProgress() {
        List<String> parked = new ArrayList<>();
        forEachScenario((file, scenario) -> {
            if (scenario.tags.contains("@wip")) {
                parked.add("  " + file + ": \"" + scenario.name + "\"");
            }
        });

        assertAll(() -> assertTrue(parked.isEmpty(),
                "@wip excludes a scenario from the default run, so it stops being a test "
                        + "while still looking like one. Finish it or delete it:"
                        + System.lineSeparator() + String.join(System.lineSeparator(), parked)));
    }

    // ---- Parsing ----------------------------------------------------------

    private record ScenarioBlock(String name, List<String> tags, List<String> steps) {
        ScenarioBlock {
            tags = List.copyOf(tags);
            steps = List.copyOf(steps);
        }
    }

    @FunctionalInterface
    private interface ScenarioVisitor {
        void visit(String fileName, ScenarioBlock scenario);
    }

    private void forEachScenario(ScenarioVisitor visitor) {
        for (Path file : featureFiles()) {
            parse(file).forEach(scenario -> visitor.visit(file.getFileName().toString(), scenario));
        }
    }

    private List<Path> featureFiles() {
        if (!Files.isDirectory(FEATURES)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(FEATURES)) {
            return paths.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".feature"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not list feature files under " + FEATURES, e);
        }
    }

    /**
     * Splits a feature file into scenarios with their tags and step text.
     *
     * <p>Step text keeps its keyword but drops trailing whitespace, so two scenarios
     * that differ only in indentation still compare equal — which is exactly the
     * copy-paste case this is meant to catch.
     */
    private List<ScenarioBlock> parse(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }

        List<ScenarioBlock> scenarios = new ArrayList<>();
        List<String> pendingTags = new ArrayList<>();
        List<String> featureTags = new ArrayList<>();
        boolean insideFeatureHeader = true;

        String currentName = null;
        List<String> currentTags = new ArrayList<>();
        List<String> currentSteps = new ArrayList<>();

        for (String raw : lines) {
            String line = raw.strip();

            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            if (line.startsWith("@")) {
                pendingTags.addAll(List.of(line.split("\\s+")));
                continue;
            }

            if (line.startsWith("Feature:")) {
                featureTags.addAll(pendingTags);
                pendingTags.clear();
                insideFeatureHeader = false;
                continue;
            }

            if (line.startsWith("Scenario:") || line.startsWith("Scenario Outline:")) {
                if (currentName != null) {
                    scenarios.add(new ScenarioBlock(currentName, currentTags, currentSteps));
                }
                currentName = line.substring(line.indexOf(':') + 1).strip();
                currentTags = new ArrayList<>(featureTags);
                currentTags.addAll(pendingTags);
                currentSteps = new ArrayList<>();
                pendingTags.clear();
                continue;
            }

            if (insideFeatureHeader || currentName == null) {
                continue;
            }

            String firstWord = line.split("\\s+", 2)[0];
            if (STEP_KEYWORDS.contains(firstWord)) {
                currentSteps.add(line);
            }
        }

        if (currentName != null) {
            scenarios.add(new ScenarioBlock(currentName, currentTags, currentSteps));
        }
        return scenarios;
    }
}
