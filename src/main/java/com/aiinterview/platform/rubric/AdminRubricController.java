package com.aiinterview.platform.rubric;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.enums.QuestionArchetype;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.aiinterview.platform.rubric.RubricDefinition.*;

@RestController
@RequestMapping("/api/v1/admin/rubrics")
@PreAuthorize("hasRole('ADMIN')")
public class AdminRubricController {
    private final RubricService service;
    public AdminRubricController(RubricService service) { this.service = service; }
    @GetMapping public ApiResponse<List<RubricDefinition>> list() { return ApiResponse.success(service.list()); }
    @GetMapping("/{archetype}") public ApiResponse<RubricDefinition> get(@PathVariable QuestionArchetype archetype) { return ApiResponse.success(service.latest(archetype)); }
    @PutMapping("/{archetype}") public ApiResponse<RubricDefinition> update(@PathVariable QuestionArchetype archetype, @RequestBody Update body) { return ApiResponse.success(service.update(archetype, body)); }
    /** Explicit initialization, with the same validated definition contract and expectedRevision=0. */
    @PostMapping("/{archetype}/initialize") public ApiResponse<RubricDefinition> initialize(@PathVariable QuestionArchetype archetype, @RequestBody Update body) {
        if (body == null) throw new BadRequestException("Request body is required");
        if (body.expectedRevision() == null || body.expectedRevision() != 0) throw new BadRequestException("Initialization requires expectedRevision=0");
        return ApiResponse.success(service.update(archetype, body));
    }
    @PostMapping("/{archetype}/preview") public ApiResponse<Result> preview(@PathVariable QuestionArchetype archetype, @RequestBody Preview body) {
        if (body == null) throw new BadRequestException("Request body is required");
        return ApiResponse.success(service.calculate(service.latest(archetype), body.scores()));
    }
}
