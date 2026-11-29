# Implementation Plan: CV Generation with Existing Template

**Branch**: `feature/cv-template-generation` | **Date**: 2026-11-29 | **Spec**: specs/017-cv-template-generation/spec.md

## Summary

Add a CV builder feature that lets an authenticated candidate generate a CV using one of the predefined templates and their saved CV/profile data. Generated CVs are stored and support CRUD, following the established CoverLetter module pattern.

## Technical Context

**Language/Version**: Java 17 (Spring Boot 3.2.5)  
**Primary Dependencies**: Spring Web, Spring Data JPA, Lombok, MySQL, Flyway disabled (ddl-auto update)  
**Storage**: MySQL (`generated_cvs` table) + existing `user_cv`  
**Testing**: JUnit 5 + Mockito  
**Target Platform**: Backend REST API

## Constitution Check

- Follow existing module conventions (entity/repository/service/controller/DTO).
- Ownership checks and validation consistent with CoverLetterServiceImpl.
- No new external dependencies.

## Project Structure

```text
specs/017-cv-template-generation/
  spec.md
  plan.md
  research.md
  data-model.md
  quickstart.md
  contracts/
  tasks.md

src/main/java/com/aiinterview/platform/
  model/entity/GeneratedCv.java
  model/repository/GeneratedCvRepository.java
  model/dto/request/GeneratedCvGenerateRequest.java
  model/dto/response/GeneratedCvResponse.java
  model/dto/response/CvTemplateResponse.java
  service/document/GeneratedCvService.java
  service/document/impl/GeneratedCvServiceImpl.java
  controller/document/GeneratedCvController.java
```