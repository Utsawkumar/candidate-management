package com.example.candidates.service;

import com.example.candidates.dto.CandidateRequest;
import com.example.candidates.dto.CandidateResponse;
import com.example.candidates.dto.CursorPageResponse;
import com.example.candidates.dto.PagedResponse;
import com.example.candidates.entity.Candidate;
import com.example.candidates.entity.CandidateStatus;
import com.example.candidates.exception.BadRequestException;
import com.example.candidates.exception.ConflictException;
import com.example.candidates.exception.ResourceNotFoundException;
import com.example.candidates.mapper.CandidateMapper;
import com.example.candidates.repository.CandidateRepository;
import com.example.candidates.specification.CandidateSpecifications;
import com.example.candidates.util.CandidateCursor;
import com.example.candidates.util.CandidateSortField;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@Transactional
public class CandidateService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_OFFSET_PAGE = 10_000;
    private static final Sort DEFAULT_KEYSET_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id"));

    private final CandidateRepository repository;

    public CandidateService(CandidateRepository repository) {
        this.repository = repository;
    }

    public CandidateResponse create(CandidateRequest request) {
        Candidate candidate = CandidateMapper.toEntity(request);

        try {
            return CandidateMapper.toResponse(repository.saveAndFlush(candidate));
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException("A candidate with this email already exists.");
        }
    }

    @Transactional(readOnly = true)
    public CandidateResponse get(UUID id) {
        return CandidateMapper.toResponse(findCandidate(id));
    }

    public CandidateResponse update(UUID id, CandidateRequest request) {
        return update(id, request, null);
    }

    public CandidateResponse update(UUID id, CandidateRequest request, Long ifMatchVersion) {
        if (ifMatchVersion != null && request.version() != null && !ifMatchVersion.equals(request.version())) {
            throw new BadRequestException("Conflicting version values in If-Match header and request body.");
        }

        Candidate candidate = findCandidate(id);
        Long expectedVersion = ifMatchVersion != null ? ifMatchVersion : request.version();
        if (expectedVersion != null && expectedVersion != candidate.getVersion()) {
            throw new ConflictException(
                    "This candidate was modified by another request. Reload it and try again.");
        }

        CandidateMapper.updateEntity(candidate, request);

        try {
            return CandidateMapper.toResponse(repository.saveAndFlush(candidate));
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException("A candidate with this email already exists.");
        }
    }

    public void delete(UUID id) {
        delete(id, null);
    }

    public void delete(UUID id, Long ifMatchVersion) {
        if (ifMatchVersion != null) {
            Candidate candidate = findCandidate(id);
            if (ifMatchVersion != candidate.getVersion()) {
                throw new ConflictException(
                        "This candidate was modified by another request. Reload it and try again.");
            }
            repository.delete(candidate);
            return;
        }

        int deleted = repository.deleteCandidateById(id);
        if (deleted == 0) {
            throw new ResourceNotFoundException("Candidate not found: " + id);
        }
    }

    @Transactional(readOnly = true)
    public PagedResponse<CandidateResponse> search(String query, String location,
                                                   Integer minExperience, Integer maxExperience,
                                                   CandidateStatus status, String skill,
                                                   int page, int size,
                                                   String sortBy, String sortDir) {
        if (page < 0 || page > MAX_OFFSET_PAGE) {
            throw new BadRequestException("Page must be between 0 and " + MAX_OFFSET_PAGE
                    + ". Use /api/v1/candidates/cursor for deep traversal.");
        }
        validatePageSizeAndExperience(size, minExperience, maxExperience);

        Sort sort = buildSort(sortBy, sortDir);
        var pageable = PageRequest.of(page, size, sort);
        Page<Candidate> result = repository.findAll(
                CandidateSpecifications.matches(query, location, minExperience, maxExperience, status, skill),
                pageable);

        List<CandidateResponse> content = result.getContent().stream()
                .map(CandidateMapper::toResponse)
                .toList();

        String nextCursor = null;
        if (isDefaultNewestFirstSort(sortBy, sortDir) && !result.isLast() && !result.getContent().isEmpty()) {
            nextCursor = CandidateCursor.encode(result.getContent().getLast());
        }

        return new PagedResponse<>(
                content,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.isFirst(),
                result.isLast(),
                nextCursor
        );
    }

    @Transactional(readOnly = true)
    public CursorPageResponse<CandidateResponse> searchCursor(String query, String location,
                                                              Integer minExperience, Integer maxExperience,
                                                              CandidateStatus status, String skill,
                                                              String cursor, int size) {
        validatePageSizeAndExperience(size, minExperience, maxExperience);

        Specification<Candidate> spec = CandidateSpecifications.matches(
                query, location, minExperience, maxExperience, status, skill);
        if (cursor != null && !cursor.isBlank()) {
            CandidateCursor decoded = CandidateCursor.decode(cursor);
            spec = spec.and(CandidateSpecifications.cursorBefore(decoded.createdAt(), decoded.id()));
        }

        List<Candidate> rows = repository.findBy(
                spec,
                q -> q.sortBy(DEFAULT_KEYSET_SORT).limit(size + 1).all());

        boolean hasMore = rows.size() > size;
        List<Candidate> pageRows = hasMore ? rows.subList(0, size) : rows;
        List<CandidateResponse> content = pageRows.stream()
                .map(CandidateMapper::toResponse)
                .toList();
        String nextCursor = hasMore && !pageRows.isEmpty()
                ? CandidateCursor.encode(pageRows.getLast())
                : null;

        return new CursorPageResponse<>(content, size, hasMore, nextCursor);
    }

    private void validatePageSizeAndExperience(int size, Integer minExperience, Integer maxExperience) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
        }
        if (minExperience != null && maxExperience != null && minExperience > maxExperience) {
            throw new BadRequestException("Minimum experience cannot exceed maximum experience.");
        }
    }

    private Sort buildSort(String sortBy, String sortDir) {
        CandidateSortField field = CandidateSortField.fromParam(sortBy);
        Sort.Direction direction = parseDirection(sortDir);
        return Sort.by(new Sort.Order(direction, field.property()),
                new Sort.Order(direction, "id"));
    }

    private Sort.Direction parseDirection(String sortDir) {
        if (sortDir == null || sortDir.isBlank()) {
            return Sort.Direction.DESC;
        }
        return switch (sortDir.trim().toLowerCase(Locale.ROOT)) {
            case "asc" -> Sort.Direction.ASC;
            case "desc" -> Sort.Direction.DESC;
            default -> throw new BadRequestException("Unsupported sortDir. Allowed values: asc, desc.");
        };
    }

    private boolean isDefaultNewestFirstSort(String sortBy, String sortDir) {
        return CandidateSortField.fromParam(sortBy) == CandidateSortField.CREATED_AT
                && parseDirection(sortDir) == Sort.Direction.DESC;
    }

    private Candidate findCandidate(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Candidate not found: " + id));
    }
}
