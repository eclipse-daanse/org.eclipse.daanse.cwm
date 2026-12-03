/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Stefan Bischof (bipolis.org) - initial
 */
package org.eclipse.daanse.cwm.resource.relational.ddl.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.ConditionTimingType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.EventManipulationType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Triggers;
import org.eclipse.daanse.cwm.resource.relational.ddl.api.DdlStatement;
import org.eclipse.daanse.cwm.resource.relational.ddl.internal.support.SqlGenFixture;
import org.eclipse.daanse.sql.dialect.db.oracle.OracleDialect;
import org.junit.jupiter.api.Test;

/**
 * A compound trigger is written for Oracle as one, for all its events, with its body: not as a trigger of the
 * timing CWM requires of it, and not calling a procedure of its own as Oracle's other triggers do.
 */
class CompoundTriggerTest {

    private static final String BODY = """
            COMPOUND TRIGGER
                BEFORE STATEMENT IS BEGIN NULL; END BEFORE STATEMENT;
                AFTER EACH ROW IS BEGIN NULL; END AFTER EACH ROW;
            END TRG_ORDERS;""";

    private final OracleDialect oracle = new OracleDialect();

    @Test
    void writtenForAllItsEventsWithItsBody() {
        SqlGenFixture f = SqlGenFixture.build("SALES", oracle);
        Trigger trigger = f.attachTrigger(f.orders, "TRG_ORDERS", BODY, ConditionTimingType.AFTER,
                EventManipulationType.INSERT);
        Triggers.markCompound(trigger, List.of(EventManipulationType.INSERT, EventManipulationType.UPDATE));
        f.schema.getOwnedElement().add(trigger);
        DdlGeneratorImpl ddl = new DdlGeneratorImpl(oracle);

        assertThat(ddl.createElement(trigger)).extracting(DdlStatement::sql).containsExactly(
                "CREATE TRIGGER \"TRG_ORDERS\" FOR INSERT OR UPDATE ON \"SALES\".\"ORDERS\" " + BODY);
        assertThat(ddl.dropElement(trigger)).extracting(DdlStatement::sql).as("no procedure to drop")
                .containsExactly("DROP TRIGGER IF EXISTS \"TRG_ORDERS\"");
        assertThat(ddl.create(List.of(f.schema))).extracting(DdlStatement::sql)
                .filteredOn(sql -> sql.contains("TRG_ORDERS")).hasSize(1);
    }

    @Test
    void theTimingCwmRequiresIsNotWritten() {
        SqlGenFixture f = SqlGenFixture.build("SALES", oracle);
        Trigger trigger = f.attachTrigger(f.orders, "TRG_ORDERS", BODY, ConditionTimingType.BEFORE,
                EventManipulationType.DELETE);
        Triggers.markCompound(trigger, List.of(EventManipulationType.DELETE));
        f.schema.getOwnedElement().add(trigger);

        assertThat(new DdlGeneratorImpl(oracle).createElement(trigger)).extracting(DdlStatement::sql)
                .singleElement().asString().startsWith("CREATE TRIGGER \"TRG_ORDERS\" FOR DELETE ON ")
                .doesNotContain("BEFORE DELETE").doesNotContain("FOR EACH ROW");
    }
}
