#!/usr/bin/env bash
# Unit-test line coverage for the JVM-testable domain (JaCoCo).
#
# The gate scopes to the pure Kotlin classes that have JVM unit tests. UI,
# services and device-bound code (MediaDiscovery, SmbTransferClient, the
# foreground service, Compose screens) are exercised by the instrumented E2E
# instead (scripts/e2e_emulator.sh); their coverage is reported by the HTML
# report but is not part of this threshold yet. See docs/MIGRATION_TO_KOTLIN.md.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT/android"
./gradlew jacocoTestReport

cd "$REPO_ROOT"
python3 scripts/check_coverage.py \
  android/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml \
  --min "${UBACK_COVERAGE_MIN:-80}" \
  --include uback.rodvieirasilva.github.io.SourceCatalog \
  --include uback.rodvieirasilva.github.io.discovery.MediaSourceClassifier \
  --include uback.rodvieirasilva.github.io.discovery.CustomFolderSpec \
  --include uback.rodvieirasilva.github.io.ScheduleConfig \
  --include uback.rodvieirasilva.github.io.ScheduleEntry \
  --include uback.rodvieirasilva.github.io.ScheduleDecision \
  --include uback.rodvieirasilva.github.io.transfer.RcloneArgs \
  --include uback.rodvieirasilva.github.io.transfer.RclonePlanner \
  --include uback.rodvieirasilva.github.io.backup.SourceTreeBuilder \
  --exclude uback.rodvieirasilva.github.io.schedule.ScheduleConfigStore
