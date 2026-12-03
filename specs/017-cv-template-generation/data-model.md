# Data Model: CV Generation with Existing Template

## GeneratedCv

| Field | Type | Notes |
|-------|------|-------|
| id | Long | PK |
| candidate | User | owner, required |
| templateId | String | predefined template id |
| title | String | optional |
| content | TEXT | generated CV content |
| createdAt | LocalDateTime | |
| updatedAt | LocalDateTime | |

## CvTemplate (static)

| Field | Type | Notes |
|-------|------|-------|
| id | String | e.g. modern, classic, minimal |
| name | String | display name |
| description | String | |

## Relationships

- GeneratedCv.candidate -> User (many-to-one)
- Optional reference to UserCv/job via request params but not persisted for MVP.