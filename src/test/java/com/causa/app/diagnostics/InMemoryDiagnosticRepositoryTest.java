package com.causa.app.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.causa.app.common.constants.AlertConstants.AlertSeverity;
import com.causa.app.common.constants.AlertConstants.AlertStatus;
import com.causa.app.common.constants.DiagnosticConstants.DiagnosticStatus;
import com.causa.app.core.domain.Alert;
import com.causa.app.core.domain.Diagnostic;
import com.causa.app.core.domain.PageRequest;
import com.causa.app.core.domain.PageResult;
import com.causa.app.infrastructure.persistence.repositories.InMemoryAlertRepository;
import com.causa.app.infrastructure.persistence.repositories.InMemoryDiagnosticRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@DisplayName("InMemoryDiagnosticRepository Tests")
class InMemoryDiagnosticRepositoryTest {

    private InMemoryAlertRepository alertRepository;
    private InMemoryDiagnosticRepository diagnosticRepository;

    @BeforeEach
    void setUp() {
        alertRepository = new InMemoryAlertRepository();
        diagnosticRepository = new InMemoryDiagnosticRepository(alertRepository);
    }

    private Alert saveAlert(String id, String workload, String namespace) {
        Alert alert = Alert.builder()
                .alertId(id)
                .alertName("Alert-" + id)
                .severity(AlertSeverity.CRITICAL)
                .status(AlertStatus.PROCESSED)
                .workloadInfo(Alert.WorkloadInfo.of("pod-" + id, workload, namespace, "cluster", "Deployment"))
                .workloadName(workload)
                .build();
        return alertRepository.save(alert);
    }

    private Diagnostic saveDiagnostic(String id, String alertId) {
        Diagnostic d = Diagnostic.builder()
                .diagnosticId(id)
                .alertId(alertId)
                .status(DiagnosticStatus.COMPLETED)
                .generatedAt(Instant.now())
                .build();
        return diagnosticRepository.save(d);
    }

    @Test
    @DisplayName("Returns diagnostics newest first (by save sequence)")
    void returnsDiagnosticsNewestFirst() {
        saveAlert("a1", "w1", "ns1");
        saveAlert("a2", "w2", "ns2");
        saveAlert("a3", "w3", "ns3");

        saveDiagnostic("d1", "a1");
        saveDiagnostic("d2", "a2");
        saveDiagnostic("d3", "a3");

        PageResult<Diagnostic> result = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(1, 10));

        assertEquals(3, result.items().size());
        assertEquals("d3", result.items().get(0).getDiagnosticId());
        assertEquals("d2", result.items().get(1).getDiagnosticId());
        assertEquals("d1", result.items().get(2).getDiagnosticId());
    }

    @Test
    @DisplayName("Filter by workload name alone")
    void filterByWorkloadAlone() {
        saveAlert("a1", "auth-cache", "ns1");
        saveAlert("a2", "payment-service", "ns1");
        saveDiagnostic("d1", "a1");
        saveDiagnostic("d2", "a2");

        PageResult<Diagnostic> result = diagnosticRepository.search(
                new Diagnostic.Filter("auth-cache", null), PageRequest.of(1, 10));

        assertEquals(1, result.items().size());
        assertEquals("d1", result.items().get(0).getDiagnosticId());
        assertEquals(1L, result.total());
    }

    @Test
    @DisplayName("Filter by namespace alone")
    void filterByNamespaceAlone() {
        saveAlert("a1", "auth-cache", "prod");
        saveAlert("a2", "auth-cache", "staging");
        saveDiagnostic("d1", "a1");
        saveDiagnostic("d2", "a2");

        PageResult<Diagnostic> result = diagnosticRepository.search(
                new Diagnostic.Filter(null, "staging"), PageRequest.of(1, 10));

        assertEquals(1, result.items().size());
        assertEquals("d2", result.items().get(0).getDiagnosticId());
        assertEquals(1L, result.total());
    }

    @Test
    @DisplayName("Filter by workload and namespace combined")
    void filterByWorkloadAndNamespaceCombined() {
        saveAlert("a1", "auth-cache", "prod");
        saveAlert("a2", "auth-cache", "staging");
        saveAlert("a3", "payment-service", "prod");
        saveDiagnostic("d1", "a1");
        saveDiagnostic("d2", "a2");
        saveDiagnostic("d3", "a3");

        PageResult<Diagnostic> result = diagnosticRepository.search(
                new Diagnostic.Filter("auth-cache", "prod"), PageRequest.of(1, 10));

        assertEquals(1, result.items().size());
        assertEquals("d1", result.items().get(0).getDiagnosticId());
        assertEquals(1L, result.total());
    }

    @Test
    @DisplayName("Diagnostic with missing alert matches empty filter but not non-empty filter")
    void diagnosticWithMissingAlert() {
        saveDiagnostic("d-orphan", "a-missing");

        PageResult<Diagnostic> emptyFilterResult = diagnosticRepository.search(
                Diagnostic.Filter.empty(), PageRequest.of(1, 10));
        assertEquals(1, emptyFilterResult.items().size());
        assertEquals("d-orphan", emptyFilterResult.items().get(0).getDiagnosticId());

        PageResult<Diagnostic> workloadFiltered = diagnosticRepository.search(
                new Diagnostic.Filter("some-workload", null), PageRequest.of(1, 10));
        assertTrue(workloadFiltered.items().isEmpty());
        assertEquals(0L, workloadFiltered.total());

        PageResult<Diagnostic> namespaceFiltered = diagnosticRepository.search(
                new Diagnostic.Filter(null, "some-namespace"), PageRequest.of(1, 10));
        assertTrue(namespaceFiltered.items().isEmpty());
        assertEquals(0L, namespaceFiltered.total());
    }

    @Test
    @DisplayName("Paging slices correctly across pages")
    void pagingSlicesCorrectly() {
        for (int i = 1; i <= 5; i++) {
            saveAlert("a" + i, "w" + i, "ns" + i);
            saveDiagnostic("d" + i, "a" + i);
        }

        PageResult<Diagnostic> page1 = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(1, 2));
        assertEquals(2, page1.items().size());
        assertEquals("d5", page1.items().get(0).getDiagnosticId());
        assertEquals("d4", page1.items().get(1).getDiagnosticId());
        assertEquals(5L, page1.total());
        assertEquals(3, page1.totalPages());

        PageResult<Diagnostic> page2 = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(2, 2));
        assertEquals(2, page2.items().size());
        assertEquals("d3", page2.items().get(0).getDiagnosticId());
        assertEquals("d2", page2.items().get(1).getDiagnosticId());

        PageResult<Diagnostic> page3 = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(3, 2));
        assertEquals(1, page3.items().size());
        assertEquals("d1", page3.items().get(0).getDiagnosticId());
    }

    @Test
    @DisplayName("Page beyond the end returns empty items with accurate total")
    void pageBeyondEndReturnsEmptyItems() {
        saveAlert("a1", "w1", "ns1");
        saveDiagnostic("d1", "a1");

        PageResult<Diagnostic> result = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(5, 10));
        assertTrue(result.items().isEmpty());
        assertEquals(1L, result.total());
        assertEquals(1, result.totalPages());
    }

    @Test
    @DisplayName("Re-saving an existing ID keeps its original sequence position")
    void reSavingIdKeepsOriginalPosition() {
        saveAlert("a1", "w1", "ns1");
        saveAlert("a2", "w2", "ns2");

        saveDiagnostic("d1", "a1");
        saveDiagnostic("d2", "a2");

        // Update d1
        Diagnostic updatedD1 = Diagnostic.builder()
                .diagnosticId("d1")
                .alertId("a1")
                .status(DiagnosticStatus.FAILED)
                .generatedAt(Instant.now())
                .build();
        diagnosticRepository.save(updatedD1);

        PageResult<Diagnostic> result = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(1, 10));
        assertEquals(2, result.items().size());
        // d2 was created after d1, so d2 is newest and first
        assertEquals("d2", result.items().get(0).getDiagnosticId());
        assertEquals("d1", result.items().get(1).getDiagnosticId());
        assertEquals(DiagnosticStatus.FAILED, result.items().get(1).getStatus());
    }

    @Test
    @DisplayName("Concurrent saves maintain all records without loss")
    void concurrentSaves() throws Exception {
        int count = 100;
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch latch = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            final String id = "d-" + i;
            futures.add(pool.submit(() -> {
                try {
                    latch.await();
                } catch (InterruptedException ignored) {
                }
                saveAlert("a-" + id, "w-" + id, "ns");
                return saveDiagnostic(id, "a-" + id);
            }));
        }

        latch.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        PageResult<Diagnostic> result = diagnosticRepository.search(Diagnostic.Filter.empty(), PageRequest.of(1, 200));
        assertEquals(count, result.items().size());
        assertEquals(count, result.total());
    }
}
