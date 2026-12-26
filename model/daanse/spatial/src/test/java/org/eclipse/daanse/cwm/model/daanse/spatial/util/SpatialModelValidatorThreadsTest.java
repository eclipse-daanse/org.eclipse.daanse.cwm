/*********************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 **********************************************************************/
package org.eclipse.daanse.cwm.model.daanse.spatial.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.eclipse.daanse.cwm.model.daanse.spatial.AxisOrder;
import org.eclipse.daanse.cwm.model.daanse.spatial.ReferenceSystemAuthority;
import org.eclipse.daanse.cwm.model.daanse.spatial.ReferenceSystemKind;
import org.eclipse.daanse.cwm.model.daanse.validation.Finding;
import org.junit.jupiter.api.Test;

/**
 * The invariants of the metamodel, checked from several threads at once on models of their own: the OCL delegate the
 * package shares answers each thread as it answers one alone.
 */
class SpatialModelValidatorThreadsTest {

    private static final int THREADS = 8;
    private static final int MODELS = 400;

    /** A land with two relations, a code missing (SP34) and one that is no EPSG number (SP35). */
    private static Land land() {
        Land land = new Land();
        land.communesInCounties();
        land.lakesInCountries();
        land.laea.setCode(" ");
        SpatialElements.referenceSystem(land.geodata, "named", ReferenceSystemAuthority.EPSG, "UTM32",
                ReferenceSystemKind.PROJECTED, AxisOrder.EAST_NORTH);
        return land;
    }

    private static List<String> lines(Land land) {
        return SpatialModelValidator.check(land.model).stream().map(Finding::line).toList();
    }

    @Test
    void manyThreadsFindWhatOneFinds() throws Exception {
        List<String> alone = lines(land());
        assertThat(alone).as("the findings of one land").anyMatch(l -> l.contains("SP34"))
                .anyMatch(l -> l.contains("SP35"));

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<List<String>>> results = new ArrayList<>();
            for (int i = 0; i < MODELS; i++) {
                Land land = land();
                results.add(pool.submit(() -> {
                    start.await();
                    return lines(land);
                }));
            }
            start.countDown();
            for (Future<List<String>> result : results) {
                assertThat(result.get(2, TimeUnit.MINUTES)).as("a land checked beside others").isEqualTo(alone);
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(1, TimeUnit.MINUTES)).as("the threads end").isTrue();
        }
    }
}
