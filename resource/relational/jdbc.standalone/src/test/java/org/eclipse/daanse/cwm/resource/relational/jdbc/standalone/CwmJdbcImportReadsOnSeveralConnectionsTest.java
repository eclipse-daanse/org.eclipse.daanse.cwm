/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.daanse.cwm.resource.relational.jdbc.standalone;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.QualifiedNames;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.jdbc.datasource.testkit.api.ActiveDatabase;
import org.eclipse.daanse.jdbc.datasource.testkit.postgresql.PostgresDatabaseProvider;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

/** An import read on several connections gives the catalog of one read on one. */
class CwmJdbcImportReadsOnSeveralConnectionsTest {

    private static final List<String> SCHEMAS = List.of("NORTH", "SOUTH", "EAST", "WEST", "MIDDLE");

    private static final JdbcToCwmConfig ONE = JdbcToCwmConfig.defaults().withCatalogName("shop");

    @Test
    void severalConnectionsOfADataSourceOrAUrlGiveTheCatalogOfOne() throws SQLException {
        String url = "jdbc:h2:mem:severalConnections;DB_CLOSE_DELAY=-1";
        ClassLoader loader = getClass().getClassLoader();
        try (Connection c = Connections.connect(url, "sa", "", null, loader); Statement s = c.createStatement()) {
            for (String schema : SCHEMAS) {
                s.execute("CREATE SCHEMA " + schema);
                s.execute("CREATE TABLE " + schema + ".PRODUCT (ID BIGINT PRIMARY KEY, CODE VARCHAR(20) UNIQUE)");
                s.execute("CREATE TABLE " + schema + ".ORDERS (ID BIGINT PRIMARY KEY, PRODUCT_ID BIGINT REFERENCES "
                        + schema + ".PRODUCT (ID), QTY INT CHECK (QTY > 0))");
                s.execute("CREATE INDEX " + schema + ".IX_" + schema + "_QTY ON " + schema + ".ORDERS (QTY)");
                s.execute("CREATE VIEW " + schema + ".V_ORDERS AS SELECT ID, QTY FROM " + schema + ".ORDERS");
                s.execute("COMMENT ON TABLE " + schema + ".ORDERS IS 'What " + schema + " orders'");
            }
            try {
                Catalog one = CwmJdbcImport.load(c, ONE);
                DataSource source = Connections.dataSource(url, "sa", "", null, loader);

                assertSameCatalog(CwmJdbcImport.load(source, ONE.withParallelism(4)), one);
                assertSameCatalog(CwmJdbcImport.load(url, "sa", "", null, loader, ONE.withParallelism(3)), one);
                assertThat(Catalogs.schemas(one)).extracting(Schema::getName).containsAll(SCHEMAS);
            } finally {
                s.execute("DROP ALL OBJECTS");
            }
        }
    }

    @Test
    void withRolesAndGrantsSeveralConnectionsOfADataSourceGiveTheCatalogOfOne() throws Exception {
        ActiveDatabase database = new PostgresDatabaseProvider().activate();
        try (Connection c = database.dataSource().getConnection(); Statement s = c.createStatement()) {
            for (String schema : SCHEMAS) {
                String name = "par_" + schema.toLowerCase();
                s.execute("CREATE SCHEMA " + name);
                s.execute("CREATE TABLE " + name + ".customer (id BIGINT PRIMARY KEY, name VARCHAR(100))");
                s.execute("CREATE TABLE " + name + ".orders (id BIGINT PRIMARY KEY, customer_id BIGINT REFERENCES "
                        + name + ".customer (id))");
                s.execute("CREATE INDEX ix_" + name + " ON " + name + ".orders (customer_id)");
                s.execute("CREATE FUNCTION " + name + ".f_one() RETURNS INT LANGUAGE sql AS 'SELECT 1'");
                s.execute("COMMENT ON TABLE " + name + ".orders IS 'What " + name + " orders'");
            }
            s.execute("CREATE ROLE par_reader");
            s.execute("CREATE ROLE par_clerk LOGIN");
            s.execute("GRANT SELECT ON par_north.customer TO par_reader");
            s.execute("GRANT UPDATE (name) ON par_south.customer TO par_clerk");
            s.execute("GRANT EXECUTE ON FUNCTION par_east.f_one() TO par_reader");
            s.execute("GRANT par_reader TO par_clerk");
            try {
                JdbcToCwmConfig config = ONE.withSelection(CwmJdbcImport.selection(List.of("!is:systemSchema")));
                Catalog one = CwmJdbcImport.load(c, config);

                assertSameCatalog(CwmJdbcImport.load(database.dataSource(), config.withParallelism(4)), one);
                assertThat(Catalogs.schemas(one)).extracting(Schema::getName).contains("par_north", "par_middle");
            } finally {
                for (String schema : SCHEMAS) {
                    s.execute("DROP SCHEMA par_" + schema.toLowerCase() + " CASCADE");
                }
                s.execute("DROP ROLE par_clerk");
                s.execute("DROP ROLE par_reader");
            }
        }
    }

    @Test
    void anInMemoryDatabaseWithoutNameIsOneOfItsOwnForEachConnection() {
        assertThat(List.of("jdbc:h2:mem:", "jdbc:h2:mem:;DB_CLOSE_DELAY=-1", "jdbc:duckdb:", "jdbc:duckdb::memory:",
                "jdbc:sqlite::memory:")).allMatch(Connections::privateToEachConnection);
        assertThat(List.of("jdbc:h2:mem:shop", "jdbc:duckdb::memory:shop", "jdbc:duckdb:/data/shop.duckdb",
                "jdbc:sqlite:shop.db", "jdbc:postgresql://localhost/shop"))
                .noneMatch(Connections::privateToEachConnection);
    }

    private static void assertSameCatalog(Catalog actual, Catalog expected) {
        assertThat(paths(actual)).containsExactlyElementsOf(paths(expected));
        assertThat(EcoreUtil.equals(actual, expected)).as("the same catalog").isTrue();
    }

    /** Each element of {@code catalog} by its qualified name and class, in the order of the tree. */
    private static List<String> paths(Catalog catalog) {
        List<String> paths = new ArrayList<>();
        catalog.eAllContents().forEachRemaining(e -> {
            if (e instanceof ModelElement element) {
                paths.add(e.eClass().getName() + " " + QualifiedNames.of(element));
            }
        });
        return paths;
    }
}
