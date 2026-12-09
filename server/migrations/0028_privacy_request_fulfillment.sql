-- Private review workflow for data-subject access and correction requests.
-- This migration adds no reviewer grants and approves no identity method.

ALTER TABLE data_subject_requests
    ADD COLUMN assigned_to VARCHAR(64) REFERENCES users(id),
    ADD COLUMN verified_by VARCHAR(64) REFERENCES users(id),
    ADD COLUMN completed_at BIGINT,
    ADD COLUMN completed_by VARCHAR(64) REFERENCES users(id),
    ADD COLUMN fulfillment_scope TEXT;

CREATE TABLE privacy_verification_methods (
    code TEXT PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]{2,63}$'),
    description TEXT NOT NULL CHECK (length(btrim(description)) > 0),
    approval_reference TEXT,
    active BOOLEAN NOT NULL DEFAULT FALSE,
    created_at BIGINT NOT NULL,
    CHECK (active = FALSE OR approval_reference IS NOT NULL)
);

CREATE TABLE privacy_request_correction_proposals (
    request_id UUID PRIMARY KEY REFERENCES data_subject_requests(id),
    proposed_fields JSONB NOT NULL,
    submitted_by VARCHAR(64) NOT NULL REFERENCES users(id),
    submitted_at BIGINT NOT NULL,
    CHECK (jsonb_typeof(proposed_fields) = 'object'),
    CHECK (proposed_fields <> '{}'::jsonb),
    CHECK ((proposed_fields - ARRAY['name','campus_id','bio']) = '{}'::jsonb),
    CHECK (NOT (proposed_fields ? 'name') OR jsonb_typeof(proposed_fields->'name') = 'string'),
    CHECK (NOT (proposed_fields ? 'campus_id') OR jsonb_typeof(proposed_fields->'campus_id') = 'string'),
    CHECK (NOT (proposed_fields ? 'bio') OR jsonb_typeof(proposed_fields->'bio') = 'string')
);

CREATE TABLE privacy_request_work_events (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES data_subject_requests(id),
    actor_id VARCHAR(64) NOT NULL REFERENCES users(id),
    target_user_id VARCHAR(64) REFERENCES users(id),
    event TEXT NOT NULL CHECK (event IN
        ('ASSIGNED','IDENTITY_VERIFIED','ACCESS_FULFILLED','ACCESS_EXPORTED',
         'CORRECTION_APPLIED','CORRECTION_REJECTED','REQUEST_REJECTED')),
    reason_code TEXT NOT NULL CHECK (reason_code ~ '^[A-Z][A-Z0-9_]{2,39}$'),
    decision_reference TEXT CHECK (decision_reference IS NULL OR decision_reference ~ '^[A-Za-z0-9._:/-]{3,128}$'),
    payload_hash CHAR(64) CHECK (payload_hash IS NULL OR payload_hash ~ '^[0-9a-f]{64}$'),
    created_at BIGINT NOT NULL
);
CREATE INDEX privacy_request_work_events_timeline
    ON privacy_request_work_events(request_id, created_at, id);

CREATE FUNCTION guard_privacy_request_correction_proposal_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' AND EXISTS (
        SELECT 1
          FROM data_subject_requests correction
          JOIN users subject ON subject.id=correction.requester_id
         WHERE correction.id=OLD.request_id
           AND correction.request_type='CORRECTION'
           AND (
             correction.status IN ('COMPLETED','REJECTED')
             OR (subject.is_active=FALSE AND EXISTS (
               SELECT 1 FROM data_subject_requests erasure
                WHERE erasure.requester_id=subject.id
                  AND erasure.request_type='ERASURE' AND erasure.status='PENDING'
             ))
           )
    ) THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION '% is append-only privacy request evidence', TG_TABLE_NAME;
END;
$$;
CREATE FUNCTION reject_privacy_request_work_event_mutation() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is append-only privacy request evidence', TG_TABLE_NAME;
END;
$$;
CREATE TRIGGER privacy_request_correction_proposals_no_row_mutation
    BEFORE UPDATE OR DELETE ON privacy_request_correction_proposals
    FOR EACH ROW EXECUTE FUNCTION guard_privacy_request_correction_proposal_mutation();
CREATE TRIGGER privacy_request_correction_proposals_no_truncate
    BEFORE TRUNCATE ON privacy_request_correction_proposals
    FOR EACH STATEMENT EXECUTE FUNCTION guard_privacy_request_correction_proposal_mutation();
CREATE TRIGGER privacy_request_work_events_no_row_mutation
    BEFORE UPDATE OR DELETE ON privacy_request_work_events
    FOR EACH ROW EXECUTE FUNCTION reject_privacy_request_work_event_mutation();
CREATE TRIGGER privacy_request_work_events_no_truncate
    BEFORE TRUNCATE ON privacy_request_work_events
    FOR EACH STATEMENT EXECUTE FUNCTION reject_privacy_request_work_event_mutation();

INSERT INTO permissions (code, description, active)
VALUES ('privacy.requests.review', 'Triage, verify and fulfill data-subject requests', TRUE)
ON CONFLICT (code) DO NOTHING;
-- Intentionally no user_permissions rows and no privacy_verification_methods rows.
