package com.causa.app.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.app.common.exceptions.InvalidPaginationException;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;
import com.causa.app.core.services.impl.DiagnosticServiceImpl;
import com.causa.app.infrastructure.persistence.repositories.InMemoryAlertRepository;
import com.causa.app.infrastructure.persistence.repositories.InMemoryDiagnosticRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

@DisplayName("DiagnosticServiceImpl Tests")
class DiagnosticServiceTest {

    private InMemoryDiagnosticRepository repository;
    private DiagnosticServiceImpl service;

    @BeforeEach
    void setUp() {
        InMemoryAlertRepository alertRepository = new InMemoryAlertRepository();
        repository = new InMemoryDiagnosticRepository(alertRepository);
        service = new DiagnosticServiceImpl(repository);
    }

    private Diagnostic saveDiagnostic(String id) {
        Diagnostic d = Diagnostic.builder()
                .diagnosticId(id)
                .alertId("alert-" + id)
                .status(DiagnosticStatus.COMPLETED)
                .generatedAt(Instant.now())
                .build();
        return repository.save(d);
    }

    @Test
    @DisplayName("Default page size is 20 when size <= 0")
    void defaultPageSizeWhenNonPositive() {
        saveDiagnostic("d1");

        PageResult<Diagnostic> zeroSize = service.listDiagnostics(Diagnostic.Filter.empty(), PageRequest.of(1, 0));
        assertEquals(20, zeroSize.pageSize());

        PageResult<Diagnostic> negativeSize = service.listDiagnostics(Diagnostic.Filter.empty(), PageRequest.of(1, -5));
        assertEquals(20, negativeSize.pageSize());
    }

    @Test
    @DisplayName("page_size = 100 is accepted")
    void pageSize100IsAccepted() {
        saveDiagnostic("d1");

        PageResult<Diagnostic> result = service.listDiagnostics(Diagnostic.Filter.empty(), PageRequest.of(1, 100));
        assertEquals(100, result.pageSize());
        assertEquals(1, result.items().size());
    }

    @Test
    @DisplayName("page_size > 100 throws InvalidPaginationException with exact message")
    void pageSizeExceedingMaxThrowsException() {
        InvalidPaginationException ex = assertThrows(
                InvalidPaginationException.class,
                () -> service.listDiagnostics(Diagnostic.Filter.empty(), PageRequest.of(1, 101))
        );
        assertEquals("page_size must be between 1 and 100", ex.getMessage());
    }

    @Test
    @DisplayName("page <= 0 is normalized to 1")
    void pageNonPositiveBecomesOne() {
        saveDiagnostic("d1");

        PageResult<Diagnostic> zeroPage = service.listDiagnostics(Diagnostic.Filter.empty(), PageRequest.of(0, 10));
        assertEquals(1, zeroPage.page());

        PageResult<Diagnostic> negativePage = service.listDiagnostics(Diagnostic.Filter.empty(), PageRequest.of(-2, 10));
        assertEquals(1, negativePage.page());
    }

    @Test
    @DisplayName("getDiagnosticById returns diagnostic when found")
    void getDiagnosticByIdWhenFound() {
        saveDiagnostic("diag-123");

        Optional<Diagnostic> found = service.getDiagnosticById("diag-123");
        assertTrue(found.isPresent());
        assertEquals("diag-123", found.get().getDiagnosticId());
    }

    @Test
    @DisplayName("getDiagnosticById returns empty when not found")
    void getDiagnosticByIdWhenNotFound() {
        Optional<Diagnostic> found = service.getDiagnosticById("missing-id");
        assertTrue(found.isEmpty());
    }
}
