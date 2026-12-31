/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.daanse.cwm.model.daanse.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

/** Stand-ins in the address of a shop's database in Jena. */
class StandInsTest {

    private static final Map<String, String> VALUES = Map.of("shop.host", "db1.jena.test", "port", "5432");
    private static final Function<String, Optional<String>> LOOKUP = name -> Optional.ofNullable(VALUES.get(name));

    @Test
    void theNamesComeInOrderEachOnce() {
        assertThat(StandIns.names("jdbc:postgresql://${shop.host}:${port}/${shop.host}"))
                .as("names of a value that repeats one").containsExactly("shop.host", "port");
        assertThat(StandIns.names("jdbc:duckdb:/srv/shop.duckdb")).as("names of a value without one").isEmpty();
        assertThat(StandIns.names(null)).as("names of no value").isEmpty();
    }

    @Test
    void aValueWithoutAStandInIsTakenAsWritten() {
        assertThat(StandIns.resolve("jdbc:duckdb:/srv/shop.duckdb", LOOKUP)).as("resolved plain value")
                .isEqualTo("jdbc:duckdb:/srv/shop.duckdb");
        assertThat(StandIns.contains("jdbc:duckdb:/srv/shop.duckdb")).as("contains in a plain value").isFalse();
        assertThat(StandIns.contains("${shop.host")).as("contains in a broken one").isTrue();
    }

    @Test
    void aMalformedStandInIsFound() {
        for (String bad : List.of("${", "${}", "${1a}", "${a b}", "x${a", "${a}${", "${a}x${-b}")) {
            assertThat(StandIns.malformed(bad)).as("malformed: %s", bad).isTrue();
        }
        for (String good : List.of("${a}${b.c-d_e}", "$ {a}", "$a", "plain", "a}b", "${_x}")) {
            assertThat(StandIns.malformed(good)).as("well-formed or none: %s", good).isFalse();
        }
    }

    @Test
    void resolveFillsEachAndNamesTheFirstMissing() {
        assertThat(StandIns.resolve("jdbc:postgresql://${shop.host}:${port}/shop", LOOKUP)).as("resolved")
                .isEqualTo("jdbc:postgresql://db1.jena.test:5432/shop");
        assertThatThrownBy(() -> StandIns.resolve("${shop.host}/${missing}/${other}", LOOKUP))
                .as("the first missing is named, the later one not").isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("${missing}").hasMessageNotContaining("other");
        assertThatThrownBy(() -> StandIns.resolve("jdbc:postgresql://${shop.host:5432/shop", LOOKUP))
                .as("a malformed one").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFilledValueIsNotFilledAgain() {
        assertThat(StandIns.resolve("${a}", name -> Optional.of("${b}"))).as("filled with a stand-in")
                .isEqualTo("${b}");
        assertThat(StandIns.resolve("${a}", name -> Optional.of("x$1\\y"))).as("filled with $ and backslash")
                .isEqualTo("x$1\\y");
    }
}
