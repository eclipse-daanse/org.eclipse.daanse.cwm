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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.QualifiedNames;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.UnmatchedRulesException;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalNames;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.CatalogSelection;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.internal.CwmLoaderImpl;
import org.eclipse.daanse.cwm.resource.relational.load.privilege.internal.PrivilegeLoaderImpl;
import org.eclipse.daanse.jdbc.datasource.testkit.api.ActiveDatabase;
import org.eclipse.daanse.jdbc.datasource.testkit.postgresql.PostgresDatabaseProvider;
import org.eclipse.daanse.sql.jdbc.api.MetadataProvider;
import org.eclipse.daanse.sql.jdbc.api.meta.MetaInfo;
import org.eclipse.daanse.sql.jdbc.impl.DatabaseServiceImpl;
import org.eclipse.daanse.sql.jdbc.metadata.MetadataProviders;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * An import reads only the schemas its selection may keep something of, and gives the catalog that
 * reading everything and cutting it afterwards gives: for each selection, the catalog of the import
 * is the one the loader makes of a snapshot of the whole database. The database holds two schemas
 * alike, {@code SHOP} and {@code SECRET}, and H2's own {@code INFORMATION_SCHEMA}.
 */
class CwmJdbcImportReadsWhatTheSelectionKeepsTest {

    private static final String URL = "jdbc:h2:mem:selectionKeeps;DB_CLOSE_DELAY=-1";

    private static Connection connection;

    @BeforeAll
    static void setUp() throws Exception {
        connection = Connections.connect(URL, "sa", "", null, CwmJdbcImportReadsWhatTheSelectionKeepsTest.class
                .getClassLoader());
        try (Statement s = connection.createStatement()) {
            for (String schema : List.of("SHOP", "SECRET")) {
                s.execute("CREATE SCHEMA " + schema);
                s.execute("CREATE TABLE " + schema + ".PRODUCT (ID BIGINT PRIMARY KEY, CODE VARCHAR(20) UNIQUE)");
                s.execute("CREATE TABLE " + schema + ".ORDERS (ID BIGINT PRIMARY KEY, PRODUCT_ID BIGINT REFERENCES "
                        + schema + ".PRODUCT (ID), QTY INT CHECK (QTY > 0))");
                s.execute("CREATE TABLE " + schema + ".TMP_IMPORT (LINE VARCHAR(200))");
                s.execute("CREATE INDEX " + schema + ".IX_" + schema + "_QTY ON " + schema + ".ORDERS (QTY)");
                s.execute("CREATE VIEW " + schema + ".V_ORDERS AS SELECT ID, QTY FROM " + schema + ".ORDERS");
                s.execute("CREATE ALIAS " + schema + ".F_NOW FOR 'java.lang.System.currentTimeMillis'");
                s.execute("COMMENT ON TABLE " + schema + ".ORDERS IS 'What is ordered'");
            }
        }
    }

    @AfterAll
    static void tearDown() throws Exception {
        try (Statement s = connection.createStatement()) {
            s.execute("DROP ALL OBJECTS");
        }
        connection.close();
    }

    @TestFactory
    Stream<DynamicTest> theCatalogIsTheOneOfAReadingOfEverything() {
        return Stream.of(rules(), rules("!schema:SECRET"), rules("schema:SHOP"), rules("schema:SHOP", "party:*"),
                rules("table:ORDERS"), rules("!is:systemSchema"), rules("is:systemSchema"), rules("!name:SECRET"),
                rules("!path:shop.SECRET"), rules("schema:shop.SHOP"), rules("schema:other.SHOP"),
                rules("schema:SHOP", "schema:shop"), rules("table:NOPE"), rules("kind:Table", "!table:TMP_*"),
                rules("schema:SH*", "!is:privilege", "!is:comment"), rules("name:*", "!schema:SECRET"))
                .map(rules -> DynamicTest.dynamicTest(rules.isEmpty() ? "no rules" : String.join(" ", rules),
                        () -> assertSameCatalog(config(CwmJdbcImport.selection(rules)))));
    }

    @Test
    void aSelectionBuiltWithMethodsReadsAsItsTextsDo() throws SQLException {
        Selection built = CatalogSelection.builder().withoutSchema("SECRET").withoutSystemSchemas().build();
        Recorder recorder = new Recorder();

        Catalog catalog = CwmJdbcImport.load(recorder.connection(connection), config(built));

        assertThat(schemaNames(catalog)).containsExactlyInAnyOrder("SHOP", "PUBLIC");
        assertThat(recorder.values()).isNotEmpty().noneMatch(v -> v.equalsIgnoreCase("SECRET"))
                .noneMatch(v -> v.equalsIgnoreCase("INFORMATION_SCHEMA"));
        assertSameCatalog(config(built));
    }

    @Test
    void aSchemaAnExcludeRuleMatchesIsNotRead() throws SQLException {
        Recorder recorder = new Recorder();

        Catalog catalog = CwmJdbcImport.load(recorder.connection(connection), config(rulesOf("!schema:SECRET")));

        assertThat(schemaNames(catalog)).contains("SHOP").doesNotContain("SECRET");
        assertThat(recorder.values()).isNotEmpty().contains("SHOP").noneMatch(v -> v.equalsIgnoreCase("SECRET"));
    }

    @Test
    void aSchemaNoIncludeRuleNamesIsNotReadWhereAllAreBoundToSchemas() throws SQLException {
        Recorder recorder = new Recorder();

        CwmJdbcImport.load(recorder.connection(connection), config(rulesOf("schema:SHOP")));

        assertThat(recorder.values()).isNotEmpty().contains("SHOP").noneMatch(v -> v.equalsIgnoreCase("SECRET"))
                .noneMatch(v -> v.equalsIgnoreCase("INFORMATION_SCHEMA"));
    }

    @Test
    void anIncludeRuleNotBoundToASchemaReadsThemAll() throws SQLException {
        Recorder recorder = new Recorder();

        CwmJdbcImport.load(recorder.connection(connection), config(rulesOf("table:ORDERS")));

        assertThat(recorder.values()).contains("SHOP", "SECRET");
    }

    @Test
    void theSchemasOfTheDatabaseAreMarkedAndLeftOutUnread() throws SQLException {
        Recorder recorder = new Recorder();

        Catalog all = CwmJdbcImport.load(connection, config(Selection.all()));
        Catalog own = CwmJdbcImport.load(recorder.connection(connection), config(rulesOf("!is:systemSchema")));

        Schema information = Catalogs.schemas(all).stream().filter(s -> s.getName().equals("INFORMATION_SCHEMA"))
                .findFirst().orElseThrow();
        assertThat(TaggedValues.value(information, RelationalNames.SYSTEM_SCHEMA_TAG)).contains("true");
        assertThat(Catalogs.schemas(all)).filteredOn(s -> !s.getName().equals("INFORMATION_SCHEMA"))
                .allSatisfy(s -> assertThat(TaggedValues.find(s, RelationalNames.SYSTEM_SCHEMA_TAG)).isEmpty());
        assertThat(schemaNames(own)).containsExactlyInAnyOrder("SHOP", "SECRET", "PUBLIC");
        assertThat(recorder.values()).noneMatch(v -> v.equalsIgnoreCase("INFORMATION_SCHEMA"));
    }

    @Test
    void anIncludeRuleThatMatchesNothingStillFails() {
        assertThatThrownBy(() -> CwmJdbcImport.load(connection, config(rulesOf("schema:SHOP", "schema:NOPE"))))
                .isInstanceOfSatisfying(UnmatchedRulesException.class,
                        e -> assertThat(e.getMessage()).isEqualTo("This rule matches nothing in shop: schema:NOPE"));
    }

    /**
     * On PostgreSQL, with roles, users and grants: on tables of a schema left out too, which no party
     * needs to come in. The catalog of the import is the one of a reading of everything, and no
     * statement names the schema left out.
     */
    @Test
    void withRolesAndGrantsTheCatalogIsTheOneOfAReadingOfEverything() throws Exception {
        ActiveDatabase database = new PostgresDatabaseProvider().activate();
        try (Connection c = database.dataSource().getConnection(); Statement s = c.createStatement()) {
            for (String schema : List.of("keep_shop", "keep_secret")) {
                s.execute("CREATE SCHEMA " + schema);
                s.execute("CREATE TABLE " + schema + ".customer (id BIGINT PRIMARY KEY, name VARCHAR(100))");
                s.execute("CREATE FUNCTION " + schema + ".f_one() RETURNS INT LANGUAGE sql AS 'SELECT 1'");
            }
            s.execute("CREATE ROLE keep_reader");
            s.execute("CREATE ROLE keep_secret_reader");
            s.execute("CREATE ROLE keep_clerk LOGIN");
            s.execute("GRANT SELECT ON keep_shop.customer TO keep_reader");
            s.execute("GRANT UPDATE (name) ON keep_shop.customer TO keep_clerk");
            s.execute("GRANT SELECT ON keep_secret.customer TO keep_secret_reader");
            s.execute("GRANT EXECUTE ON FUNCTION keep_secret.f_one() TO keep_secret_reader");
            s.execute("GRANT keep_reader TO keep_clerk");
            try {
                for (List<String> rules : List.of(rules("!schema:keep_secret"),
                        rules("schema:keep_shop", "party:keep_*"), rules("schema:keep_shop", "is:role"),
                        rules("!is:systemSchema", "!schema:keep_secret"), rules("schema:keep_shop", "party:*"))) {
                    assertSameCatalog(c, config(CwmJdbcImport.selection(rules)));
                }
                Recorder recorder = new Recorder();
                Catalog catalog = CwmJdbcImport.load(recorder.connection(c),
                        config(rulesOf("schema:keep_shop", "party:keep_*")));

                assertThat(recorder.values()).contains("keep_shop").noneMatch(v -> v.equalsIgnoreCase("keep_secret"))
                        .noneMatch(v -> v.equals("pg_catalog") || v.equals("information_schema"));
                assertThat(catalog.getOwnedElement()).filteredOn(ResponsibleParty.class::isInstance)
                        .extracting(ModelElement::getName).contains("keep_reader", "keep_clerk", "keep_secret_reader");
            } finally {
                s.execute("DROP SCHEMA keep_shop CASCADE");
                s.execute("DROP SCHEMA keep_secret CASCADE");
                s.execute("DROP ROLE keep_clerk");
                s.execute("DROP ROLE keep_reader");
                s.execute("DROP ROLE keep_secret_reader");
            }
        }
    }

    private static void assertSameCatalog(JdbcToCwmConfig config) throws SQLException {
        assertSameCatalog(connection, config);
    }

    /**
     * The import with {@code config} gives the catalog the loader makes of a snapshot of everything,
     * or fails as that does.
     */
    private static void assertSameCatalog(Connection c, JdbcToCwmConfig config) throws SQLException {
        Catalog expected;
        try {
            expected = everythingThenCut(c, config);
        } catch (UnmatchedRulesException e) {
            assertThatThrownBy(() -> CwmJdbcImport.load(c, config)).isInstanceOf(UnmatchedRulesException.class)
                    .hasMessage(e.getMessage());
            return;
        }
        Catalog actual = CwmJdbcImport.load(c, config);
        assertThat(paths(actual)).containsExactlyElementsOf(paths(expected));
        assertThat(EcoreUtil.equals(actual, expected)).as("the same catalog").isTrue();
    }

    /** The catalog the loader makes of a snapshot of the whole database, cut to the selection. */
    private static Catalog everythingThenCut(Connection c, JdbcToCwmConfig config) throws SQLException {
        MetadataProvider provider = MetadataProviders.forConnection(c, config.scope()).orElseThrow();
        MetaInfo everything = new DatabaseServiceImpl().createMetaInfo(c, provider, config.strictScope());
        return new CwmLoaderImpl(List.of(new PrivilegeLoaderImpl())).load(everything, config);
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

    private static List<String> schemaNames(Catalog catalog) {
        return Catalogs.schemas(catalog).stream().map(Schema::getName).toList();
    }

    private static List<String> rules(String... rules) {
        return List.of(rules);
    }

    private static Selection rulesOf(String... rules) {
        return CwmJdbcImport.selection(List.of(rules));
    }

    private static JdbcToCwmConfig config(Selection selection) {
        return JdbcToCwmConfig.defaults().withCatalogName("shop").withSelection(selection);
    }

    /**
     * A connection that writes down what names a schema: the catalog and schema of each call of the
     * JDBC metadata, and each text bound to a statement's parameter.
     */
    private static final class Recorder {

        private final List<String> values = Collections.synchronizedList(new ArrayList<>());

        List<String> values() {
            return List.copyOf(values);
        }

        Connection connection(Connection target) {
            return proxy(Connection.class, target, (method, args, result) -> {
                if (result instanceof DatabaseMetaData metaData) {
                    return proxy(DatabaseMetaData.class, metaData, (m, a, r) -> {
                        if (m.getName().startsWith("get") && a != null && a.length >= 2) {
                            note(a[0]);
                            note(a[1]);
                        }
                        return r;
                    });
                }
                if (result instanceof PreparedStatement statement) {
                    return proxy(PreparedStatement.class, statement, (m, a, r) -> {
                        if (m.getName().startsWith("set") && a != null && a.length == 2) {
                            note(a[1]);
                        }
                        return r;
                    });
                }
                return result;
            });
        }

        /** H2 and PostgreSQL escape a {@code _} of a name pattern with a backslash; the name is noted without. */
        private void note(Object value) {
            if (value instanceof String text) {
                values.add(text.replace("\\", ""));
            }
        }

        @FunctionalInterface
        private interface After {
            Object apply(Method method, Object[] args, Object result) throws Throwable;
        }

        private static <T> T proxy(Class<T> type, T target, After after) {
            return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
                    (p, method, args) -> {
                        Object result;
                        try {
                            result = method.invoke(target, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                        return after.apply(method, args, result);
                    }));
        }
    }
}
