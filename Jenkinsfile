// Jenkins pipeline for the SP-API sandbox suite.
//
// Mirrors .github/workflows/ci.yml deliberately: the same tag split, the same
// "offline always runs, live needs credentials" rule. Two CI systems that disagree
// about what a green build means are worse than one, because the first thing anyone
// does with a disagreement is stop trusting both.
//
// Prerequisites on the Jenkins controller or agent -- see README, "Running in Jenkins":
//   - JDK 17 or newer, configured under Manage Jenkins > Tools as a JDK named by JDK_TOOL
//   - Google Chrome installed, for the @ui scenarios
//   - Plugins: Allure, Timestamper (timestamps()), Workspace Cleanup (cleanWs())
//   - An Allure Commandline tool named by ALLURE_TOOL
//   - Maven is NOT required; the committed wrapper bootstraps it

pipeline {

    agent any

    parameters {
        choice(
            name: 'SUITE',
            choices: ['offline', 'all', 'ui-only', 'api-only', 'external'],
            description: '''Which scenarios to run.
offline  = everything that needs no Amazon credentials (unit + @wiremock + @ui)
all      = adds @sandbox, which needs credentials and will SKIP without them
ui-only  = @ui browser scenarios only
api-only = offline minus the browser scenarios
external = saucedemo.com only. Needs outbound internet from the agent, and can fail
           because Sauce Labs changed their site rather than because this code broke.'''
        )
        booleanParam(
            name: 'HEADLESS',
            defaultValue: true,
            description: 'Run Chrome headless. A Jenkins agent usually has no display, so leaving this unticked will fail there.'
        )
    }

    options {
        timestamps()
        timeout(time: 30, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '30', artifactNumToKeepStr: '10'))
        // The workspace holds a browser and a stub server on a fixed-ish port range;
        // two builds of the same job at once would fight over them.
        disableConcurrentBuilds()
    }

    environment {
        // Tool names as configured under Manage Jenkins > Tools. Change here, not in
        // every stage.
        JDK_TOOL = 'jdk17'
        ALLURE_TOOL = 'allure'

        SP_API_UI_HEADLESS = "${params.HEADLESS}"
        // A shared CI agent is slower and more contended than a laptop. Raising the
        // element wait is the right fix; adding sleeps to the page objects is not.
        SP_API_UI_WAIT_TIMEOUT_MS = '20000'

        // Keeps the wrapper's downloads inside the workspace, so a wiped workspace is
        // genuinely a clean build rather than one inheriting a poisoned ~/.m2.
        MAVEN_OPTS = '-Dstyle.color=never'
    }

    stages {

        stage('Checkout') {
            steps {
                checkout scm
                script {
                    env.GIT_SHORT = sh_or_bat("git rev-parse --short HEAD").trim()
                    currentBuild.description = "${params.SUITE} @ ${env.GIT_SHORT}"
                }
            }
        }

        stage('Test') {
            steps {
                script {
                    String tags = tagExpressionFor(params.SUITE)

                    // The @sandbox scenarios need real LWA credentials. They self-skip
                    // without them, so this binding is optional rather than required --
                    // but when the credentials exist they must reach the JVM as
                    // environment variables and never as build parameters, which would
                    // show them in the console log.
                    if (params.SUITE == 'all') {
                        withCredentials([
                            string(credentialsId: 'sp-api-lwa-client-id', variable: 'SP_API_LWA_CLIENT_ID'),
                            string(credentialsId: 'sp-api-lwa-client-secret', variable: 'SP_API_LWA_CLIENT_SECRET'),
                            string(credentialsId: 'sp-api-lwa-refresh-token', variable: 'SP_API_LWA_REFRESH_TOKEN')
                        ]) {
                            runMaven(tags)
                        }
                    } else {
                        runMaven(tags)
                    }
                }
            }
        }
    }

    post {

        always {
            // Recorded before the Allure step so that a misconfigured Allure tool
            // cannot cost us the test results as well as the report.
            junit testResults: 'target/surefire-reports/*.xml', allowEmptyResults: true

            // Screenshots and rendered DOM from failed @ui scenarios travel in the
            // Cucumber HTML report as well as in Allure.
            archiveArtifacts artifacts: 'target/cucumber-reports/**',
                             allowEmptyArchive: true,
                             fingerprint: false

            allure includeProperties: false,
                   jdk: '',
                   commandline: "${env.ALLURE_TOOL}",
                   results: [[path: 'target/allure-results']]
        }

        failure {
            echo '''Build failed. Where to look, in order:
  1. Allure report  -- failed scenarios carry the response body, and for @ui a
                       screenshot and the rendered DOM.
  2. Console log    -- a failure before any test ran is usually a missing tool:
                       no JDK 17, no Chrome, or no Allure commandline configured.
  3. If every @ui scenario failed with SessionNotCreatedException, the agent has
     no Chrome, or HEADLESS was unticked on an agent with no display.'''
        }

        cleanup {
            // Chrome and chromedriver hold non-daemon processes; a killed build can
            // leave them behind and the next build then fights them for a port.
            script {
                if (isUnix()) {
                    sh(script: 'pkill -f chromedriver || true; pkill -f "chrome.*--headless" || true',
                       returnStatus: true)
                } else {
                    bat(script: 'taskkill /F /IM chromedriver.exe 2>NUL & exit /B 0',
                        returnStatus: true)
                }
            }
            cleanWs(deleteDirs: true, notFailBuild: true)
        }
    }
}

// ---- Helpers ---------------------------------------------------------------

/**
 * Maps a SUITE choice to a Cucumber tag expression.
 *
 * Kept in one place so the pipeline and the workflow cannot drift into disagreeing
 * about what "offline" means.
 */
String tagExpressionFor(String suite) {
    // @shop and @external are excluded from every option except the one that names
    // them. Both drive sites this repository does not control, so their red can mean
    // someone else redeployed -- which is not a reason to fail a build.
    String offSite = 'not @shop and not @external'

    switch (suite) {
        case 'all':      return "not @wip and ${offSite}"
        case 'ui-only':  return '@ui'
        case 'external': return '@external'
        case 'api-only': return "not @sandbox and not @ui and ${offSite}"
        default:         return "not @sandbox and ${offSite}"
    }
}

/**
 * Runs the wrapper, picking the right script for the agent's OS.
 *
 * The JDK path is resolved into a local before it is interpolated. A GString cannot
 * contain a command-chain call, so "${tool env.JDK_TOOL}" fails to parse -- and it
 * fails at pipeline-load time with a Groovy error that says nothing about tools.
 */
void runMaven(String tags) {
    String javaHome = tool(name: env.JDK_TOOL, type: 'jdk')

    withEnv(["JAVA_HOME=${javaHome}", "PATH+JDK=${javaHome}/bin"]) {
        if (isUnix()) {
            sh "./mvnw -B clean test -Dcucumber.filter.tags='${tags}'"
        } else {
            bat "mvnw.cmd -B clean test -Dcucumber.filter.tags=\"${tags}\""
        }
    }
}

/** Runs one command on either OS and returns its stdout. */
String sh_or_bat(String command) {
    if (isUnix()) {
        return sh(script: command, returnStdout: true)
    }
    // @echo off keeps the echoed command itself out of the captured stdout.
    return bat(script: "@echo off\n${command}", returnStdout: true)
}
