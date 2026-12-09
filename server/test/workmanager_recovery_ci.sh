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

# The validation API client allows cleartext only to loopback.
adb reverse tcp:18080 tcp:18080
if ! adb reverse --list | grep -F 'tcp:18080 tcp:18080' >/dev/null; then
  echo 'FAIL: emulator loopback reverse mapping was not installed.' >&2
  exit 1
fi

adb shell svc wifi disable
adb shell svc data disable || true  # the emulator image may not expose the phone service
./gradlew connectedValidationAndroidTest \
  -PperazimAndroidTestBuildType=validation \
  -Pandroid.testInstrumentationRunnerArguments.class=org.perazimchurch.app.data.remote.NetworkSecurityConfigTest,org.perazimchurch.app.sync.BackgroundSyncSchedulerTest \
  --stacktrace

# Instrumentation shutdown can stop its target process. Clear only the isolated
# validation package's synthetic state, then seed the recovery row from a
# shell-only validation activity so the harness controls the subsequent death.
validation_apk='build/outputs/apk/validation/app-validation.apk'
if [[ ! -f "$validation_apk" ]]; then
  echo 'FAIL: validation APK not found at build/outputs/apk/validation/app-validation.apk.' >&2
  exit 1
fi
install_output="$(adb install -r "$validation_apk" 2>&1)" || {
  printf 'FAIL: could not install validation APK:\n%s\n' "$install_output" >&2
  exit 1
}
if ! grep -Fx 'Success' <<<"$install_output" >/dev/null; then
  printf 'FAIL: validation APK install did not report Success:\n%s\n' "$install_output" >&2
  exit 1
fi
clear_output="$(adb shell pm clear org.perazimchurch.app.validation 2>&1)" || {
  printf 'FAIL: could not clear isolated validation package:\n%s\n' "$clear_output" >&2
  exit 1
}
if ! grep -Fx 'Success' <<<"$clear_output" >/dev/null; then
  printf 'FAIL: isolated validation package clear did not report Success:\n%s\n' "$clear_output" >&2
  exit 1
fi
adb logcat -c
activity_start="$(adb shell am start -W -n org.perazimchurch.app.validation/org.perazimchurch.app.validation.R9RecoveryFixtureActivity)"
if ! grep -F 'Status: ok' <<<"$activity_start" >/dev/null; then
  printf 'FAIL: validation-only recovery fixture activity did not start:\n%s\n' "$activity_start" >&2
  exit 1
fi

process_identity=''
for _ in $(seq 1 80); do
  process_identity="$(adb logcat -d -s R9RecoveryFixture:I | sed -n 's/.*R9_FIXTURE_PROCESS name=\([^ ]*\) pid=\([0-9][0-9]*\).*/\1 \2/p' | tail -n 1)"
  if [[ -n "$process_identity" ]]; then break; fi
  if adb logcat -d -s R9RecoveryFixture:E | grep -q 'R9_FIXTURE_FAIL'; then
    adb logcat -d -s R9RecoveryFixture:E >&2
    echo 'FAIL: validation fixture did not persist synthetic work.' >&2
    exit 1
  fi
  sleep 0.25
done
fixture_process_name="${process_identity%% *}"
fixture_pid="${process_identity##* }"
if [[ -z "$process_identity" || -z "$fixture_pid" || -z "$fixture_process_name" ]]; then
  echo 'FAIL: validation fixture did not log its process identity.' >&2
  exit 1
fi

pre_kill_payload="$(curl -fsS http://127.0.0.1:18080/__received)"
node -e '
const payload = JSON.parse(require("fs").readFileSync(0, "utf8"));
const entityIds = Array.isArray(payload.entityIds) ? payload.entityIds : [];
if (payload.deliveryEnabled !== false || payload.requestCount !== 0 || entityIds.length !== 0) {
  console.error("FAIL: expected the closed gate to accept no sync request before process death; got "
      + payload.attemptCount + " transport attempts and " + payload.requestCount + " accepted requests.");
  process.exit(1);
}
' <<<"$pre_kill_payload"

current_pids="$(adb shell pidof "$fixture_process_name" 2>/dev/null | tr -d '\r' || true)"
if [[ ! " $current_pids " == *" $fixture_pid "* ]]; then
  echo 'FAIL: synthetic fixture process ended before the harness could verify its death.' >&2
  exit 1
fi

adb shell am kill "$fixture_process_name"
process_exited=false
for _ in $(seq 1 20); do
  current_pids="$(adb shell pidof "$fixture_process_name" 2>/dev/null | tr -d '\r' || true)"
  if [[ ! " $current_pids " == *" $fixture_pid "* ]]; then
    process_exited=true
    break
  fi
  sleep 0.25
done
if [[ "$process_exited" != true ]]; then
  echo 'FAIL: recorded validation process remained alive after am kill.' >&2
  exit 1
fi
echo "Confirmed fixture activity exited and process ${fixture_process_name} PID ${fixture_pid} exited before delivery was enabled."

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
  echo 'Diagnostics: connectivity and job state after the fixture process exited.' >&2
  adb shell dumpsys connectivity | grep -iE 'NetworkAgentInfo|CONNECTED|VALIDATED' | head -n 20 >&2 || true
  adb shell dumpsys jobscheduler | grep -i 'org.perazimchurch' | head -n 40 >&2 || true
  adb logcat -d -s WorkManager:* BackgroundSync:* ApiClient:* JobScheduler:* 2>/dev/null | tail -n 200 >&2 || true
  echo 'Mock server received:' >&2
  curl -fsS http://127.0.0.1:18080/__received >&2 || true
  echo >&2
  echo 'FAIL: queued synthetic mutation was not delivered after fixture process death.' >&2
  exit 1
fi

# Allow the worker's response to settle and reject duplicate delivery.
sleep 10
received_payload="$(curl -fsS http://127.0.0.1:18080/__received)"
node -e '
const payload = JSON.parse(require("fs").readFileSync(0, "utf8"));
const entityIds = Array.isArray(payload.entityIds) ? payload.entityIds : [];
const probeDeliveries = entityIds.filter(id => id === "wm_process_restart_probe").length;
if (payload.deliveryEnabled !== true || payload.requestCount !== 1
    || entityIds.length !== 1 || probeDeliveries !== 1) {
  console.error("FAIL: expected exactly one accepted post-death request and one probe delivery; got "
      + payload.attemptCount + " attempts, " + payload.requestCount + " accepted requests and "
      + probeDeliveries + " probe deliveries.");
  process.exit(1);
}
' <<<"$received_payload"

echo 'PASS: one queued synthetic mutation reached the mock API after recorded process death.'
