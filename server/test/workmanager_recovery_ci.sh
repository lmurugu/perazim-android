#!/usr/bin/env bash
set -euo pipefail

mock_pid=''
cleanup() {
  adb reverse --remove tcp:18080 >/dev/null 2>&1 || true
  if [[ -n "$mock_pid" ]]; then
    kill "$mock_pid" 2>/dev/null || true
    wait "$mock_pid" 2>/dev/null || true
  fi
}
trap cleanup EXIT

node server/test/workmanager_recovery_mock_server.js >/tmp/workmanager-mock.log 2>&1 &
mock_pid=$!
mock_ready=false
for _ in $(seq 1 20); do
  if curl -fsS http://127.0.0.1:18080/__received >/dev/null; then
    mock_ready=true
    break
  fi
  sleep 1
done
if [[ "$mock_ready" != true ]]; then
  cat /tmp/workmanager-mock.log
  echo 'FAIL: synthetic mock server did not start.' >&2
  exit 1
fi

# In the validation build the API client permits cleartext only to loopback.
# Reverse the emulator's loopback port to this runner's loopback mock server.
adb reverse tcp:18080 tcp:18080
if ! adb reverse --list | grep -F 'tcp:18080 tcp:18080' >/dev/null; then
  echo 'FAIL: emulator loopback reverse mapping was not installed.' >&2
  exit 1
fi

adb shell svc wifi disable
adb shell svc data disable || true  # the emulator image may not expose the phone service

# Keep the scheduler cleanup fixture in a separate invocation so it cannot cancel
# the recovery request after that request has been scheduled.
./gradlew connectedValidationAndroidTest \
  -PperazimAndroidTestBuildType=validation \
  -Pandroid.testInstrumentationRunnerArguments.class=org.perazimchurch.app.sync.BackgroundSyncSchedulerTest \
  --stacktrace
./gradlew connectedValidationAndroidTest \
  -PperazimAndroidTestBuildType=validation \
  -Pandroid.testInstrumentationRunnerArguments.class=org.perazimchurch.app.sync.BackgroundSyncProcessRecoveryTest \
  --stacktrace

# Keep the app process observable after the instrumentation runner exits. This
# internal validation host does not issue network requests; the mock gate remains
# closed until after the process-death transition below.
activity_start="$(adb shell am start -W -n org.perazimchurch.app/org.perazimchurch.app.validation.MembershipValidationHostActivity)"
if ! grep -F 'Status: ok' <<<"$activity_start" >/dev/null; then
  echo 'FAIL: internal validation host did not start.' >&2
  exit 1
fi
app_pid=''
for _ in $(seq 1 20); do
  app_pid="$(adb shell pidof org.perazimchurch.app 2>/dev/null | tr -d '\r' || true)"
  if [[ -n "$app_pid" ]]; then break; fi
  sleep 0.25
done
if [[ -z "$app_pid" ]]; then
  echo 'FAIL: validation host did not leave the app process alive before the process-death check.' >&2
  exit 1
fi

# The mock cannot accept sync work before the CI harness opens this gate. This
# proves the successful canary delivery occurs only after the app process exits.
pre_kill_payload="$(curl -fsS http://127.0.0.1:18080/__received)"
node -e '
const payload = JSON.parse(require("fs").readFileSync(0, "utf8"));
if (payload.deliveryEnabled !== false || payload.requestCount !== 0) {
  console.error("FAIL: mock delivery must remain closed with zero accepted requests before process death.");
  process.exit(1);
}
' <<<"$pre_kill_payload"

# Kill the app process, not force-stop it, so JobScheduler may restart persisted work.
# Do not open the app again; restore network and wait for the mock API to receive the row.
adb shell am kill org.perazimchurch.app
process_transition=false
for _ in $(seq 1 20); do
  current_app_pid="$(adb shell pidof org.perazimchurch.app 2>/dev/null | tr -d '\r' || true)"
  if [[ -z "$current_app_pid" || "$current_app_pid" != "$app_pid" ]]; then
    process_transition=true
    break
  fi
  sleep 0.25
done
if [[ "$process_transition" != true ]]; then
  echo 'FAIL: target app process did not exit or restart after am kill.' >&2
  exit 1
fi
curl -fsS -X POST http://127.0.0.1:18080/__enable_delivery >/dev/null
adb shell svc wifi enable
adb shell svc data enable || true

received=false
for _ in $(seq 1 60); do
  if curl -fsS http://127.0.0.1:18080/__received | grep -q 'wm_process_restart_probe'; then
    received=true
    break
  fi
  sleep 2
done
if [[ "$received" != true ]]; then
  echo 'Diagnostics: connectivity and job state after the app process was killed.' >&2
  adb shell dumpsys connectivity | grep -iE 'NetworkAgentInfo|CONNECTED|VALIDATED' | head -n 20 >&2 || true
  adb shell dumpsys jobscheduler | grep -i 'org.perazimchurch' | head -n 40 >&2 || true
  adb logcat -d -s WorkManager:* BackgroundSync:* ApiClient:* JobScheduler:* 2>/dev/null | tail -n 200 >&2 || true
  echo 'Mock server received:' >&2
  curl -fsS http://127.0.0.1:18080/__received >&2 || true
  echo >&2
  echo 'FAIL: queued synthetic mutation was not delivered after process death without reopening the app.' >&2
  exit 1
fi

# Allow the worker's successful response to settle before checking for duplicate delivery.
sleep 3
received_payload="$(curl -fsS http://127.0.0.1:18080/__received)"
node -e '
const payload = JSON.parse(require("fs").readFileSync(0, "utf8"));
const entityIds = Array.isArray(payload.entityIds) ? payload.entityIds : [];
const probeDeliveries = entityIds.filter(id => id === "wm_process_restart_probe").length;
if (payload.requestCount !== 1 || probeDeliveries !== 1) {
  console.error(`FAIL: expected one sync request and one probe delivery; got ${payload.requestCount} requests and ${probeDeliveries} probe deliveries.`);
  process.exit(1);
}
' <<<"$received_payload"

echo 'PASS: queued synthetic mutation reached the mock API after the app process was killed, without reopening the app.'
