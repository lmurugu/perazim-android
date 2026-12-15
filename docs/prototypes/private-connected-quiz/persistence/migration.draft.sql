-- Isolated pilot migration draft only. Never execute against an existing live database.
CREATE TABLE IF NOT EXISTS pilot_private_quiz_matches (
  id uuid PRIMARY KEY,
  state jsonb NOT NULL CHECK (jsonb_typeof(state) = 'object'),
  expires_at timestamptz NOT NULL
);
CREATE INDEX IF NOT EXISTS pilot_private_quiz_matches_expiry
  ON pilot_private_quiz_matches (expires_at);
