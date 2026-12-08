CREATE TABLE pilot_registration_invites (
  invitation_hash TEXT PRIMARY KEY CHECK (invitation_hash ~ '^[0-9a-f]{64}$'),
  expires_at BIGINT NOT NULL
);

INSERT INTO permissions (code, description, active)
VALUES ('registration.invite.issue', 'Issue single-use invitations for the private adult registration pilot', TRUE)
ON CONFLICT (code) DO NOTHING;
