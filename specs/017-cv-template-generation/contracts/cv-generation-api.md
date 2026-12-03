# CV Generation API

## GET /api/v1/cv/templates

Returns list of predefined CV templates.

Response: `{ success, data: [{ id, name, description }] }`

## POST /api/v1/cv/generate (or /api/v1/generated-cvs/generate)

Request:
```json
{ "templateId": "modern", "cvId": 3, "jobId": 12, "title": "My CV" }
```

Response: `{ success, data: { id, templateId, title, content, createdAt, updatedAt } }`

## GET /api/v1/generated-cvs/my

List current user's generated CVs.

## GET /api/v1/generated-cvs/{id}

Get one.

## PATCH /api/v1/generated-cvs/{id}

Body: `{ "content": "..." }`

## DELETE /api/v1/generated-cvs/{id}