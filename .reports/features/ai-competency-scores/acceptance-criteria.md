# Acceptance criteria — Năng lực cốt lõi AI

1. Given an authenticated candidate with completed AI interview reports, when the candidate dashboard requests competency scores, then the API returns the rounded arithmetic mean of each stored rubric dimension: `chuyenMon`, `duAn`, `tuDuy`, and `truyenDat`.
2. Given reports belonging to other candidates, when a candidate requests their competency scores, then those reports are excluded.
3. Given no saved score for a dimension, when the dashboard renders, then it shows “Chưa có dữ liệu” for that dimension and never substitutes a demo/default value.
4. Given a candidate with no completed scored reports, when the dashboard loads, then the competency card renders its truthful no-data state and does not show demo badges or demo explanations.
5. Given the dashboard data request fails, when the page renders, then it shows the request error and a retry action without blocking unrelated dashboard data.
6. Given rubric scores exist, when displayed, then the four labels accurately describe their source fields: Kiến thức chuyên môn (`chuyenMon`), Kinh nghiệm dự án (`duAn`), Tư duy giải quyết vấn đề (`tuDuy`), and Kỹ năng truyền đạt (`truyenDat`); scores remain within 0–100.

## Scope
- Full-stack: authenticated candidate endpoint and candidate dashboard.
- Uses saved rubric reports only; does not synthesize scores from session totals or answer text.
- No schema migration, new scoring algorithm, or changes to interview evaluation.

## Risks / edge cases
- Legacy reports can have null dimensions; average each dimension independently and return null when it has no values.
- A candidate may have no completed reports; this is a normal empty state, not an error.
- Keep the new static route ahead of the `/{id}` route to avoid path-variable ambiguity.
