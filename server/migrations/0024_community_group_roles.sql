-- Community group roles, moderation and audit (approved 2026-12-04).
-- See docs/community/GROUP_ROLES_AND_PERMISSIONS.md. Existing groups become PRIVATE,
-- so their behaviour and current memberships are unchanged. Roles that are not
-- valid today are reset to MEMBER, which keeps the membership itself.

ALTER TABLE community_groups
  ADD COLUMN IF NOT EXISTS group_type VARCHAR(16) NOT NULL DEFAULT 'PRIVATE'
    CHECK (group_type IN ('PRIVATE', 'FELLOWSHIP', 'DEPARTMENT')),
  ADD COLUMN IF NOT EXISTS post_policy VARCHAR(16) NOT NULL DEFAULT 'MEMBERS'
    CHECK (post_policy IN ('MEMBERS', 'ADMINS')),
  ADD COLUMN IF NOT EXISTS comment_policy VARCHAR(16) NOT NULL DEFAULT 'MEMBERS'
    CHECK (comment_policy IN ('MEMBERS', 'ADMINS'));

UPDATE group_memberships SET role = 'MEMBER' WHERE role NOT IN ('MEMBER', 'LEADER');

ALTER TABLE group_memberships
  ADD COLUMN IF NOT EXISTS assigned_by VARCHAR(64) NULL,
  ADD COLUMN IF NOT EXISTS role_changed_at BIGINT NULL,
  DROP CONSTRAINT IF EXISTS group_memberships_role_check,
  ADD CONSTRAINT group_memberships_role_check
    CHECK (role IN ('MEMBER', 'LEADER', 'CHAIR', 'VICE_CHAIR', 'SECRETARY', 'TREASURER'));

-- Member reports. Reporter identity is visible only to moderators and the church admin.
CREATE TABLE IF NOT EXISTS community_reports (
    id VARCHAR(64) PRIMARY KEY,
    reporter_id VARCHAR(64) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    target_type VARCHAR(16) NOT NULL CHECK (target_type IN ('POST', 'COMMENT', 'MEMBER')),
    target_id VARCHAR(64) NOT NULL,
    group_id VARCHAR(64) NULL REFERENCES community_groups(id) ON DELETE CASCADE,
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'DISMISSED', 'REMOVED')),
    created_at BIGINT NOT NULL,
    resolved_by VARCHAR(64) NULL,
    resolved_at BIGINT NULL,
    UNIQUE (reporter_id, target_type, target_id)
);
CREATE INDEX IF NOT EXISTS community_reports_open ON community_reports (status, group_id, created_at);

-- Blocks hide the blocked member's posts and comments from the blocker and refuse direct messages.
CREATE TABLE IF NOT EXISTS user_blocks (
    blocker_id VARCHAR(64) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id VARCHAR(64) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (blocker_id, blocked_id),
    CHECK (blocker_id <> blocked_id)
);
CREATE INDEX IF NOT EXISTS user_blocks_blocked ON user_blocks (blocked_id);

-- A post hidden from one member's own feed. Private: the author and moderators are not told.
CREATE TABLE IF NOT EXISTS user_post_hides (
    user_id VARCHAR(64) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    post_id VARCHAR(64) NOT NULL REFERENCES community_posts(id) ON DELETE CASCADE,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (user_id, post_id)
);

-- Who changed what in a group. Rows keep the actor id, which is anonymised with the account.
CREATE TABLE IF NOT EXISTS group_audit_log (
    id VARCHAR(64) PRIMARY KEY,
    group_id VARCHAR(64) NULL REFERENCES community_groups(id) ON DELETE CASCADE,
    actor_id VARCHAR(64) NOT NULL,
    action VARCHAR(40) NOT NULL,
    target_type VARCHAR(16) NULL,
    target_id VARCHAR(64) NULL,
    detail TEXT NOT NULL DEFAULT '',
    created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS group_audit_log_group ON group_audit_log (group_id, created_at DESC);
