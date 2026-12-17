package com.example.candidates.controller;

import com.example.candidates.dto.CandidateRequest;
import com.example.candidates.dto.CandidateResponse;
import com.example.candidates.dto.CursorPageResponse;
import com.example.candidates.dto.PagedResponse;
import com.example.candidates.entity.CandidateStatus;
import com.example.candidates.exception.BadRequestException;
import com.example.candidates.service.CandidateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/candidates")
@Validated
@Tag(name = "Candidates", description = "Create, retrieve, update, delete, and search candidates")
public class CandidateController {

    private final CandidateService service;

    public CandidateController(CandidateService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Create a candidate")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Candidate created"),
            @ApiResponse(responseCode = "400", description = "Validation error"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "403", description = "Forbidden"),
            @ApiResponse(responseCode = "409", description = "Duplicate candidate email")
    })
    public ResponseEntity<CandidateResponse> create(@Valid @RequestBody CandidateRequest request) {
        CandidateResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/candidates/" + created.id()))
                .header(HttpHeaders.ETAG, formatEtag(created.version()))
                .body(created);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a candidate by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Candidate found"),
            @ApiResponse(responseCode = "400", description = "Invalid UUID"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "404", description = "Candidate not found")
    })
    public ResponseEntity<CandidateResponse> get(@PathVariable UUID id) {
        CandidateResponse candidate = service.get(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, formatEtag(candidate.version()))
                .body(candidate);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Replace a candidate")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Candidate updated"),
            @ApiResponse(responseCode = "400", description = "Validation error"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "403", description = "Forbidden"),
            @ApiResponse(responseCode = "404", description = "Candidate not found"),
            @ApiResponse(responseCode = "409", description = "Duplicate email or optimistic locking conflict")
    })
    public ResponseEntity<CandidateResponse> update(
            @PathVariable UUID id,
            @Parameter(description = "Optional optimistic locking ETag/version")
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Valid @RequestBody CandidateRequest request) {
        CandidateResponse updated = service.update(id, request, parseIfMatch(ifMatch));
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, formatEtag(updated.version()))
                .body(updated);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a candidate")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Candidate deleted"),
            @ApiResponse(responseCode = "400", description = "Invalid UUID or If-Match header"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "403", description = "Forbidden"),
            @ApiResponse(responseCode = "404", description = "Candidate not found"),
            @ApiResponse(responseCode = "409", description = "Optimistic locking conflict")
    })
    public void delete(
            @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
        service.delete(id, parseIfMatch(ifMatch));
    }

    @GetMapping
    @Operation(summary = "Search and filter candidates with bounded offset pagination")
    public PagedResponse<CandidateResponse> search(
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(required = false) @Size(max = 120) String location,
            @RequestParam(required = false) @Min(0) @Max(60) Integer minExperience,
            @RequestParam(required = false) @Min(0) @Max(60) Integer maxExperience,
            @RequestParam(required = false) CandidateStatus status,
            @RequestParam(required = false) @Size(max = 60) String skill,
            @RequestParam(defaultValue = "0") @Min(0) @Max(CandidateService.MAX_OFFSET_PAGE) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(CandidateService.MAX_PAGE_SIZE) int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir) {
        return service.search(q, location, minExperience, maxExperience,
                status, skill, page, size, sortBy, sortDir);
    }

    @GetMapping("/cursor")
    @Operation(summary = "Search and filter candidates using keyset cursor pagination (newest first)")
    public CursorPageResponse<CandidateResponse> searchCursor(
            @RequestParam(required = false) @Size(max = 120) String q,
            @RequestParam(required = false) @Size(max = 120) String location,
            @RequestParam(required = false) @Min(0) @Max(60) Integer minExperience,
            @RequestParam(required = false) @Min(0) @Max(60) Integer maxExperience,
            @RequestParam(required = false) CandidateStatus status,
            @RequestParam(required = false) @Size(max = 60) String skill,
            @RequestParam(required = false) @Size(max = 128) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(CandidateService.MAX_PAGE_SIZE) int size) {
        return service.searchCursor(q, location, minExperience, maxExperience, status, skill, cursor, size);
    }

    private String formatEtag(long version) {
        return "\"" + version + "\"";
    }

    private Long parseIfMatch(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String normalized = header.trim();
        if (normalized.startsWith("W/")) {
            normalized = normalized.substring(2).trim();
        }
        if (normalized.startsWith("\"") && normalized.endsWith("\"") && normalized.length() >= 2) {
            normalized = normalized.substring(1, normalized.length() - 1).trim();
        }
        try {
            long version = Long.parseLong(normalized);
            if (version < 0) {
                throw new BadRequestException("If-Match version must be non-negative.");
            }
            return version;
        } catch (NumberFormatException exception) {
            throw new BadRequestException("Invalid If-Match ETag header.");
        }
    }
}
