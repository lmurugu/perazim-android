-- Community tab: spaces, roles, posts, chat and read receipts (Community tab, layers L1 to L4).
-- L5 (groups and direct messages) keeps using community_groups and messages.
-- Roles are set on the server only. No API lets a member give themselves a role.
-- Seeds below are space definitions only. They hold no member data.

CREATE TABLE IF NOT EXISTS community_spaces (
    id VARCHAR(64) PRIMARY KEY,
    type VARCHAR(16) NOT NULL CHECK (type IN ('church', 'council', 'department', 'group', 'direct')),
    name VARCHAR(80) NOT NULL,
    description VARCHAR(240) NOT NULL DEFAULT '',
    parent_id VARCHAR(64) REFERENCES community_spaces(id),
    posting_rule VARCHAR(24) NOT NULL CHECK (posting_rule IN ('broadcast', 'council', 'department', 'members')),
    is_private BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS space_memberships (
    space_id VARCHAR(64) NOT NULL REFERENCES community_spaces(id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL REFERENCES users(id),
    role VARCHAR(16) NOT NULL DEFAULT 'member' CHECK (role IN ('bishop', 'leader', 'hod', 'member')),
    muted BOOLEAN NOT NULL DEFAULT FALSE,
    last_read_at BIGINT NOT NULL DEFAULT 0,
    joined_at BIGINT NOT NULL,
    PRIMARY KEY (space_id, user_id)
);
CREATE INDEX IF NOT EXISTS space_memberships_user ON space_memberships(user_id);

CREATE TABLE IF NOT EXISTS space_posts (
    id VARCHAR(64) PRIMARY KEY,
    space_id VARCHAR(64) NOT NULL REFERENCES community_spaces(id) ON DELETE CASCADE,
    author_id VARCHAR(64) NOT NULL REFERENCES users(id),
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('post', 'announcement', 'event', 'poll')),
    priority VARCHAR(8) NOT NULL CHECK (priority IN ('high', 'normal', 'quiet')),
    pinned BOOLEAN NOT NULL DEFAULT FALSE,
    comments_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL CHECK (status IN ('published', 'pending_approval', 'rejected')),
    title VARCHAR(160) NOT NULL DEFAULT '',
    body TEXT NOT NULL,
    event_at BIGINT,
    approved_by VARCHAR(64) REFERENCES users(id),
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS space_posts_space_time ON space_posts(space_id, created_at DESC);
CREATE INDEX IF NOT EXISTS space_posts_author ON space_posts(author_id);

CREATE TABLE IF NOT EXISTS space_messages (
    id VARCHAR(64) PRIMARY KEY,
    space_id VARCHAR(64) NOT NULL REFERENCES community_spaces(id) ON DELETE CASCADE,
    sender_id VARCHAR(64) NOT NULL REFERENCES users(id),
    type VARCHAR(8) NOT NULL DEFAULT 'text' CHECK (type IN ('text', 'voice', 'photo')),
    body TEXT NOT NULL,
    reply_to VARCHAR(64),
    sent_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS space_messages_space_time ON space_messages(space_id, sent_at DESC);
CREATE INDEX IF NOT EXISTS space_messages_sender ON space_messages(sender_id);

CREATE TABLE IF NOT EXISTS post_receipts (
    post_id VARCHAR(64) NOT NULL REFERENCES space_posts(id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL REFERENCES users(id),
    seen_at BIGINT,
    confirmed_read_at BIGINT,
    reaction VARCHAR(16),
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (post_id, user_id)
);
CREATE INDEX IF NOT EXISTS post_receipts_user ON post_receipts(user_id);

INSERT INTO community_spaces (id, type, name, description, parent_id, posting_rule, is_private, sort_order, created_at) VALUES
    ('space_announcements', 'church', 'Announcements', 'Messages from the Bishop and church leadership to every member.', NULL, 'broadcast', FALSE, 0, 0),
    ('space_leadership_council', 'council', 'Leadership Council', 'Bishop, pastors and elders.', NULL, 'council', TRUE, 10, 0),
    ('space_hod_council', 'council', 'HOD Council', 'All Heads of Departments with church leadership.', NULL, 'council', TRUE, 20, 0),
    ('dept_choir', 'department', 'Choir', 'Praise and worship team.', NULL, 'department', TRUE, 100, 0),
    ('dept_youth', 'department', 'Youth', 'Youth ministry.', NULL, 'department', TRUE, 110, 0),
    ('dept_ushering', 'department', 'Ushering', 'Ushers and hospitality.', NULL, 'department', TRUE, 120, 0),
    ('dept_media', 'department', 'Media', 'Sound, video and live stream.', NULL, 'department', TRUE, 130, 0),
    ('dept_women', 'department', 'Women', 'Women''s ministry.', NULL, 'department', TRUE, 140, 0),
    ('dept_men', 'department', 'Men', 'Men''s ministry.', NULL, 'department', TRUE, 150, 0),
    ('dept_sunday_school', 'department', 'Sunday School', 'Children''s ministry.', NULL, 'department', TRUE, 160, 0)
ON CONFLICT (id) DO NOTHING;
