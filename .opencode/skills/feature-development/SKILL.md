---
name: Feature Development
description: Develop or fix a feature end-to-end. BA analyzes requirements into acceptance criteria, developer implements, reviewer reviews, then generate a report with ACs, status, file changes, review results, API test results, and unit test results.
---

# Feature Development Workflow

Use this skill when the user asks to develop or fix a feature/bug. It orchestrates the BA, senior developer, security reviewer, and API tester subagents.

## Inputs to gather
- Requirement description (feature or bug).
- Whether it is a feature or a bug (determines report location and branch prefix: `feature` or `fix`).
- Short slug for the report directory and branch name (kebab-case, <= 40 chars).

## Branching (do this first)
Before any analysis or edits, create and switch to a new branch from `dev`:

```bash
git fetch origin
git checkout dev
git pull origin dev
git checkout -b <feature|fix>/<short-description>
git push -u origin <feature|fix>/<short-description>
```

- Branch prefix is `feature` for new functionality, `fix` for bug fixes.
- `<short-description>` is the kebab-case slug.
- Setting upstream (`-u`) ensures subsequent `git push` targets this branch, never `dev`.
- Never commit or push directly to `dev`/`main`.

## Locations
- Feature report: `.reports/features/<slug>/`
- Bug report: `.reports/bugs/<slug>/`
- Report file: `<report-dir>/report.md`
- Acceptance criteria file: `<report-dir>/acceptance-criteria.md`

## Phase 1 — BA analysis (subagent: business-analyst / ba)
1. Use the `subagent` tool to launch `business-analyst` (or `ba`) with the requirement.
2. Collect the produced user stories and acceptance criteria (Given/When/Then).
3. Save ACs to `<report-dir>/acceptance-criteria.md`.
4. Present ACs to the user; confirm or refine before implementation. Do not proceed without agreement.

## Phase 2 — Implementation (subagent: spring-boot-senior-developer)
1. Use the `subagent` tool to launch `spring-boot-senior-developer` with the approved ACs.
2. The developer implements all tasks needed to satisfy ACs, following AGENTS.md conventions.
3. The developer runs the build: `mvnw test` (or targeted `-Dtest=`) and fixes failures.
4. Record changed files (`git diff --name-status` / `git status`).

## Phase 3 — Review (subagent: security-reviewer)
1. Use the `subagent` tool to launch `security-reviewer` on the changed code.
2. Additionally, use the `general` subagent for a broader correctness/regression review.
3. Record findings by severity with file/line references and remediation. Address Critical/High before completion.

## Phase 4 — Testing (subagents: spring-boot-senior-developer, api-tester)
1. Use the `spring-boot-senior-developer` subagent to run unit tests: `mvnw test` (or targeted `-Dtest=` / harness scripts in `scripts/testcheck/`); record pass/fail counts.
2. Use the `api-tester` subagent to exercise affected endpoints using `api-test.http`, IntelliJ HTTP client, or curl; record request/response outcomes and status codes in the API Tests table.
3. If a unit or API test fails, loop back to Phase 2 with the `spring-boot-senior-developer` subagent.

## Phase 5 — Report
Create `<report-dir>/report.md` using the template below, filling all sections. Update status to `Completed` only when ACs pass and reviews are addressed.

### Report template
```markdown
# <Feature/Bug title>

- Type: feature | bug
- Branch: <feature|fix>/<slug>
- Slug: <slug>
- Date: <YYYY-MM-DD>
- Status: In Progress | Completed | Blocked

## 1. Requirement
<original request>

## 2. Acceptance Criteria
<copy from acceptance-criteria.md; mark each Pass/Fail>

## 3. Implementation Summary
<what was done>

## 4. File Changes
| Status | File |
|--------|------|
| M/A/D  | path |

## 5. Review Results
### Security Review
<findings by severity or "No findings">

### Code Review
<findings or "Approved">

## 6. Testing Results
### Unit Tests
- Command: ...
- Result: X passed, Y failed

### API Tests
| Endpoint | Method | Expected | Actual | Result |
|----------|--------|----------|--------|--------|

## 7. Open Issues / Follow-ups
<list>
```

## Notes
- Keep changes minimal and focused; follow AGENTS.md.
- Do not commit secrets. Use env vars.
- If requirements are ambiguous, stop at Phase 1 and ask the user.
