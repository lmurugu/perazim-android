# Community groups: roles and permissions

**Status: proposal, not approved.** No server or Android behaviour changes until Levi approves this matrix and the decisions in section 8. Marked "Undecided" items have a recommendation, and the recommendation is what the implementation will use if Levi approves without changes.

Base: `codex/community-integration` (head `19c2b175`). The server migration would be `0024`, because the branch ends at `0023`.

## 1. What this covers

- **Fellowships (official):** Ladies Fellowship, Men's Fellowship. Youth Fellowship is held back from the pilot (section 9).
- **Departments (official):** Hospitality, Sunday School, Ushering and Protocol, Choir.
- **Private groups (member-created):** unchanged. Any signed-in member can still create one and add people to it.

Official groups are created by the church administrator. Members cannot create them.

## 2. Offices

| Group type | Office (stored value) | Shown as |
|---|---|---|
| Fellowship | `CHAIR` | Chairman, Chair lady or Chairperson (label per fellowship) |
| Fellowship | `VICE_CHAIR` | Vice chair |
| Fellowship | `SECRETARY` | Secretary |
| Fellowship | `TREASURER` | Treasurer |
| Department | `LEADER` | Department leader (for example, Sunday School leader) |
| Private group | `LEADER` | Group creator (as today) |
| Any | `MEMBER` | Member |

Rules:

- **One office per person per group.** A person can hold different offices in different groups. *Undecided, recommended yes (D6).*
- **Every fellowship has a chair and every department has a leader.** The server refuses any change that would leave a group without one.
- **Who assigns offices:** the chair assigns offices in a fellowship, and the leader in a department. The church administrator assigns the first chair or leader when an official group is set up.
- **Department task holders** (for example, the usher on duty or a choir section lead) are a later feature. Leaders will assign them. This change only creates the leader office. See section 5.4.

## 3. Permission matrix

"Chair or Leader" means the fellowship chair, the department leader, or the creator of a private group. Items marked *Undecided* show the recommended choice first.

| Action | Chair or Leader | Vice chair | Secretary | Treasurer | Member | Church admin |
|---|---|---|---|---|---|---|
| See the roster and group posts | Yes | Yes | Yes | Yes | Yes | Yes |
| Add a member | Yes | No | No | No | No | Recovery only (D4) |
| Remove a member | Yes | No | No | No | Leave the group themselves | Recovery only (D4) |
| Assign or remove an office | Yes | No | No | No | No | First appointment only |
| Choose who may post | Yes | No (D2) | No | No | No | Yes |
| Choose who may comment | Yes | No (D2) | No | No | No | Yes |
| Post in the group | Yes | Yes | Yes | Yes | Yes, if the group allows all members | Yes |
| Comment on a post | Yes | Yes | Yes | Yes | Yes, if the group allows all members | Yes |
| Delete any post or comment in the group | Yes | Yes (D1) | Yes (D1) | No (D1) | Own posts and comments only | Yes |
| Edit name and description | Yes | No | No (D3) | No | No | Yes |
| Schedule a class (existing feature) | Yes | No | No | No | No | Yes |
| Create an official group | No | No | No | No | No | Yes |
| Create a private group | Yes | Yes | Yes | Yes | Yes | Yes |

Posting and commenting rules:

- Each group has two switches: **who may post** and **who may comment**. Each switch is either `MEMBERS` (all members, the default) or `ADMINS` (only the office holders above and the church admin).
- When a switch is `ADMINS`, the app hides the composer for members and shows the reason ("Only the leaders can post in this group"). The server still refuses the request with 403, so the app cannot be the only check.
- Posting and commenting switches are separate, so a group can allow members to comment but not post.

Membership rules:

- Removing a member takes effect on the server at once. Their past posts stay in the group.
- A chair or leader hands over by assigning the office to another member. The previous holder becomes a member unless they receive another office.
- The removed member loses access to the roster and posts at once, because every read checks membership on the server.

## 4. Best-practice reference

- **Telegram** splits admin power into separate rights, such as change group info, delete messages, ban users, invite users, pin messages and add admins. Each admin gets only the rights switched on for them ([Telegram admin rights](https://core.telegram.org/api/rights.md)). We borrow the idea of separate rights, but church offices have fixed powers, so each office gets a fixed set instead of one switch per person.
- **WhatsApp** gives group admins two switches: who may send messages, and who may edit group info ([WhatsApp Help Center: group admin settings](https://faq.whatsapp.com/526742385997912/?cms_platform=web)). We borrow the same two-switch idea for posting and commenting.
- The research thread ("Research church app community best practices") is checking church management tools. This proposal will be updated if it finds a clear pattern that changes a row above.

## 5. Data model and API

### 5.1 PostgreSQL migration `0024_community_group_roles.sql` (proposal)

```sql
ALTER TABLE community_groups
  ADD COLUMN IF NOT EXISTS group_type VARCHAR(16) NOT NULL DEFAULT 'PRIVATE'
    CHECK (group_type IN ('PRIVATE', 'FELLOWSHIP', 'DEPARTMENT')),
  ADD COLUMN IF NOT EXISTS post_policy VARCHAR(16) NOT NULL DEFAULT 'MEMBERS'
    CHECK (post_policy IN ('MEMBERS', 'ADMINS')),
  ADD COLUMN IF NOT EXISTS comment_policy VARCHAR(16) NOT NULL DEFAULT 'MEMBERS'
    CHECK (comment_policy IN ('MEMBERS', 'ADMINS'));

-- Rows today hold only MEMBER or LEADER. Anything else is reset before the new check.
UPDATE group_memberships SET role = 'MEMBER'
  WHERE role NOT IN ('MEMBER', 'LEADER');

ALTER TABLE group_memberships
  ADD COLUMN IF NOT EXISTS assigned_by VARCHAR(64) NULL,
  ADD COLUMN IF NOT EXISTS role_changed_at BIGINT NULL,
  DROP CONSTRAINT IF EXISTS group_memberships_role_check,
  ADD CONSTRAINT group_memberships_role_check
    CHECK (role IN ('MEMBER', 'LEADER', 'CHAIR', 'VICE_CHAIR', 'SECRETARY', 'TREASURER'));
```

- Existing groups become `PRIVATE`, so the two seeded groups (`group_cell_embu`, `group_worship_team`) keep working as they do now.
- Official groups get fixed IDs (for example `group_fellowship_ladies`, `group_department_choir`) and are created by the church administrator. Their names come from section 1.
- `server/schema.sql` stays the 0001 baseline, as the server notes say. The migration is checked by `server/test/migrations.test.js` and by the fresh-database privacy run.

### 5.2 API changes (`server/src/routes/community.js`)

| Endpoint | Change |
|---|---|
| `GET /api/community/groups` | Returns `group_type`, `post_policy`, `comment_policy`, `my_role` and `member_count`. Lists only the groups the caller belongs to, as today. Non-members get no group lists or rosters (required by the Community integration handover). |
| `GET /api/community/discover` | New. Lists official groups to signed-in non-members with name, description and group type only. No roster, posts or office holders. Shape depends on D5. |
| `POST /api/community/groups` | `groupType` defaults to `PRIVATE` and any member may use it. `FELLOWSHIP` or `DEPARTMENT` is refused unless the caller is the church admin. |
| `POST /api/community/groups/:id/members` | Body `{ userId, role? }`. A new member gets `MEMBER`. Assigning another office requires the permission in section 3. **Fix:** re-adding an existing member keeps their current office (`ON CONFLICT DO NOTHING`). |
| `PUT /api/community/groups/:id/members/:userId/role` | New. Body `{ role }`. Chair or Leader only. Refuses to remove the last chair or leader. |
| `DELETE /api/community/groups/:id/members/:userId` | Chair or Leader removes anyone. A member may remove themselves (leave). Refuses to remove the last chair or leader. The creator of a private group still cannot be removed. |
| `PUT /api/community/groups/:id/settings` | New. Body `{ postPolicy, commentPolicy }`, and `{ name, description }` where section 3 allows. |
| `POST /api/community/posts` | For a group post, the caller must be a member. If `post_policy = ADMINS`, the caller must hold an admin office or be the church admin. |
| `POST /api/community/posts/:id/comments` | Same check with `comment_policy`. |
| `DELETE /api/community/posts/:id` | Author, a group moderator (any office in section 3 marked Yes), or the church admin. |
| `DELETE /api/community/posts/:id/comments/:commentId` | New. Comment author, a group moderator, or the church admin. There is no comment delete today. |

A single server helper decides every group permission, so each check reads the same matrix. The app shows or hides controls from `my_role`, `post_policy` and `comment_policy`, but the server decides.

### 5.3 Android

- `GroupEntity` gains `groupType`, `postPolicy`, `commentPolicy` and `myRole`. `isMember` is kept and means `myRole != null`.
- Room database version goes from 7 to 8 with a migration. The exported schema JSON in `schemas/` is regenerated by the build.
- The Community tab shows three group lists: Fellowships, Departments, and My private groups.
- Officer badges appear on the roster. Chair or leader controls (add or remove member, assign office, post and comment switches) appear only for those roles. Moderator controls (delete post or comment) appear for moderators.
- Look, colours and layout come from the theme and mock-up work in other threads. This change does not alter the global theme.

### 5.4 Not in this change

- Department task assignments (for example, usher on duty). Leaders will assign these later, in a separate table keyed by group, task and member.
- A full audit log of role changes. This change stores `assigned_by` and `role_changed_at`, which is enough to add a log later.

## 6. Defects found while reading the current code

1. **Re-adding a member demotes them.** `POST /groups/:id/members` always sends `MEMBER`, and its `ON CONFLICT ... DO UPDATE` overwrites the stored role. A leader re-added by the owner loses the office. This is fixed in section 5.2.
2. **The "Admin only" comment on `POST /groups` is not enforced.** Any signed-in member can create a group. Private groups keep this on purpose (`server/test/community_api.test.js` expects it). Official groups become admin-only.
3. **There is no comment delete.** Nobody can moderate a comment today.
4. **There is no posting or commenting limit.** Every member can post and comment in every group they belong to.
5. **There is no chair or vice chair concept.** The only group role checks are "creator" and "church admin", so fellowship offices have no effect today.

## 7. Tests and verification (after approval)

- **Server:** extend `server/test/community_api.test.js` against a disposable PostgreSQL 16 database on the container (the database name must end in `_test`). Cover one check per matrix row, the last-chair guard, the re-add fix, `ADMINS` posting returning 403 for a member, moderator comment delete, and admin-only official group creation. Also cover the handover's nonmember checks: group lists, feed, direct post access, rosters and media. Use synthetic accounts only and keep existing memberships intact.
- **Migration:** add a case to `server/test/migrations.test.js` on a copy of the current schema.
- **Android:** the container has no Android SDK, so the APK must be built and checked on Levi's laptop. Each UI change is checked in the running app before it is committed. No instrumented tests run on Levi's phone.

## 8. Decisions for Levi

Approve the matrix as written, or choose a different answer for each item below. The recommendation is in brackets.

- **D1. Moderation by Vice chair, Secretary and Treasurer** (delete any post or comment in their group). **Approved by Levi, 2026-12-04: vice chair and secretary can moderate; treasurer cannot.** The combined list in the project chat sets this, and the matrix above reflects it.
- **D2. Who sets posting and commenting rules in a fellowship.** [Chair only.] Alternative: chair and vice chair.
- **D3. Secretary edits the group name and description.** [No.] Alternative: yes.
- **D4. Church administrator adds or removes members in an official group.** [Recovery only, each action recorded in `assigned_by`.] Alternative: no. Only the chair or leader can change membership.
- **D5. What non-members can see of official groups.** [Name, description and group type in Discover only. Lists, rosters and posts stay member-only, as the Community integration handover requires. Joining is by the chair or leader.] Alternative: nothing is visible to non-members, and the chair or leader adds people directly.
- **D6. One office per person per group.** [Yes.] Alternative: a person may hold more than one office in the same group.

**Approval record:** Levi replied "all recommended" on 2026-12-04, after seeing the combined list in the project chat. That approves D2 to D6 at their recommended options, and D1 as amended above.

## 9. First-release additions (approved with the matrix)

These ship in the first release, alongside the group roles above.

- **Youth Fellowship is not created in the pilot.** It stays out until safeguarding and consent are settled. The seed list creates Ladies Fellowship and Men's Fellowship only. Church admin can add it later, and it is listed here as an open item.
- **Rosters are visible to members and church admin only.** Non-members see no roster, even in Discover.
- **Report.** Any member can report a post or comment in a group, or a member profile, with a reason. Reports go to the group's moderators (per section 3) and to church admin. Church admin sees reports that have no group.
- **Block.** A member can block another member. Blocked member's posts and comments are hidden from the blocker, and new direct messages between the two are refused.
- **Hide a post.** A member can hide a single post from their own feed. Hiding is private and does not notify the author or moderators.
- **Audit log.** Every membership change, office change, policy change, post or comment deletion and report decision is recorded with the actor and time. Moderators see the group's log. Church admin sees all logs.

### 9.1 Profile visibility (for the profile workstream)

- Name and photo are visible to all signed-in members.
- Bio and friends list are visible to friends only.
- This rule is specified here so the profile and friends work matches it. Implementation of the profile screens follows in the profile thread, not in the group-roles change.
