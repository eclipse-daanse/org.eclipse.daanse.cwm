/*********************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 **********************************************************************/
package org.eclipse.daanse.cwm.resource.relational.ddl.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.ForeignKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.PrimaryKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.UniqueConstraint;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Columns;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ForeignKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ModelOnlyKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.PrimaryKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.SQLSimpleTypes;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Tables;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.UniqueConstraints;
import org.eclipse.daanse.sql.dialect.db.duckdb.DuckDbDialect;
import org.eclipse.daanse.sql.dialect.db.postgresql.PostgreSqlDialect;
import org.junit.jupiter.api.Test;

/**
 * Keys of the model only are written nowhere: the orders hold an order in several rows on purpose, so their primary
 * key holds in the model only, and so do the foreign key to the customers and the uniqueness of an email; the order
 * lines reference the orders' key, which the database does not have. The customers' own key is written.
 */
class ModelOnlyKeysDdlTest {

    private final Catalog shop = Catalogs.create("SHOP");
    private final Schema sales = Schemas.create(shop, "SALES");
    private final Table customer = Tables.create(sales, "CUSTOMER");
    private final Column customerId = Columns.create(customer, "ID", SQLSimpleTypes.ownedIn(shop, "BIGINT"));
    private final Column email = Columns.create(customer, "EMAIL", SQLSimpleTypes.ownedIn(shop, "VARCHAR"));
    private final PrimaryKey pkCustomer = PrimaryKeys.create(customer, "PK_CUSTOMER", customerId);
    private final UniqueConstraint ucEmail = ModelOnlyKeys.mark(UniqueConstraints.create(customer, "UC_EMAIL",
            email));
    private final Table orders = Tables.create(sales, "ORDERS");
    private final Column orderId = Columns.create(orders, "ID", SQLSimpleTypes.ownedIn(shop, "BIGINT"));
    private final Column orderCustomer = Columns.create(orders, "CUSTOMER_ID", SQLSimpleTypes.ownedIn(shop,
            "BIGINT"));
    private final PrimaryKey pkOrders = ModelOnlyKeys.mark(PrimaryKeys.create(orders, "PK_ORDERS", orderId));
    private final ForeignKey fkCustomer = ModelOnlyKeys.mark(ForeignKeys.create(orders, "FK_ORDERS_CUSTOMER",
            pkCustomer, orderCustomer));
    private final Table line = Tables.create(sales, "ORDER_LINE");
    private final Column lineOrder = Columns.create(line, "ORDER_ID", SQLSimpleTypes.ownedIn(shop, "BIGINT"));
    private final ForeignKey fkLineOrder = ForeignKeys.create(line, "FK_LINE_ORDER", pkOrders, lineOrder);

    /** On DuckDB, which declares every constraint in {@code CREATE TABLE}: the rows break the keys of the model. */
    @Test
    void theDatabaseGetsNoKeyOfTheModelOnly() throws SQLException {
        List<String> create = new DdlGeneratorImpl(new DuckDbDialect()).createSchema(sales);
        assertThat(String.join("\n", create)).contains("PK_CUSTOMER").doesNotContain("PK_ORDERS", "UC_EMAIL",
                "FK_ORDERS_CUSTOMER", "FK_LINE_ORDER");
        try (Connection c = DriverManager.getConnection("jdbc:duckdb:"); Statement st = c.createStatement()) {
            for (String sql : create) {
                st.execute(sql);
            }
            st.execute("INSERT INTO \"SALES\".\"CUSTOMER\" VALUES (1, 'a@x'), (2, 'a@x')");
            st.execute("INSERT INTO \"SALES\".\"ORDERS\" VALUES (10, 1), (10, 2), (11, 9)");
            st.execute("INSERT INTO \"SALES\".\"ORDER_LINE\" VALUES (12)");
            assertThrows(SQLException.class, () -> st.execute("INSERT INTO \"SALES\".\"CUSTOMER\" VALUES (1, 'b')"),
                    "the customers' own key holds in the database");
        }
    }

    /** On PostgreSQL, which adds constraints after the tables: neither added nor dropped. */
    @Test
    void noStatementAddsOrDropsAKeyOfTheModelOnly() {
        DdlGeneratorImpl generator = new DdlGeneratorImpl(new PostgreSqlDialect());
        String create = String.join("\n", generator.createSchema(sales));
        String drop = String.join("\n", generator.dropSchema(sales));
        assertThat(create).contains("PK_CUSTOMER").doesNotContain("PK_ORDERS", "UC_EMAIL", "FK_ORDERS_CUSTOMER",
                "FK_LINE_ORDER");
        assertThat(drop).doesNotContain("PK_ORDERS", "UC_EMAIL", "FK_ORDERS_CUSTOMER", "FK_LINE_ORDER");
        assertThat(generator.createElement(fkCustomer)).as("the key alone").isEmpty();
        assertThat(generator.createElement(ucEmail)).isEmpty();
        assertThat(generator.createElement(fkLineOrder)).as("a reference to a key of the model only").isEmpty();
    }

    /** Unmarked, the same model writes every key: the mark alone leaves them out. */
    @Test
    void unmarkedTheKeysAreWritten() {
        for (var key : List.of(ucEmail, pkOrders, fkCustomer)) {
            key.getTaggedValue().clear();
        }
        String create = String.join("\n", new DdlGeneratorImpl(new PostgreSqlDialect()).createSchema(sales));
        assertThat(create).contains("PK_CUSTOMER", "PK_ORDERS", "UC_EMAIL", "FK_ORDERS_CUSTOMER", "FK_LINE_ORDER");
    }
}
