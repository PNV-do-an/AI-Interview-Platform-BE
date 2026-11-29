# Feature Specification: CV Generation with Existing Template

**Feature Branch**: `feature/cv-template-generation`  
**Created**: 2026-11-29  
**Status**: Draft  
**Input**: User description: "hoàn thành chức năng tạo CV với template đã có"

## User Scenarios & Testing

### User Story 1 - Generate a CV from an existing template (Priority: P1)

As a candidate, I want to generate a complete CV using one of the available CV templates and my saved CV data, so that I can produce a ready-to-use CV without starting from scratch.

**Why this priority**: This is the core value of the feature.

**Independent Test**: A logged-in candidate selects a template and a saved CV, calls generate, and receives generated CV content plus a stored record.

**Acceptance Scenarios**:

1. **Given** a candidate has a parsed CV, **When** they generate a CV with a valid template id, **Then** the system returns generated CV content and stores it under their account.
2. **Given** a candidate selects a template without a saved CV, **When** they generate, **Then** the system uses candidate profile data and still returns generated CV content.
3. **Given** an invalid template id, **When** generate is called, **Then** the system returns 400.

### User Story 2 - Manage generated CVs (Priority: P2)

As a candidate, I want to list, view, edit and delete my generated CVs, so that I can refine them over time.

**Independent Test**: Candidate can CRUD generated CV records they own.

**Acceptance Scenarios**:

1. **Given** generated CVs exist, **When** candidate lists them, **Then** only their own records are returned.
2. **Given** a generated CV id of another user, **When** viewed/edited/deleted, **Then** access is denied (400).

### User Story 3 - Browse available templates (Priority: P3)

As a candidate, I want to see available CV templates, so that I can choose a style.

**Independent Test**: GET templates returns a non-empty list.

## Requirements

### Functional Requirements

- **FR-001**: System MUST expose a list of predefined CV templates (id, name, description).
- **FR-002**: System MUST allow an authenticated candidate to generate a CV from a template using optional saved CV data and optional job context.
- **FR-003**: System MUST store generated CV content with owner, template id, title, and timestamps.
- **FR-004**: System MUST allow owner to list, get, update content, and delete generated CVs.
- **FR-005**: System MUST validate template id and ownership.
- **FR-006**: System MUST generate deterministic offline content when AI is unavailable (rule-based), following CoverLetter pattern.

### Key Entities

- **GeneratedCv**: id, owner, templateId, title, content, createdAt, updatedAt.
- **CvTemplate**: id, name, description (static/predefined).

## Success Criteria

- **SC-001**: Candidate can generate and retrieve a CV in one request flow.
- **SC-002**: Ownership checks prevent cross-user access.
- **SC-003**: Templates list is non-empty.

## Assumptions

- Templates are predefined in code (no admin CRUD) for MVP.
- Generated CV content is text (Markdown/plain), not binary PDF.
- AI generation may be mocked in tests; rule-based fallback is acceptable.