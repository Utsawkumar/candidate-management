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
import com.example.candidates.repository.CandidateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CandidateServiceTest {

    @Mock
    private CandidateRepository repository;

    @InjectMocks
    private CandidateService service;

    private CandidateRequest request;

    @BeforeEach
    void setUp() {
        request = new CandidateRequest("Ada", "Lovelace", "ADA@example.com",
                null, "London", 5, List.of("Java", "SQL"), CandidateStatus.NEW);
    }

    @Test
    void createNormalizesEmailAndSkills() {
        when(repository.saveAndFlush(any(Candidate.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CandidateResponse response = service.create(request);

        assertEquals("ada@example.com", response.email());
        assertEquals(List.of("java", "sql"), response.skills());
        assertEquals(0L, response.version());
        verify(repository).saveAndFlush(any(Candidate.class));
    }

    @Test
    void createThrowsConflictOnDuplicateEmail() {
        when(repository.saveAndFlush(any(Candidate.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThrows(ConflictException.class, () -> service.create(request));
    }

    @Test
    void getThrowsWhenCandidateDoesNotExist() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.get(id));
    }

    @Test
    void updateRejectsStaleVersion() throws Exception {
        Candidate existing = new Candidate("Ada", "Lovelace", "ada@example.com", null,
                "London", 5, List.of("java"), CandidateStatus.NEW);
        var versionField = Candidate.class.getDeclaredField("version");
        versionField.setAccessible(true);
        versionField.set(existing, 2L);

        when(repository.findById(existing.getId())).thenReturn(Optional.of(existing));

        assertThrows(ConflictException.class, () -> service.update(existing.getId(), request, 1L));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void updateRejectsConflictingHeaderAndBodyVersions() {
        CandidateRequest bodyWithVersion = new CandidateRequest(
                "Ada", "Lovelace", "ada@example.com", null, "London", 5,
                List.of("Java"), CandidateStatus.NEW, 2L);

        assertThrows(BadRequestException.class,
                () -> service.update(UUID.randomUUID(), bodyWithVersion, 1L));
        verifyNoInteractions(repository);
    }

    @Test
    void deleteThrowsNotFoundWhenNoRowsDeleted() {
        UUID id = UUID.randomUUID();
        when(repository.deleteCandidateById(id)).thenReturn(0);

        assertThrows(ResourceNotFoundException.class, () -> service.delete(id));
    }

    @Test
    void deleteWithMatchingIfMatchSucceeds() {
        Candidate existing = new Candidate("Ada", "Lovelace", "ada@example.com", null,
                "London", 5, List.of("java"), CandidateStatus.NEW);
        when(repository.findById(existing.getId())).thenReturn(Optional.of(existing));

        service.delete(existing.getId(), 0L);

        verify(repository).delete(existing);
    }

    @Test
    void deleteWithStaleIfMatchThrowsConflict() throws Exception {
        Candidate existing = new Candidate("Ada", "Lovelace", "ada@example.com", null,
                "London", 5, List.of("java"), CandidateStatus.NEW);
        var versionField = Candidate.class.getDeclaredField("version");
        versionField.setAccessible(true);
        versionField.set(existing, 3L);
        when(repository.findById(existing.getId())).thenReturn(Optional.of(existing));

        assertThrows(ConflictException.class, () -> service.delete(existing.getId(), 2L));
        verify(repository, never()).delete(any(Candidate.class));
    }

    @Test
    void searchRejectsInvalidExperienceRange() {
        assertThrows(BadRequestException.class, () ->
                service.search(null, null, 8, 3, null, null, 0, 20, "createdAt", "desc"));
        verifyNoInteractions(repository);
    }

    @Test
    void searchRejectsOversizedPage() {
        assertThrows(BadRequestException.class, () ->
                service.search(null, null, null, null, null, null, 0, 101, "createdAt", "desc"));
        verifyNoInteractions(repository);
    }

    @Test
    void searchRejectsUnsupportedSortFieldOrDirection() {
        assertThrows(BadRequestException.class, () ->
                service.search(null, null, null, null, null, null, 0, 20, "password", "desc"));
        assertThrows(BadRequestException.class, () ->
                service.search(null, null, null, null, null, null, 0, 20, "createdAt", "sideways"));
        verifyNoInteractions(repository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchMapsPagedResponseWithNextCursor() throws Exception {
        Candidate c1 = new Candidate("Ada", "Lovelace", "ada@example.com", null,
                "London", 5, List.of("java"), CandidateStatus.NEW);
        var createdField = Candidate.class.getDeclaredField("createdAt");
        createdField.setAccessible(true);
        createdField.set(c1, Instant.parse("2026-01-01T00:00:00Z"));

        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(c1), PageRequest.of(0, 1), 2));

        PagedResponse<CandidateResponse> page = service.search(
                null, null, null, null, null, null, 0, 1, "createdAt", "desc");

        assertEquals(1, page.content().size());
        assertEquals(2L, page.totalElements());
        assertFalse(page.last());
        assertNotNull(page.nextCursor());
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchCursorSetsHasMoreAndNextCursor() throws Exception {
        Candidate c1 = new Candidate("Ada", "Lovelace", "ada@example.com", null,
                "London", 5, List.of("java"), CandidateStatus.NEW);
        Candidate c2 = new Candidate("Grace", "Hopper", "grace@example.com", null,
                "NYC", 10, List.of("sql"), CandidateStatus.SCREENING);
        var createdField = Candidate.class.getDeclaredField("createdAt");
        createdField.setAccessible(true);
        createdField.set(c1, Instant.parse("2026-01-02T00:00:00Z"));
        createdField.set(c2, Instant.parse("2026-01-01T00:00:00Z"));

        when(repository.findBy(any(Specification.class), any(Function.class)))
                .thenReturn(List.of(c1, c2));

        CursorPageResponse<CandidateResponse> response = service.searchCursor(
                null, null, null, null, null, null, null, 1);

        assertEquals(1, response.content().size());
        assertTrue(response.hasMore());
        assertNotNull(response.nextCursor());
    }
}
