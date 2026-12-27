# CV templates and AI Live introduction

- Scope: Backend
- Base: `dev`
- Date: 2026-12-27

## Changes
- Seed Editorial, Sidebar and Executive CV templates with an idempotent Flyway migration above existing date-based versions.
- Accept the new layout keys in admin template management and provide fallback metadata.
- Introduce the AI Live interviewer as “NVA đến từ AI Interview”; preserve the hiring company's name in the job context.

## Verification
- Docker Maven tests: `InterviewContextServiceTest` (3 passed), `AdminCvTemplateServiceImplTest` (8 passed).
- Dev Docker backend build and startup succeeded; `GET /api/v1/cv/templates` returned all six layouts.
- The pre-existing local change to `config/livetalking_static.yaml` is excluded from the PR.

## Related frontend
- The paired frontend PR updates the gallery and printable CV layouts.
