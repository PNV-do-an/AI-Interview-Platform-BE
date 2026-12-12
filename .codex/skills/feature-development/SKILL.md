---
name: feature-development
description: Develop, fix, or design a backend feature end-to-end with explicit phase checkpoints, acceptance criteria, implementation, review, testing, and a final report. Use for feature, bug-fix, or backend design requests in this repository.
---

# Feature Development Workflow

Use this workflow for feature development, bug fixes, or backend design requests. Keep the work focused on the user's stated scope and follow the repository's `AGENTS.md` or other local instructions when present.

## Mandatory checkpoints

- Stop after every phase and present a short summary.
- Continue to the next phase only after explicit approval such as `ok`, `continue`, `tiếp`, or `duyệt`.
- Never implement, review, test, or write the final report in the same phase as the preceding approval checkpoint.
- If the user requests changes, revise only the current phase and present it again.
- Do not commit or push without explicit confirmation. Never push directly to `dev` or `main`.
- For design-only or brainstorming requests, stop permanently after Phase 1.

## Inputs to confirm

Before Phase 0, identify:

- The requirement and whether it is a feature, bug, or design-only request.
- A short kebab-case slug, no longer than 40 characters.
- The proposed branch and report directory.

## Phase 0 — Setup [CHECKPOINT]

1. Restate the requirement, type, slug, branch, and report directory.
2. Ask for explicit confirmation before creating or pushing a branch. Do not run Git mutation commands before approval.
3. After approval, use the repository's normal Git workflow. The suggested branch names are `feature/<slug>` or `fix/<slug>`.
4. Keep the branch once created; do not recreate or switch it in later phases.

Reports use:

- Feature: `.reports/features/<slug>/`
- Bug: `.reports/bugs/<slug>/`
- Acceptance criteria: `<report-dir>/acceptance-criteria.md`
- Final report: `<report-dir>/report.md`

## Phase 1 — Requirements and acceptance criteria [CHECKPOINT]

Act as the business analyst. Turn the requirement into user stories and Given/When/Then acceptance criteria. Identify open questions, edge cases, assumptions, risks, and out-of-scope items. Save the approved draft to `acceptance-criteria.md` only when the user has authorized that file change. Stop and wait for approval before implementation.

## Phase 2 — Implementation [CHECKPOINT]

Implement the approved acceptance criteria in the repository. Inspect existing architecture and conventions first. Keep changes minimal and focused. Run the relevant build or targeted tests, preferably `mvnw test` for this Spring Boot repository, and fix failures caused by the change. Record changed files and the verification result. Stop and ask for approval before review.

## Phase 3 — Review [CHECKPOINT]

Review the changed code for:

- Security, authentication, authorization, validation, secrets, injection, and data exposure.
- Correctness, maintainability, regression risk, error handling, and API compatibility.

Report findings by severity with file and line references when available. Stop and ask whether to fix findings or document accepted risks. Do not start testing automatically.

## Phase 4 — Testing [CHECKPOINT]

Run the relevant unit/integration tests and exercise affected API endpoints using the repository's available HTTP files or test scripts. Record commands, status codes, expected results, actual results, and pass/fail outcomes. If anything fails, stop and ask whether to return to Phase 2. If everything passes, stop and ask for approval to write the final report.

## Phase 5 — Final report

Only after explicit approval, create `<report-dir>/report.md` with:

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
<criteria with Pass/Fail status>

## 3. Implementation Summary
<what changed>

## 4. File Changes
| Status | File |
|--------|------|
| M/A/D  | path |

## 5. Review Results
### Security Review
<findings or No findings>

### Code Review
<findings or Approved>

## 6. Testing Results
### Unit Tests
- Command: ...
- Result: ...

### API Tests
| Endpoint | Method | Expected | Actual | Result |
|----------|--------|----------|--------|--------|

## 7. Open Issues / Follow-ups
<list>
```

Set `Completed` only when the acceptance criteria pass, review findings are addressed or explicitly accepted, and tests pass.

## Safety and repository rules

- Do not commit secrets; use environment variables.
- Do not broaden the user's request based on this workflow.
- If requirements remain ambiguous, stay in Phase 1 and ask focused questions.
- If a requested tool or command is unavailable, explain the limitation and use the safest repository-supported alternative.
