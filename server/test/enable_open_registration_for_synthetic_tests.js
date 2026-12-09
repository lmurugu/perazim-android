'use strict';

// These older feature-contract suites use synthetic open registration to test
// unrelated API behavior. Dedicated pilot-registration tests exercise the
// default-closed and invitation-required paths. This opt-out is test-only.
if (process.env.NODE_ENV && process.env.NODE_ENV !== 'test') {
  throw new Error('Synthetic open-registration test setup requires NODE_ENV=test.');
}
process.env.NODE_ENV = 'test';
process.env.PERAZIM_PILOT_INVITES_ENABLED = 'false';
