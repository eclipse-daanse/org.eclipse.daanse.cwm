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
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import org.eclipse.daanse.cwm.emf.standalone.impl.CwmPackages;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.ElementRule;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.UnmatchedRulesException;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.SQLSimpleType;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.PrivilegeStereotypes;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ColumnSets;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalNames;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.jdbc.datasource.testkit.api.ActiveDatabase;
import org.eclipse.daanse.jdbc.datasource.testkit.postgresql.PostgresDatabaseProvider;
import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.eclipse.daanse.sql.jdbc.api.MetadataScopeException;
import org.eclipse.emf.ecore.xmi.XMIResource;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** Connect by URL with the driver of a given class loader, load, select by rules. */
class CwmJdbcImportTest {

    private static final String URL = "jdbc:h2:mem:standalone;DB_CLOSE_DELAY=-1";

    @Test
    void connectsByUrlAndLoadsWhatTheRulesSelect() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        try (Connection c = Connections.connect(URL, "sa", "", null, loader); Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.CUSTOMER (ID BIGINT PRIMARY KEY, NAME VARCHAR(100) NOT NULL)");
            s.execute("CREATE TABLE SHOP.ORDERS (ID BIGINT PRIMARY KEY, CUSTOMER_ID BIGINT)");
            s.execute("CREATE TABLE SHOP.TMP_IMPORT (LINE VARCHAR(200))");

            Catalog catalog = CwmJdbcImport.load(c, config("schema:SHOP", "!table:TMP_*"));

            assertThat(catalog.getName()).isEqualTo("shop");
            List<Schema> schemas = Catalogs.schemas(catalog);
            assertThat(schemas).extracting(Schema::getName).containsExactly("SHOP");
            List<Table> tables = Schemas.tables(schemas.get(0));
            assertThat(tables).extracting(Table::getName).containsExactlyInAnyOrder("CUSTOMER", "ORDERS");
            Table customer = tables.stream().filter(t -> t.getName().equals("CUSTOMER")).findFirst().orElseThrow();
            assertThat(ColumnSets.columns(customer)).extracting(col -> col.getName()).containsExactly("ID", "NAME");
            Table orders = tables.stream().filter(t -> t.getName().equals("ORDERS")).findFirst().orElseThrow();
            var customerId = ColumnSets.findColumn(customer, "ID").orElseThrow().getType();
            assertThat(customerId.eContainer()).as("the SQL types are owned by the catalog").isSameAs(catalog);
            assertThat(ColumnSets.findColumn(orders, "ID").orElseThrow().getType()).as("one per distinct type")
                    .isSameAs(customerId);
        }
    }

    /**
     * A type is one per name, whatever sizes its columns have; the size is the column's. So a type's
     * id names it, and it stays the same when a column of another size comes along.
     */
    @Test
    void aTypeIsOneForAllItsSizesAndItsIdStays(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:mem:types;DB_CLOSE_DELAY=-1";
        JdbcToCwmConfig config = config("schema:SHOP");
        try (Connection c = Connections.connect(url, "sa", "", null, getClass().getClassLoader());
                Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.PRODUCT (CODE VARCHAR(20), NAME VARCHAR(100), PRICE DECIMAL(10,2))");

            Catalog first = CwmJdbcImport.load(c, config);
            Table product = Schemas.tables(Catalogs.schemas(first).get(0)).get(0);
            var code = ColumnSets.findColumn(product, "CODE").orElseThrow();
            var name = ColumnSets.findColumn(product, "NAME").orElseThrow();
            var price = ColumnSets.findColumn(product, "PRICE").orElseThrow();
            assertThat(code.getType()).isSameAs(name.getType());
            assertThat(List.of(code.getLength(), name.getLength())).containsExactly(20L, 100L);
            assertThat(List.of(price.getPrecision(), price.getScale())).containsExactly(10L, 2L);
            var firstIds = typeIds(dir.resolve("first.xmi"), first);
            assertThat(firstIds).allSatisfy(id -> assertThat(id).doesNotMatch(".*_\\d+"));

            s.execute("CREATE TABLE SHOP.A_LABEL (TEXT VARCHAR(7), WEIGHT DECIMAL(5,0))");
            var secondIds = typeIds(dir.resolve("second.xmi"), CwmJdbcImport.load(c, config));
            assertThat(secondIds).isEqualTo(firstIds);
        }
    }

    /** The ids the catalog's SQL types are written with. */
    private static List<String> typeIds(Path file, Catalog catalog) {
        var resource = (XMIResource) CwmPackages.save(file, List.of(catalog));
        Catalog written = (Catalog) resource.getContents().get(0);
        return written.getOwnedElement().stream()
                .filter(SQLSimpleType.class::isInstance)
                .map(resource::getID).sorted().toList();
    }

    @Test
    void loadsByUrlOrDataSourceAndNamesTheFileAfterTheCatalog(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:mem:byurl;DB_CLOSE_DELAY=-1";
        try (Connection c = Connections.connect(url, "sa", "", null, getClass().getClassLoader());
                Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA STOCK");
            s.execute("CREATE TABLE STOCK.ITEM (ID BIGINT PRIMARY KEY)");
        }

        JdbcToCwmConfig depot = config("schema:STOCK").withCatalogName("depot");
        Catalog catalog = CwmJdbcImport.load(url, "sa", "", null, getClass().getClassLoader(), depot);
        Path file = dir.resolve(CwmJdbcImport.fileName(catalog));
        CwmPackages.save(file, List.of(catalog));

        assertThat(file.getFileName()).hasToString("depot.xmi");
        assertThat(Files.readString(file)).contains("xmi:id=\"Table_depot.STOCK.ITEM\"");
        catalog.setName(" ");
        assertThat(CwmJdbcImport.fileName(catalog)).isEqualTo("catalog.xmi");

        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(url);
        dataSource.setUser("sa");
        dataSource.setPassword("");
        Catalog fromDataSource = CwmJdbcImport.load(dataSource, depot);
        assertThat(Schemas.tables(Catalogs.schemas(fromDataSource).get(0))).extracting(Table::getName)
                .containsExactly("ITEM");
    }

    /**
     * PostgreSQL in a container: its metadata report privileges, H2's do not. A rule on a schema
     * does not reach the parties; one on roles does, and brings their privileges on what is read.
     */
    @Test
    void theRolesAndTheirPrivilegesAreReadAsTheRulesSay() throws Exception {
        ActiveDatabase database = new PostgresDatabaseProvider().activate();
        try (Connection c = database.dataSource().getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA granted");
            s.execute("CREATE TABLE granted.customer (id BIGINT PRIMARY KEY, name VARCHAR(100))");
            s.execute("CREATE TABLE granted.secret (id BIGINT PRIMARY KEY)");
            s.execute("CREATE ROLE granted_reader");
            s.execute("GRANT SELECT ON granted.customer TO granted_reader");
            s.execute("GRANT SELECT ON granted.secret TO granted_reader");

            // the connection's current schema stays public: the privileges of every loaded schema are read
            Catalog schemaOnly = CwmJdbcImport.load(c, config("schema:granted"));
            Catalog withRoles = CwmJdbcImport.load(c, config("schema:granted", "is:role", "!table:secret"));
            Catalog withoutPrivileges = CwmJdbcImport.load(c, config("schema:granted", "is:role", "!is:privilege"));

            assertThat(schemaOnly.getOwnedElement()).noneMatch(ResponsibleParty.class::isInstance);
            ResponsibleParty reader = party(withRoles, "granted_reader");
            assertThat(PrivilegeStereotypes.isDatabaseRole(reader)).isTrue();
            assertThat(reader.getOwnedElement()).as("the privilege on the table left out goes with it")
                    .singleElement().isInstanceOfSatisfying(TablePrivilege.class,
                            p -> assertThat(p.getTable().getName()).isEqualTo("customer"));
            assertThat(withRoles.getOwnedElement()).filteredOn(ResponsibleParty.class::isInstance)
                    .allSatisfy(p -> assertThat(PrivilegeStereotypes.isDatabaseRole((ResponsibleParty) p)).isTrue());
            assertThat(party(withoutPrivileges, "granted_reader").getOwnedElement()).isEmpty();
        }
    }

    @Test
    void anIncludeRuleThatMatchesNothingIsAnError_notAnEmptyCatalog() throws Exception {
        String url = "jdbc:h2:mem:mistyped;DB_CLOSE_DELAY=-1";
        try (Connection c = Connections.connect(url, "sa", "", null, getClass().getClassLoader());
                Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.ITEM (ID BIGINT PRIMARY KEY)");

            assertThatThrownBy(() -> CwmJdbcImport.load(c, config("schema:SHOP", "schema:shop", "!table:TMP_*")))
                    .isInstanceOfSatisfying(UnmatchedRulesException.class, e -> assertThat(e.rules())
                            .extracting(ElementRule::describe).containsExactly("schema:shop"))
                    .hasMessage("This rule matches nothing in shop: schema:shop");
        }
    }

    /**
     * H2 reads its catalog one way only, and every connection may read in the scope it asks for: the
     * catalog names the scope asked for, strict or not.
     */
    @Test
    void theCatalogIsReadInTheScopeOfTheConfigurationAndSaysSo() throws Exception {
        String url = "jdbc:h2:mem:scope;DB_CLOSE_DELAY=-1";
        try (Connection c = Connections.connect(url, "sa", "", null, getClass().getClassLoader());
                Statement s = c.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.ITEM (ID BIGINT PRIMARY KEY)");

            Catalog whole = CwmJdbcImport.load(c, config("schema:SHOP").withStrictScope(true));
            Catalog mine = CwmJdbcImport.load(c, config("schema:SHOP").withScope(MetadataScope.USER));

            assertThat(TaggedValues.value(whole, RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_DATABASE);
            assertThat(TaggedValues.value(mine, RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_USER);
            assertThat(TaggedValues.find(mine, RelationalNames.REQUESTED_SCOPE_TAG)).isEmpty();
            assertThat(Schemas.tables(Catalogs.schemas(mine).get(0))).extracting(Table::getName)
                    .containsExactly("ITEM");
        }
    }

    /**
     * Oracle's module is not on this test class path, so a strict read in {@code DATABASE} fails
     * before reading anything, naming the module. The connection answers only its product name and
     * URL.
     */
    @Test
    void aStrictReadWithoutTheModuleOfTheDatabaseFailsNamingIt() throws SQLException {
        Connection oracle = connection("Oracle", "jdbc:oracle:thin:@//db:1521/FREEPDB1");

        assertThatThrownBy(() -> CwmJdbcImport.load(oracle, config().withStrictScope(true)))
                .isInstanceOf(MetadataScopeException.class)
                .hasMessageContaining("may not read the metadata in scope DATABASE, only in scope USER")
                .hasMessageEndingWith("needs the metadata provider of org.eclipse.daanse.sql.dialect.db.oracle"
                        + " on the class path");
        assertThat(CwmJdbcImport.providerModule(oracle.getMetaData()))
                .contains("org.eclipse.daanse.sql.dialect.db.oracle");
    }

    /**
     * Without the module of its database, here Oracle's, the JDBC metadata are read alone, as the
     * connected user sees them: the catalog says {@code USER}, asked for {@code DATABASE}, and the
     * log names the module. H2 stands in for Oracle.
     */
    @Test
    void withoutTheModuleOfTheDatabaseTheCatalogIsOneOfWhatTheUserSees() throws Throwable {
        String url = "jdbc:h2:mem:oracle;DB_CLOSE_DELAY=-1";
        try (Connection h2 = Connections.connect(url, "sa", "", null, getClass().getClassLoader());
                Statement s = h2.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.ITEM (ID BIGINT PRIMARY KEY)");
            Connection oracle = reporting(h2, "Oracle", "jdbc:oracle:thin:@//db:1521/FREEPDB1");
            Catalog[] read = new Catalog[1];

            List<String> log = logOf(() -> read[0] = CwmJdbcImport.load(oracle, config("schema:SHOP")));

            assertThat(TaggedValues.value(read[0], RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_USER);
            assertThat(TaggedValues.value(read[0], RelationalNames.REQUESTED_SCOPE_TAG))
                    .contains(RelationalNames.SCOPE_DATABASE);
            assertThat(Schemas.tables(Catalogs.schemas(read[0]).get(0))).extracting(Table::getName)
                    .containsExactly("ITEM");
            assertThat(log).contains("WARNING no metadata provider for Oracle: add"
                    + " org.eclipse.daanse.sql.dialect.db.oracle; reading the JDBC metadata alone, in scope USER",
                    "INFO snapshot read in scope USER, asked for DATABASE");
        }
    }

    /**
     * A database no module knows, here Apache Derby, is read through the JDBC metadata as the
     * connected user sees them, in either scope. A strict read in {@code DATABASE} fails, as there is
     * no metadata provider for it; one in {@code USER} does not. H2 stands in for Derby.
     */
    @Test
    void aDatabaseNoModuleKnowsIsReadAsItsUserSeesIt() throws Throwable {
        String url = "jdbc:h2:mem:derby;DB_CLOSE_DELAY=-1";
        try (Connection h2 = Connections.connect(url, "sa", "", null, getClass().getClassLoader());
                Statement s = h2.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.ITEM (ID BIGINT PRIMARY KEY)");
            Connection derby = reporting(h2, "Apache Derby", "jdbc:derby:memory:shop");
            Catalog[] read = new Catalog[1];

            List<String> log = logOf(() -> read[0] = CwmJdbcImport.load(derby, config("schema:SHOP")));
            Catalog mine = CwmJdbcImport.load(derby,
                    config("schema:SHOP").withScope(MetadataScope.USER).withStrictScope(true));

            assertThat(CwmJdbcImport.providerModule(derby.getMetaData())).isEmpty();
            assertThat(TaggedValues.value(read[0], RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_USER);
            assertThat(TaggedValues.value(read[0], RelationalNames.REQUESTED_SCOPE_TAG))
                    .contains(RelationalNames.SCOPE_DATABASE);
            assertThat(Schemas.tables(Catalogs.schemas(read[0]).get(0))).extracting(Table::getName)
                    .containsExactly("ITEM");
            assertThat(log).contains(
                    "WARNING no metadata provider for Apache Derby; reading the JDBC metadata alone, in scope USER",
                    "INFO snapshot read in scope USER, asked for DATABASE");
            assertThat(TaggedValues.value(mine, RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_USER);
            assertThat(TaggedValues.find(mine, RelationalNames.REQUESTED_SCOPE_TAG)).isEmpty();
            assertThatThrownBy(() -> CwmJdbcImport.load(derby, config("schema:SHOP").withStrictScope(true)))
                    .isInstanceOf(MetadataScopeException.class)
                    .hasMessage("The connection to Apache Derby may not read the metadata in scope DATABASE, only in"
                            + " scope USER; scope DATABASE needs a metadata provider, and there is none for Apache"
                            + " Derby");
        }
    }

    /** {@code real}, its metadata reporting {@code product} at {@code url}. */
    private static Connection reporting(Connection real, String product, String url) throws SQLException {
        ClassLoader loader = CwmJdbcImportTest.class.getClassLoader();
        DatabaseMetaData realMetaData = real.getMetaData();
        DatabaseMetaData metaData = (DatabaseMetaData) Proxy.newProxyInstance(loader,
                new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
                case "getDatabaseProductName" -> product;
                case "getURL" -> url;
                default -> forward(method, realMetaData, args);
                });
        return (Connection) Proxy.newProxyInstance(loader, new Class<?>[] { Connection.class },
                (proxy, method, args) -> method.getName().equals("getMetaData") ? metaData
                        : forward(method, real, args));
    }

    private static Object forward(Method method, Object target, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    /** The lines {@code CwmJdbcImport} logs while {@code run} runs, each as level and message. */
    private static List<String> logOf(Executable run) throws Throwable {
        Logger logger = Logger.getLogger(CwmJdbcImport.class.getName());
        List<String> lines = new ArrayList<>();
        Formatter formatter = new SimpleFormatter();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                lines.add(record.getLevel() + " " + formatter.formatMessage(record));
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(handler);
        try {
            run.execute();
        } finally {
            logger.removeHandler(handler);
        }
        return lines;
    }

    /** A connection whose metadata report {@code product} at {@code url}, and nothing else. */
    private static Connection connection(String product, String url) {
        ClassLoader loader = CwmJdbcImportTest.class.getClassLoader();
        DatabaseMetaData metaData = (DatabaseMetaData) Proxy.newProxyInstance(loader,
                new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> switch (method.getName()) {
                case "getDatabaseProductName" -> product;
                case "getURL" -> url;
                default -> throw new UnsupportedOperationException(method.getName());
                });
        return (Connection) Proxy.newProxyInstance(loader, new Class<?>[] { Connection.class },
                (proxy, method, args) -> {
                    if (method.getName().equals("getMetaData")) {
                        return metaData;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void anUnknownDriverClassIsReported() {
        assertThatThrownBy(() -> Connections.connect(URL, null, null, "no.such.Driver", getClass().getClassLoader()))
                .isInstanceOf(SQLException.class).hasMessageContaining("no.such.Driver");
    }

    @Test
    void ruleTextsUseTheWordsOfTheRelationalModelAndOfThePrivileges() {
        assertThat(CwmJdbcImport.selection(List.of("schema:sales", "view:v_*", "!is:system", "!is:privilege",
                "!is:comment")).toString())
                .isEqualTo("Selection[schema:sales, view:v_*, !is:system, !is:privilege, !is:comment]");
        assertThat(CwmJdbcImport.selection(null).includes()).isEmpty();
        assertThatThrownBy(() -> CwmJdbcImport.selection(List.of("is:tabel")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is:tabel");
    }

    /** The configuration for the catalog {@code shop} that reads what {@code rules} select. */
    private static JdbcToCwmConfig config(String... rules) {
        return JdbcToCwmConfig.defaults().withCatalogName("shop").withSelection(CwmJdbcImport.selection(List.of(rules)));
    }

    private static ResponsibleParty party(Catalog catalog, String name) {
        return catalog.getOwnedElement().stream().filter(ResponsibleParty.class::isInstance)
                .map(ResponsibleParty.class::cast).filter(p -> name.equals(p.getName())).findFirst().orElseThrow();
    }
}
