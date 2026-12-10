package com.causa.app.core.ports;

import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;

import java.util.Optional;

/**
 * Diagnostic repository port for storing and querying diagnostics.
 */
public interface DiagnosticRepository {

    /** Stores a diagnostic. Saving an id that already exists replaces it and keeps its original position in the newest-first order. */
    Diagnostic save(Diagnostic diagnostic);

    Optional<Diagnostic> findById(String diagnosticId);

    /** Newest first. Filter values match the linked alert exactly; blank values are ignored. */
    PageResult<Diagnostic> search(Diagnostic.Filter filter, PageRequest pageRequest);
}
