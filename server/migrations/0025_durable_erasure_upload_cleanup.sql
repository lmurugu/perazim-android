-- Durable, account-scoped cleanup for active community uploads after an erasure.
-- This migration changes schema only; it performs no file or member-data deletion.

ALTER TABLE data_subject_requests
    DROP CONSTRAINT data_subject_requests_status_check;
ALTER TABLE data_subject_requests
    ADD CONSTRAINT data_subject_requests_status_check
    CHECK (status IN ('PENDING', 'IN_REVIEW', 'CLEANUP_PENDING', 'COMPLETED', 'DEFERRED', 'REJECTED'));
ALTER TABLE data_subject_requests
    ADD COLUMN status_token_hash CHAR(64)
    CHECK (status_token_hash IS NULL OR status_token_hash ~ '^[0-9a-f]{64}$');

ALTER TABLE data_subject_request_events
    DROP CONSTRAINT data_subject_request_events_event_check;
ALTER TABLE data_subject_request_events
    ADD CONSTRAINT data_subject_request_events_event_check
    CHECK (event IN ('SUBMITTED', 'VERIFIED', 'REVISION_CREATED', 'CLEANUP_PENDING', 'COMPLETED', 'DEFERRED', 'REJECTED'));

CREATE TABLE privacy_erasure_upload_cleanup (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL REFERENCES data_subject_requests(id),
    filename VARCHAR(128) NOT NULL CHECK (filename ~ '^att_[A-Za-z0-9_.-]+$'),
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'COMPLETED')),
    attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at BIGINT NOT NULL DEFAULT 0,
    last_error_code TEXT CHECK (last_error_code IS NULL OR last_error_code IN
        ('ACTIVE_LEGAL_HOLD', 'UNSAFE_FILE_REFERENCE', 'SHARED_REFERENCE', 'STORAGE_UNAVAILABLE')),
    created_at BIGINT NOT NULL,
    completed_at BIGINT,
    UNIQUE (request_id, filename),
    CHECK ((status = 'PENDING' AND completed_at IS NULL) OR
           (status = 'COMPLETED' AND completed_at IS NOT NULL))
);
CREATE INDEX privacy_erasure_upload_cleanup_pending
    ON privacy_erasure_upload_cleanup (next_attempt_at, created_at)
    WHERE status = 'PENDING';
