#!/usr/bin/env bash
# Runs Maven by invoking its launcher through the JVM directly.
#
# Why this exists: on some Windows setups Git Bash's fork() emulation fails
# intermittently ("fork: Resource temporarily unavailable"), which kills the
# ./mvnw shell script mid-run and produces a confusing ClassNotFoundException
# rather than a test result. Calling the launcher class directly needs no
# subprocess, so it is unaffected.
#
# Everyone else should just use ./mvnw. This is a local workaround, not the
# project's entry point, and CI does not use it.
#
# Usage:  ./run-tests.sh [any maven args]
#         ./run-tests.sh test -Dcucumber.filter.tags="@orders"
set -euo pipefail

JAVA_HOME="${JAVA_HOME:-C:\\Users\\Kunal\\.jdks\\openjdk-26.0.2}"
MAVEN_HOME="${MAVEN_HOME:-C:\\Users\\Kunal\\.m2\\wrapper\\dists\\apache-maven-3.9.9\\3477a4f1}"
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -W 2>/dev/null || pwd)"

exec "${JAVA_HOME}/bin/java.exe" \
  -classpath "${MAVEN_HOME}\\boot\\plexus-classworlds-2.8.0.jar" \
  "-Dclassworlds.conf=${MAVEN_HOME}\\bin\\m2.conf" \
  "-Dmaven.home=${MAVEN_HOME}" \
  "-Dmaven.multiModuleProjectDirectory=${PROJECT_DIR}" \
  org.codehaus.plexus.classworlds.launcher.Launcher "$@"
