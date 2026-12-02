package com.causa.core.domain;

import com.causa.core.domain.ClusterEnums.WorkloadType;
import com.causa.core.domain.ClusterWorkload.Container;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClusterWorkloadTest {

    private static ClusterWorkload workload(WorkloadType kind, String apiGroup, int desired, int ready, int available) {
        return new ClusterWorkload(null, "ns", "app", kind, apiGroup, "Healthy",
                desired, ready, available, null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("Should derive apiGroup from kind when null")
    void derivesApiGroupFromKind() {
        assertEquals("apps", workload(WorkloadType.DEPLOYMENT, null, 1, 1, 1).apiGroup());
        assertEquals("", workload(WorkloadType.POD, null, 1, 1, 1).apiGroup());
    }

    @Test
    @DisplayName("Should accept an explicit apiGroup that matches the kind")
    void acceptsMatchingApiGroup() {
        assertEquals("apps", workload(WorkloadType.DEPLOYMENT, "apps", 1, 1, 1).apiGroup());
        assertEquals("", workload(WorkloadType.POD, "", 1, 1, 1).apiGroup());
    }

    @Test
    @DisplayName("Should reject an explicit apiGroup that does not match the kind")
    void rejectsMismatchedApiGroup() {
        assertThrows(IllegalArgumentException.class, () -> workload(WorkloadType.DEPLOYMENT, "batch", 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> workload(WorkloadType.POD, "apps", 1, 1, 1));
    }

    @Test
    @DisplayName("Should reject negative replica counts")
    void rejectsNegativeReplicas() {
        assertThrows(IllegalArgumentException.class, () -> workload(WorkloadType.DEPLOYMENT, null, -1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> workload(WorkloadType.DEPLOYMENT, null, 0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> workload(WorkloadType.DEPLOYMENT, null, 0, 0, -1));
    }

    @Test
    @DisplayName("Should accept zero replica counts")
    void acceptsZeroReplicas() {
        assertEquals(0, workload(WorkloadType.DEPLOYMENT, null, 0, 0, 0).desiredReplicas());
    }

    @Test
    @DisplayName("Should reject a negative container restartCount and accept zero")
    void validatesRestartCount() {
        assertThrows(IllegalArgumentException.class, () -> new Container("c", "img", true, -1, null, null));
        assertEquals(0, new Container("c", "img", true, 0, null, null).restartCount());
    }

    @Test
    @DisplayName("Should still default null collections to empty")
    void defaultsNullCollections() {
        ClusterWorkload w = workload(WorkloadType.JOB, null, 0, 0, 0);
        assertEquals(Map.of(), w.labels());
        assertEquals(List.of(), w.containers());
        assertEquals(List.of(), w.podNames());
    }
}
