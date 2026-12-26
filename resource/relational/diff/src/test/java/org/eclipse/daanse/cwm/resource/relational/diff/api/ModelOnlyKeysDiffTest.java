/*********************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 **********************************************************************/
package org.eclipse.daanse.cwm.resource.relational.diff.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.daanse.cwm.resource.relational.diff.api.TestModels.column;
import static org.eclipse.daanse.cwm.resource.relational.diff.api.TestModels.table;

import java.util.List;

import org.eclipse.daanse.cwm.model.cwm.resource.relational.PrimaryKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ForeignKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ModelOnlyKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.PrimaryKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.UniqueConstraints;
import org.eclipse.daanse.cwm.resource.relational.ddl.internal.DdlGeneratorFactoryImpl;
import org.eclipse.daanse.cwm.resource.relational.diff.internal.MigrationEmitterImpl;
import org.eclipse.daanse.cwm.resource.relational.diff.internal.SchemaDifferImpl;
import org.eclipse.daanse.sql.dialect.db.postgresql.PostgreSqlDialect;
import org.junit.jupiter.api.Test;

/**
 * A comparison of a database with a model whose keys hold in the model only: the database has none of them, so none
 * is missing, and the plan neither adds nor creates one; a key the database has and the model marks is dropped.
 */
class ModelOnlyKeysDiffTest {

    private final MigrationEmitter emitter = new MigrationEmitterImpl(new DdlGeneratorFactoryImpl());

    /** The database as it is: {@code customer(id, email)} and {@code orders(id, customer_id)}, no key at all. */
    private static Schema database() {
        Schema sales = TestModels.sales();
        table(sales, "customer", "id", "email");
        table(sales, "orders", "id", "customer_id");
        return sales;
    }

    /** The model: the same tables with a primary key, a unique email and a foreign key, each of the model only. */
    private static Schema model(boolean modelOnly) {
        Schema sales = database();
        Table customer = table(sales, "customer");
        Table orders = table(sales, "orders");
        PrimaryKey pkCustomer = PrimaryKeys.create(customer, "pk_customer", column(customer, "id"));
        var unique = UniqueConstraints.create(customer, "uq_customer_email", column(customer, "email"));
        PrimaryKey pkOrders = PrimaryKeys.create(orders, "pk_orders", column(orders, "id"));
        var fk = ForeignKeys.create(orders, "fk_orders_customer", pkCustomer, column(orders, "customer_id"));
        if (modelOnly) {
            ModelOnlyKeys.mark(pkCustomer);
            ModelOnlyKeys.mark(unique);
            ModelOnlyKeys.mark(pkOrders);
            ModelOnlyKeys.mark(fk);
        }
        return sales;
    }

    @Test
    void theDatabaseMissesNoKeyOfTheModelOnly() {
        SchemaDiff diff = new SchemaDifferImpl().diff(database(), model(true));
        assertThat(diff.isEmpty()).as("no difference: " + diff).isTrue();
        assertThat(ChangePlanner.create().plan(diff)).isEmpty();
    }

    /** The same model unmarked: every key is missing in the database and the plan adds it. */
    @Test
    void unmarkedEveryKeyIsMissing() {
        SchemaDiff diff = new SchemaDifferImpl().diff(database(), model(false));
        assertThat(diff.isEmpty()).isFalse();
        List<String> sql = emitter.emit(ChangePlanner.create().plan(diff), new PostgreSqlDialect());
        assertThat(String.join("\n", sql)).contains("pk_customer", "uq_customer_email", "pk_orders",
                "fk_orders_customer");
    }

    /** A key the database has and the model marks as of the model only is dropped: the database has none. */
    @Test
    void aKeyTheDatabaseHasAndTheModelMarksIsDropped() {
        SchemaDiff diff = new SchemaDifferImpl().diff(model(false), model(true));
        List<String> sql = emitter.emit(ChangePlanner.create().plan(diff), new PostgreSqlDialect());
        assertThat(sql).anyMatch(s -> s.contains("DROP CONSTRAINT") && s.contains("fk_orders_customer"))
                .anyMatch(s -> s.contains("DROP CONSTRAINT") && s.contains("uq_customer_email"))
                .noneMatch(s -> s.contains("ADD CONSTRAINT"));
    }

    /** A new table whose keys hold in the model only is created without them. */
    @Test
    void anAddedTableIsCreatedWithoutItsKeysOfTheModelOnly() {
        Schema before = TestModels.sales();
        table(before, "customer", "id", "email");
        PrimaryKeys.create(table(before, "customer"), "pk_customer", column(table(before, "customer"), "id"));
        Schema after = TestModels.sales();
        Table customerAfter = table(after, "customer", "id", "email");
        PrimaryKey pkAfter = PrimaryKeys.create(customerAfter, "pk_customer", column(customerAfter, "id"));
        Table orders = table(after, "orders", "id", "customer_id");
        ModelOnlyKeys.mark(PrimaryKeys.create(orders, "pk_orders", column(orders, "id")));
        ForeignKeys.create(orders, "fk_orders_customer", ModelOnlyKeys.mark(pkAfter), column(orders, "customer_id"));

        List<String> sql = emitter.emit(ChangePlanner.create().plan(new SchemaDifferImpl().diff(before, after)),
                new PostgreSqlDialect());
        assertThat(sql).anyMatch(s -> s.startsWith("CREATE TABLE") && s.contains("\"orders\""));
        assertThat(String.join("\n", sql)).doesNotContain("pk_orders", "fk_orders_customer", "ADD CONSTRAINT");
    }
}
