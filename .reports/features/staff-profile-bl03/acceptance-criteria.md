# BL-03 — Staff personal profile

- Status: Contract approved; BE implementation in progress
- Scope: Full-stack (FE + BE)
- Branch: `feature/staff-profile-bl03`

## Acceptance criteria

1. **Read own profile** — Given an authenticated user, when the profile screen loads, the API returns only the current principal's profile. The client does not supply a user ID to select the profile. Anonymous access returns 401. The existing profile endpoint is shared by roles; Staff update authorization is separate.
2. **Update allowed fields** — Given an authenticated `ROLE_STAFF` submits a valid full-profile update, when `PUT /api/user/profile` processes it, only that principal's full name and phone can change. `fullName` is required; omitted `phone` keeps the saved value, while explicit `null` or blank clears it.
3. **Server-owned identity** — The user is selected only from the authenticated principal. IDs or identity fields supplied in JSON cannot select or update another account.
4. **Protected and extra fields** — Email and role remain unchanged. The request DTO accepts only `fullName` and `phone`; unknown JSON properties are ignored, so `id`, `email`, `role`, and other extra keys do not cause a 400 and cannot be persisted.
5. **Authorization** — Anonymous profile reads return 401. Only `ROLE_STAFF` can update through `PUT /api/user/profile`; other roles receive 403. Responses follow the project's existing authentication/authorization conventions.
6. **Validation and atomicity** — `fullName` is required, nonblank, and at most 200 characters. Phone is trimmed, may be cleared, and is at most 20 characters after trimming. Invalid input returns a validation error and does not partially update the profile.
7. **Staff UI and refresh** — Staff can open a profile page from the Staff navigation, view server-returned values, save allowed changes, and see the saved values after refresh. The page does not use the Admin user-management API.

## Existing contract found in local BE snapshot

- `GET /api/user/profile` maps the authenticated principal to a `ProfileResponse` containing email, full name, phone, counter-fail data, and role.
- Avatar self-service endpoints use `Authentication` and derive identity from `authentication.getName()`.
- Admin user profile update uses a user ID and allows email; it is not suitable for Staff self-service.
- No self-service name/phone update endpoint was found in this BE snapshot.

## Approved contract decisions

1. **Resolved:** use `PUT /api/user/profile` to submit the editable profile fields.
2. **Resolved:** omitted `phone` keeps its current value; `null` or blank clears it. `fullName` is required.
3. **Resolved:** accept only the declared editable fields; ignore unknown JSON properties. The authenticated principal, not request payload, determines account identity. Email may appear in the authenticated owner's response but is not editable.
4. **Resolved:** use a narrow profile response containing email, full name, phone, and role (no `counterFail`).
5. **Resolved:** FE route `/staff/profile`, linked from Staff navigation; display email, full name, phone, and role.
6. **Resolved:** trim phone and allow up to 20 characters, without imposing a country-specific format.

## Snapshot limitations

- BE branch is based on fetched `origin/dev` at `f5e2baf`.
- FE `origin/dev` could not be fetched; its local worktree has unrelated modifications. FE contracts/routes above are not treated as current until synced.
- BE implementation is in progress on the isolated BL-03 worktree. Tests have not been run.

## Security finding

- Current `GET /api/user/profile` has no method-level `@PreAuthorize`; `JwtSecurityConfig` ends with `.anyRequest().permitAll()`. Add `@PreAuthorize("isAuthenticated()")` (or equivalent route rule) so anonymous requests receive 401. Preserve authenticated self-profile reads across roles; restrict only the new update operation to `ROLE_STAFF`.
