# AI Interview Platform — Backend

Spring Boot 3.2.5 backend (Java 17, Maven) for the AI Interview Platform.
Package root: `com.aiinterview.platform`.

## Build & verify

```bash
# compile
./mvnw -q compile

# run all tests
./mvnw test

# run a single test class
./mvnw test -Dtest=SomeServiceTest

# run the app (port 8080 by default)
./mvnw spring-boot:run
```

On Windows use `mvnw.cmd`. Prefer running targeted tests for touched modules, then full `mvnw test` before finishing.

## Project structure

```
src/main/java/com/aiinterview/platform/
├── AiInterviewPlatformApplication.java   # entry point
├── config/          # Spring @Configuration, seeders, migrations, scheduling
├── controller/      # REST controllers grouped by domain (auth, job, payment, ...)
├── model/
│   ├── dto/request  # inbound payloads (Bean Validation)
│   ├── dto/response # outbound payloads
│   ├── entity/      # JPA entities
│   ├── enums/       # domain enums
│   ├── repository/  # Spring Data JPA repositories
│   └── specification/ # JPA Specifications
├── security/        # JWT filter/config, Spring Security, utils
├── service/         # interfaces grouped by domain
│   └── <domain>/impl/ # implementations
└── common/
    ├── exception/   # exception types + GlobalExceptionHandler
    ├── response/    # ApiResponse wrapper
    └── util/        # shared helpers

src/main/resources/
├── application.yml  # env-driven config (DB, mail, ports)
└── db/             # SQL scripts

src/test/java/...    # mirrors main package layout
```

## Architecture & conventions

- Layered: controller → service interface → service impl → repository. Keep controllers thin; business logic lives in services.
- Dependency injection via constructor (`@RequiredArgsConstructor` + final fields). Lombok is available — use `@Data`, `@Builder`, `@Slf4j`, etc. where consistent with existing code.
- Service interfaces live in `service/<domain>/`, implementations in `service/<domain>/impl/` named `*Impl`.
- Controllers return `ResponseEntity<ApiResponse<T>>` with the shared `ApiResponse` wrapper; follow existing response shape.
- DTOs: request DTOs under `model/dto/request`, response DTOs under `model/dto/response`. Add Bean Validation (`@Valid`, `@NotBlank`, `@Size`, ...) on request DTOs; controllers use `@Valid @RequestBody`.
- Entities use JPA annotations; repositories extend Spring Data JPA. Use JPA Specifications for dynamic queries.
- Exceptions: throw domain exceptions from `common/exception`; `GlobalExceptionHandler` maps them to HTTP responses. Do not leak stack traces to clients.
- Security: endpoints protected by Spring Security + JWT (`security/jwt`). Use `@PreAuthorize` for role checks. Never log secrets or tokens.
- Database: MySQL via env vars (`DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`). `ddl-auto: update`; Flyway disabled. Do not commit real credentials.
- Configuration is env-driven with sensible defaults in `application.yml`. New config goes under `app.*` or Spring namespaces; document new env vars in `.env.example`.
- Mail via Gmail API/SMTP controlled by env (`MAIL_*`, `GMAIL_*`, `APP_MAIL_DEV_LOG`).

## Coding style

- Java 17 features are fine (records, switch expressions, text blocks) but match surrounding code style.
- Package by domain under the layers above; do not create ad-hoc top-level packages.
- Naming: `*Controller`, `*Service` / `*ServiceImpl`, `*Repository`, `*Request`/`*Response`, `*Exception`.
- Keep methods focused; prefer small, testable units. Avoid unrelated refactors in a change.
- Use parameterized queries / JPA; never concatenate user input into SQL/JPQL.
- Validate and sanitize all external input; enforce file type/size on uploads.
- Logging via SLF4J (`@Slf4j`); never log PII, tokens, or secrets.
- No debug leftovers (`System.out`, temporary prints, commented-out code).
- Prefer editing existing files over creating new ones.

## Testing

- Tests mirror `src/main` package layout under `src/test/java`.
- Use Spring Boot Test (`@SpringBootTest`, slice tests) and JUnit 5. Testcontainers available for DB tests.
- Run `./mvnw test` (or targeted `-Dtest=`) after changes; fix failures before finishing.

## Git / workflow

- Branch from main; small focused commits. Do not commit secrets or large binaries.
- Update docs in `docs/` or `spec/` when behavior changes.
