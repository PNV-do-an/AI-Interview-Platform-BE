# Bug 6: CORS configuration

- Branch: `fix/bug-code-review-11-12-2026`.
- Context: wildcard CORS was intentionally enabled for fast development testing. This change restores configurable origin restrictions.
- Given comma-separated CORS_ALLOWED_ORIGINS, then trim/deduplicate and allow only those exact HTTP(S) origins.
- Given empty, wildcard, credential-bearing or path/query/fragment origins, then fail configuration rather than silently allowing all origins.
- Given a disallowed origin, then reject both actual CORS requests and preflight without Access-Control-Allow-Origin.
- Given Bearer authentication, then allow Authorization preflight without credentialed CORS by default.
- Given an explicitly required credentialed flow, then CORS_ALLOW_CREDENTIALS=true enables credentials with the same exact allowlist.

## Configuration

```dotenv
CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:5173,https://app.example.com
CORS_ALLOW_CREDENTIALS=false
```

Origins contain scheme/host/optional port, without trailing slash or URL path. Existing default remains http://localhost:3000. Configure actual frontend origins on deployment.

## Tests added

JwtCorsConfigurationTest covers allowed Bearer preflight, rejected origins, explicit credentials and invalid configuration. Test execution is not yet confirmed.
