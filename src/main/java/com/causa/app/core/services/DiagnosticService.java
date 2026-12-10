package com.causa.app.core.services;

import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;

import java.util.Optional;

/**
 * Service interface for querying diagnostics.
 */
public interface DiagnosticService {

    /**
     * Lists diagnostics matching the given filter, paginated and ordered newest first.
     *
     * @param filter      filter criteria (workload, namespace)
     * @param pageRequest pagination parameters
     * @return paginated diagnostic results
     */
    PageResult<Diagnostic> listDiagnostics(Diagnostic.Filter filter, PageRequest pageRequest);

    /**
     * Retrieves a single diagnostic by its unique ID.
     *
     * @param diagnosticId the diagnostic identifier
     * @return optional containing the diagnostic if found
     */
    Optional<Diagnostic> getDiagnosticById(String diagnosticId);
}
