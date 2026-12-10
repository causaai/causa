package com.causa.app.core.services.impl;

import com.causa.app.common.constants.ApiConstants;
import com.causa.app.common.exceptions.InvalidPaginationException;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;
import com.causa.app.core.ports.DiagnosticRepository;
import com.causa.app.core.services.DiagnosticService;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Objects;
import java.util.Optional;

/**
 * Diagnostic service implementation providing list and get operations.
 */
@ApplicationScoped
public class DiagnosticServiceImpl implements DiagnosticService {

    private final DiagnosticRepository diagnosticRepository;

    @Inject
    public DiagnosticServiceImpl(DiagnosticRepository diagnosticRepository) {
        this.diagnosticRepository = Objects.requireNonNull(diagnosticRepository, "diagnosticRepository cannot be null");
    }

    @Override
    public PageResult<Diagnostic> listDiagnostics(Diagnostic.Filter filter, PageRequest pageRequest) {
        int size = pageRequest.size() <= 0
                ? Integer.parseInt(ApiConstants.Paths.Pagination.DEFAULT_PAGE_SIZE)
                : pageRequest.size();
        if (size > ApiConstants.Paths.Pagination.MAX_PAGE_SIZE) {
            throw new InvalidPaginationException(
                "page_size must be between 1 and " + ApiConstants.Paths.Pagination.MAX_PAGE_SIZE);
        }
        int page = pageRequest.page() <= 0 ? 1 : pageRequest.page();
        return diagnosticRepository.search(filter, PageRequest.of(page, size));
    }

    @Override
    public Optional<Diagnostic> getDiagnosticById(String diagnosticId) {
        return diagnosticRepository.findById(diagnosticId);
    }
}
