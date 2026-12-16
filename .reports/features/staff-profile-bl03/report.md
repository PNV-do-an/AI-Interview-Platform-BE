# BL-03 — Staff personal profile

- Type: feature
- Scope: Full-stack
- Branch: `feature/staff-profile-bl03` (BE branch created from `origin/dev` at `f5e2baf`)
- Slug: `staff-profile-bl03`
- Date: 2026-12-16
- Status: Partial (BE + FE implemented; automated verification pending)

## 1. Requirement

Add a Staff personal profile screen. Staff can view their own account information and update their name and phone. The backend derives the account from the authenticated principal and does not allow changing email, role, or another user's account.

## 2. Acceptance criteria

See approved details in [acceptance-criteria.md](acceptance-criteria.md).

| # | Acceptance criterion | Status | Notes |
|---|---|---|---|
| 1 | Authenticated users read their own profile; anonymous reads return 401 | Done | GET derives the account from the principal and requires authentication |
| 2 | Staff updates own required full name and optional phone | Done | PUT is `ROLE_STAFF` only; omitted phone keeps, null/blank clears |
| 3 | Identity comes from authenticated principal | Done | Service lookup uses `Authentication.getName()` |
| 4 | Email/role protected; extra JSON keys cannot mutate or reject | Done | Request DTO exposes only name/phone and ignores unknown keys |
| 5 | Narrow update response and role authorization | Done | Returns email, full name, phone, role |
| 6 | Validate name/phone and avoid partial invalid update | Done | Bean validation before service mutation; phone trimmed, max 20 |
| 7 | Staff UI at `/staff/profile`, navigation, save and reload | Done | Implemented on clean FE worktree from `origin/dev` `42d6772`; route is Staff-only |

## 3. Implementation summary

Implemented in the isolated BE branch: `GET /api/user/profile` now requires authentication, and `PUT /api/user/profile` is restricted to `ROLE_STAFF`. The update uses principal email to load the account and only updates fullName and phone. A presence-aware phone DTO distinguishes omitted from explicit null; extra JSON keys are ignored. Update response is a narrow email/fullName/phone/role record. No migration is needed.

FE implemented on `feature/staff-profile-bl03` from `origin/dev` `42d6772`: added the Staff profile route and navigation item, GET/PUT service calls using raw JSON responses, a profile form with read-only email/role, editable name/phone, clear-phone handling, and loading/error/success states. The FE worktree was created separately; existing changes in the main FE worktree remain untouched.

## 4. File changes

| Status | File | Description |
|---|---|---|
| Added | `.reports/features/staff-profile-bl03/acceptance-criteria.md` | Draft acceptance criteria and API/UI decisions |
| Added | `.reports/features/staff-profile-bl03/report.md` | Initial feature report |
| Added | `src/main/java/com/aiinterview/platform/model/dto/request/StaffProfileUpdateRequest.java` | Whitelisted update payload and omitted-vs-null phone tracking |
| Added | `src/main/java/com/aiinterview/platform/model/dto/response/StaffProfileResponse.java` | Narrow response DTO |
| Updated | `src/main/java/com/aiinterview/platform/controller/user/ProfileController.java` | Guard profile GET and add Staff-only PUT |
| Updated | `src/main/java/com/aiinterview/platform/service/auth/UserService.java` | Add self-profile update contract |
| Updated | `src/main/java/com/aiinterview/platform/service/auth/impl/UserServiceImpl.java` | Update current user's name and phone transactionally |
| Added (FE) | `AI-Interview-Platform-FE/src/views/pages/StaffProfilePage.tsx` | Staff profile form and API state handling |
| Updated (FE) | `AI-Interview-Platform-FE/src/App.tsx` | Add guarded `/staff/profile` route |
| Updated (FE) | `AI-Interview-Platform-FE/src/views/layout/AppLayout.tsx` | Add Staff navigation item |
| Updated (FE) | `AI-Interview-Platform-FE/src/services/auth.service.ts`, `src/models/Api.model.ts` | Add update API method and response model |
| Updated (FE) | `AI-Interview-Platform-FE/spec/INDEX.md`, `spec/features/staff-profile-bl03.md`, `spec/features/profile-password-reset.md` | Document route and API contract |

## 5. Review results

- BE verdict: Approve (read-only reviewer); no findings.
- FE review: first pass identified the retry screen replacing the form; removed the in-form reload action and kept retry only for initial load failure. The other P1 claim that GET reads `response.data.data` does not match the source: the page reads `response.data`, consistent with `httpService` returning the Axios response unchanged and the raw GET DTO. No code change was required for that claim.
- FE reviewer also confirmed route/role guard, Staff navigation, raw PUT response, phone clear semantics and accessible labels/status messages.
- `git diff --check` passed.

## 6. Testing results

No automated tests or build run; only `git diff --check` was run in both worktrees.

## 7. Open issues / follow-ups

- Run the FE and BE build/tests when requested; none were run in this pass.
- Backend changes are not yet merged to `dev`; FE PUT route depends on the paired BE branch being merged/deployed.
