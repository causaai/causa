package com.causa.app.infrastructure.persistence.repositories;

import com.causa.app.core.domain.Alert;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;
import com.causa.app.core.ports.AlertRepository;
import com.causa.app.core.ports.DiagnosticRepository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory implementation of {@link DiagnosticRepository}.
 *
 * <p>Data is held in memory only, lost on restart, and not shared between running copies.
 */
@ApplicationScoped
public class InMemoryDiagnosticRepository implements DiagnosticRepository {

    private record Entry(Diagnostic diagnostic, long sequence) {}

    private final AlertRepository alertRepository;
    private final Map<String, Entry> store = new ConcurrentHashMap<>();
    private final AtomicLong sequenceGenerator = new AtomicLong();

    @Inject
    public InMemoryDiagnosticRepository(AlertRepository alertRepository) {
        this.alertRepository = alertRepository;
    }

    @Override
    public Diagnostic save(Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic cannot be null");
        store.compute(diagnostic.getDiagnosticId(), (id, existing) -> {
            long seq = existing != null ? existing.sequence() : sequenceGenerator.incrementAndGet();
            return new Entry(diagnostic, seq);
        });
        return diagnostic;
    }

    @Override
    public Optional<Diagnostic> findById(String diagnosticId) {
        if (diagnosticId == null) {
            return Optional.empty();
        }
        Entry entry = store.get(diagnosticId);
        return entry != null ? Optional.of(entry.diagnostic()) : Optional.empty();
    }

    @Override
    public PageResult<Diagnostic> search(Diagnostic.Filter filter, PageRequest pageRequest) {
        String workloadFilter = filter != null && filter.workload() != null && !filter.workload().isBlank()
                ? filter.workload() : null;
        String namespaceFilter = filter != null && filter.namespace() != null && !filter.namespace().isBlank()
                ? filter.namespace() : null;

        List<Diagnostic> filtered = store.values().stream()
                .sorted(Comparator.comparingLong(Entry::sequence).reversed())
                .filter(entry -> matches(entry.diagnostic(), workloadFilter, namespaceFilter))
                .map(Entry::diagnostic)
                .toList();

        long total = filtered.size();
        int page = pageRequest.page() <= 0 ? 1 : pageRequest.page();
        int size = pageRequest.size() <= 0 ? 20 : pageRequest.size();

        int fromIndex = (page - 1) * size;
        List<Diagnostic> pageItems;
        if (fromIndex >= total || fromIndex < 0) {
            pageItems = List.of();
        } else {
            int toIndex = (int) Math.min((long) fromIndex + size, total);
            pageItems = filtered.subList(fromIndex, toIndex);
        }

        return PageResult.of(pageItems, total, pageRequest);
    }

    private boolean matches(Diagnostic diagnostic, String workloadFilter, String namespaceFilter) {
        if (workloadFilter == null && namespaceFilter == null) {
            return true;
        }

        Optional<Alert> alertOpt = alertRepository.findById(diagnostic.getAlertId());
        if (alertOpt.isEmpty()) {
            return false;
        }

        Alert alert = alertOpt.get();

        if (workloadFilter != null && !workloadFilter.equals(alert.getWorkloadName())) {
            return false;
        }

        if (namespaceFilter != null) {
            String ns = alert.getWorkloadInfo() != null ? alert.getWorkloadInfo().namespace() : null;
            if (!namespaceFilter.equals(ns)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Clears all diagnostics from memory. Intended for test resets.
     */
    public void deleteAll() {
        store.clear();
        sequenceGenerator.set(0);
    }
}
