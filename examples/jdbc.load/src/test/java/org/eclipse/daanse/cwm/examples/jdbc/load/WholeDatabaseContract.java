/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
**********************************************************************/
package org.eclipse.daanse.cwm.examples.jdbc.load;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.assertj.core.api.SoftAssertions;
import org.eclipse.daanse.cwm.emf.standalone.impl.CwmPackages;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.PrivilegeModelValidator;
import org.eclipse.daanse.cwm.resource.relational.diff.api.CatalogDiffer;
import org.eclipse.daanse.cwm.resource.relational.jdbc.standalone.CwmJdbcImport;
import org.eclipse.daanse.sql.jdbc.api.MetadataProvider;
import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.eclipse.daanse.sql.jdbc.api.MetadataScopeException;
import org.eclipse.daanse.sql.jdbc.metadata.MetadataProviders;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.junit.jupiter.api.io.TempDir;

/**
 * The same shop in every database, and the same call that reads it, {@link LoadDatabase#load}, in
 * both scopes: the whole database, as its catalog reader reads it, and what the clerk of the shop
 * may see. A test of one database says how the shop is created there (its DDL and its grants, in
 * the words of that database), how the two readers connect, and how the database spells a name;
 * what the catalogs hold afterwards is expected here, once for all databases, and a database that
 * shows a reader more or less says so in an override of {@link #expected(MetadataScope)} or
 * {@link #expectedDifferences()}, with its reason.
 *
 * <pre>
 * shop
 *   customer           id PK, email UNIQUE (uc_customer_email), name, CHECK ck_customer_email
 *   orders             id PK, customer_id → customer (fk_orders_customer), qty CHECK ck_orders_qty, total,
 *                      INDEX idx_orders_customer (customer_id), TRIGGER trg_orders_inserted AFTER INSERT
 *   v_customer_orders  name, qty, total
 *   order_count(p_customer)              a function
 *   place_order(p_id, p_customer, p_qty) a procedure
 * stock
 *   product            id PK, name
 *   secret             id PK, note
 * role shop_reader   SELECT on customer, orders, v_customer_orders and stock.product, EXECUTE on order_count
 * role shop_writer   INSERT and UPDATE (qty) on orders, EXECUTE on place_order, member of shop_reader
 * role shop_auditor  SELECT on stock.secret
 * user shop_clerk    member of shop_writer, SELECT on v_customer_orders WITH GRANT OPTION
 * user shop_boss     member of shop_auditor
 * </pre>
 *
 * <p>
 * The catalog reader reads everything; {@code shop_clerk} reads in {@link MetadataScope#USER} what
 * its roles let it see: all of {@code shop} and {@code stock.product}, not {@code stock.secret}, not
 * {@code shop_auditor} and not {@code shop_boss}. Asked for {@link MetadataScope#DATABASE}, the
 * clerk gets what it may see, whole, where the database keeps its catalog from it, and the catalog
 * says so; asked strictly, it gets an exception that names the right it lacks.
 * </p>
 *
 * <p>
 * The expected lines are written in lower case and compared with the inventory in lower case: Oracle
 * keeps an unquoted name in upper case, PostgreSQL in lower case, the others as written; SQL Server
 * writes a parameter with {@code @}, which the comparison leaves out as well.
 * </p>
 */
@TestInstance(Lifecycle.PER_CLASS)
abstract class WholeDatabaseContract {

    /** The methods of {@link DatabaseMetaData} a snapshot reads with, after its scope is settled. */
    private static final Set<String> READING = Set.of("getCatalogs", "getSchemas", "getTables", "getColumns",
            "getTypeInfo", "getProcedures", "getFunctions");

    private Catalog database;
    private Catalog user;
    private Catalog fallback;

    /** Creates the shop: schemas, structure, routines, roles, users and grants. */
    abstract void createShop() throws SQLException;

    /**
     * A new connection of the catalog reader, which holds the rights to read the whole database and
     * no more than the database needs for it.
     */
    abstract Connection catalogReader() throws SQLException;

    /** A new connection of {@code shop_clerk}. */
    abstract Connection clerk() throws SQLException;

    /** {@code name} as the database keeps an unquoted name. */
    abstract String spelled(String name);

    /**
     * Whether every user may read the whole database, so that the clerk, asked for
     * {@link MetadataScope#DATABASE}, reads it too.
     */
    boolean everyReaderMayReadTheDatabase() {
        return false;
    }

    /**
     * The right a connection needs to read the whole database, as the database's metadata provider
     * names it to a connection that lacks it; none where {@link #everyReaderMayReadTheDatabase()}.
     */
    String rightToReadTheDatabase() {
        return null;
    }

    /**
     * The rules the shop is read by: the schemas {@code shop} and {@code stock} and every role, user
     * or other grantee whose name starts with {@code shop}, as the database spells them.
     */
    List<String> rules() {
        return List.of("schema:" + spelled("shop"), "schema:" + spelled("stock"), "party:" + spelled("shop") + "*");
    }

    /**
     * What the catalog read in {@code scope} holds, kind by kind as {@link Inventory#byKind()} names
     * the kinds; {@link MetadataScope#DATABASE} as the catalog reader reads it,
     * {@link MetadataScope#USER} as {@code shop_clerk} does.
     */
    Expected expected(MetadataScope scope) {
        Expected shop = new Expected()
                .add("schemas", "shop", "stock")
                .add("tables", "shop.customer (id, email, name)", "shop.orders (id, customer_id, qty, total)",
                        "stock.product (id, name)", "stock.secret (id, note)")
                .add("views", "shop.v_customer_orders (name, qty, total)")
                .add("primaryKeys", "shop.customer (id)", "shop.orders (id)", "stock.product (id)",
                        "stock.secret (id)")
                .add("uniqueConstraints", "shop.customer uc_customer_email (email)")
                .add("checks", "shop.customer ck_customer_email", "shop.orders ck_orders_qty")
                .add("foreignKeys", "shop.orders fk_orders_customer (customer_id) -> shop.customer")
                .add("indexes", "shop.orders idx_orders_customer (customer_id)")
                .add("triggers", "shop.orders trg_orders_inserted after insert")
                .add("functions", "shop.order_count (p_customer)")
                .add("procedures", "shop.place_order (p_id, p_customer, p_qty)")
                .add("roles", "shop_auditor", "shop_reader", "shop_writer")
                .add("users", "shop_boss", "shop_clerk")
                .add("otherParties")
                .add("privileges",
                        "shop_reader: select on shop.customer",
                        "shop_reader: select on shop.orders",
                        "shop_reader: select on shop.v_customer_orders",
                        "shop_reader: select on stock.product",
                        "shop_reader: execute on shop.order_count",
                        "shop_writer: insert on shop.orders",
                        "shop_writer: update (qty) on shop.orders",
                        "shop_writer: execute on shop.place_order",
                        "shop_writer: member of shop_reader",
                        "shop_auditor: select on stock.secret",
                        "shop_clerk: member of shop_writer",
                        "shop_clerk: select on shop.v_customer_orders with grant option",
                        "shop_boss: member of shop_auditor");
        if (scope == MetadataScope.USER) {
            shop.remove("tables", "stock.secret (id, note)")
                    .remove("primaryKeys", "stock.secret (id)")
                    .remove("roles", "shop_auditor")
                    .remove("users", "shop_boss")
                    .remove("privileges", "shop_auditor: select on stock.secret", "shop_boss: member of shop_auditor");
        }
        return shop;
    }

    /**
     * How the catalog of the clerk differs from that of the whole database, as
     * {@code CatalogDiff.lines()} says it: the table the clerk may not read, the role that may and
     * the user that holds it. Only the whole database holds them; the clerk's catalog holds nothing
     * that one does not.
     */
    List<String> expectedDifferences() {
        return List.of("table shop.stock.secret: only left", "role shop_auditor: only left",
                "user shop_boss: only left");
    }

    @BeforeAll
    void readTheShop() throws SQLException {
        createShop();
        try (Connection reader = catalogReader()) {
            database = LoadDatabase.load(reader, "shop", rules(), MetadataScope.DATABASE);
        }
        try (Connection clerk = clerk()) {
            user = LoadDatabase.load(clerk, "shop", rules(), MetadataScope.USER);
        }
        try (Connection clerk = clerk()) {
            fallback = LoadDatabase.load(clerk, "shop", rules(), MetadataScope.DATABASE);
        }
    }

    @Test
    void everythingIsReadInDatabaseScope() {
        Inventory whole = Inventory.of(database);
        print("DATABASE, read by the catalog reader", whole);

        assertThat(database.getName()).isEqualTo("shop");
        assertThat(whole.scope()).isEqualTo("DATABASE");
        assertThat(whole.requestedScope()).isNull();
        assertHolds(whole, expected(MetadataScope.DATABASE));
        assertThat(PrivilegeModelValidator.validate(database)).as("the rules of the privilege model hold").isEmpty();
    }

    @Test
    void theClerkSeesItsPartInUserScope() {
        Inventory mine = Inventory.of(user);
        print("USER, read by shop_clerk", mine);

        assertThat(mine.scope()).isEqualTo("USER");
        assertThat(mine.requestedScope()).isNull();
        assertHolds(mine, expected(MetadataScope.USER));
        assertThat(PrivilegeModelValidator.validate(user)).as("the rules of the privilege model hold").isEmpty();
    }

    @Test
    void whatTheClerkDoesNotSee() {
        List<String> differences = CatalogDiffer.create().diff(database, user).lines();
        System.out.println(getClass().getSimpleName() + ", what the clerk does not see:");
        differences.forEach(line -> System.out.println("  " + line));

        assertThat(lower(differences)).containsExactlyInAnyOrderElementsOf(expectedDifferences());
    }

    /**
     * The clerk asks for the whole database: where the database keeps its catalog from the clerk,
     * the catalog is the one of {@link MetadataScope#USER} and says it was asked for
     * {@link MetadataScope#DATABASE}; asked strictly, the read fails before the snapshot is read,
     * naming the right the clerk lacks. Where every user may read the whole catalog, the clerk reads
     * the whole database, strictly or not.
     */
    @Test
    void databaseScopeFallsBackOrFailsStrict() throws SQLException {
        Inventory asked = Inventory.of(fallback);

        if (everyReaderMayReadTheDatabase()) {
            assertThat(asked.scope()).isEqualTo("DATABASE");
            assertThat(asked.requestedScope()).isNull();
            assertThat(asked.byKind()).isEqualTo(Inventory.of(database).byKind());
            try (Connection clerk = clerk()) {
                Catalog strict = CwmJdbcImport.load(clerk,
                        LoadDatabase.config("shop", rules(), MetadataScope.DATABASE).withStrictScope(true));
                assertThat(Inventory.of(strict)).isEqualTo(Inventory.of(database));
            }
            return;
        }

        assertThat(asked.scope()).isEqualTo("USER");
        assertThat(asked.requestedScope()).isEqualTo("DATABASE");
        assertThat(asked.byKind()).isEqualTo(Inventory.of(user).byKind());

        Set<String> metadataAsked = Collections.synchronizedSet(new TreeSet<>());
        try (Connection clerk = clerk()) {
            MetadataProvider provider = MetadataProviders.forConnection(clerk, MetadataScope.DATABASE).orElseThrow();
            Connection recorded = recording(clerk, metadataAsked);

            assertThatThrownBy(() -> CwmJdbcImport.load(recorded,
                    LoadDatabase.config("shop", rules(), MetadataScope.DATABASE).withStrictScope(true)))
                    .isInstanceOfSatisfying(MetadataScopeException.class, e -> {
                        assertThat(e.requested()).isEqualTo(MetadataScope.DATABASE);
                        assertThat(e.available()).isEqualTo(MetadataScope.USER);
                        assertThat(e.requirement()).isEqualTo(provider.scopeRequirement())
                                .isEqualTo(rightToReadTheDatabase());
                        assertThat(e.getMessage()).contains(e.requirement());
                    });
        }
        assertThat(metadataAsked).as("what the snapshot asked the metadata of the connection")
                .doesNotContainAnyElementsOf(READING);
    }

    /**
     * With {@code !is:systemSchema} alone the catalog holds the schemas of the shop and none of those
     * the database keeps for itself; the snapshot names none of those in what it asks the database,
     * through the metadata of the connection or as a statement's parameter.
     */
    @Test
    void theSchemasOfTheDatabaseAreLeftOutUnread() throws SQLException {
        List<String> named = Collections.synchronizedList(new ArrayList<>());
        Set<String> system;
        Catalog catalog;
        try (Connection reader = catalogReader()) {
            system = MetadataProviders.forConnection(reader, MetadataScope.DATABASE).orElseThrow()
                    .getSystemSchemas(reader);
            catalog = CwmJdbcImport.load(naming(reader, named),
                    LoadDatabase.config("shop", List.of("!is:systemSchema"), MetadataScope.DATABASE));
        }
        List<String> schemas = Catalogs.schemas(catalog).stream().map(Schema::getName).toList();
        System.out.println(getClass().getSimpleName() + ", the schemas of the database: " + new TreeSet<>(system));
        System.out.println(getClass().getSimpleName() + ", the schemas read with !is:systemSchema: " + schemas);

        assertThat(system).as("the schemas the database keeps for itself").isNotEmpty();
        assertThat(schemas).contains(spelled("shop"), spelled("stock")).doesNotContainAnyElementsOf(system);
        assertThat(named).as("what the snapshot named").isNotEmpty().doesNotContainAnyElementsOf(system);
    }

    @Test
    void theCatalogIsSavedAsXmiAndReadBackTheSame(@TempDir Path directory) {
        for (Catalog catalog : List.of(database, user)) {
            Path file = directory.resolve(Inventory.of(catalog).scope() + ".xmi");
            CwmPackages.save(file, List.of(catalog));

            Resource read = CwmPackages.loadModel(file, getClass().getClassLoader(), List.of());

            assertThat(read.getContents()).singleElement().isInstanceOf(Catalog.class);
            assertThat(Inventory.of((Catalog) read.getContents().get(0))).isEqualTo(Inventory.of(catalog));
        }
    }

    /** Runs {@code statements} one by one; the message of a failure names the statement. */
    static void execute(Connection connection, List<String> statements) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                try {
                    statement.execute(sql);
                } catch (SQLException e) {
                    throw new SQLException(e.getMessage() + "\n  in: " + sql, e.getSQLState(), e.getErrorCode(), e);
                }
            }
        }
    }

    static List<String> concat(List<String> lines, String... more) {
        List<String> all = new ArrayList<>(lines);
        all.addAll(Arrays.asList(more));
        return all;
    }

    /** What a catalog is expected to hold, kind by kind, in lower case. */
    static final class Expected {

        private final Map<String, List<String>> kinds = new LinkedHashMap<>();

        Expected add(String kind, String... lines) {
            kinds.computeIfAbsent(kind, k -> new ArrayList<>()).addAll(Arrays.asList(lines));
            return this;
        }

        /** Takes {@code lines} from {@code kind}; each must be there. */
        Expected remove(String kind, String... lines) {
            List<String> held = kinds.computeIfAbsent(kind, k -> new ArrayList<>());
            for (String line : lines) {
                if (!held.remove(line)) {
                    throw new IllegalArgumentException(kind + " does not hold " + line);
                }
            }
            return this;
        }

        Expected moveAll(String from, String to) {
            List<String> lines = kinds.computeIfAbsent(from, k -> new ArrayList<>());
            add(to, lines.toArray(String[]::new));
            lines.clear();
            return this;
        }

        Map<String, List<String>> kinds() {
            return kinds;
        }
    }

    private static void assertHolds(Inventory inventory, Expected expected) {
        SoftAssertions softly = new SoftAssertions();
        Map<String, List<String>> actual = inventory.byKind();
        expected.kinds().forEach((kind, lines) -> softly.assertThat(lower(actual.get(kind))).as(kind)
                .containsExactlyInAnyOrderElementsOf(lines));
        softly.assertAll();
    }

    private void print(String title, Inventory inventory) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        inventory.print(new PrintStream(out, true, StandardCharsets.UTF_8));
        System.out.println(getClass().getSimpleName() + ", " + title + ":\n" + out.toString(StandardCharsets.UTF_8));
    }

    private static List<String> lower(List<String> lines) {
        List<String> lower = new ArrayList<>();
        for (String line : lines) {
            lower.add(line.toLowerCase(Locale.ROOT).replace("@", ""));
        }
        return lower;
    }

    /**
     * {@code target}, noting in {@code asked} the name of every method called on its
     * {@link DatabaseMetaData}.
     */
    private static Connection recording(Connection target, Set<String> asked) {
        return (Connection) Proxy.newProxyInstance(WholeDatabaseContract.class.getClassLoader(),
                new Class<?>[] { Connection.class }, (proxy, method, args) -> {
                    Object result = call(target, method, args);
                    if (result instanceof DatabaseMetaData meta && "getMetaData".equals(method.getName())) {
                        return Proxy.newProxyInstance(WholeDatabaseContract.class.getClassLoader(),
                                new Class<?>[] { DatabaseMetaData.class }, (p, m, a) -> {
                                    asked.add(m.getName());
                                    return "getConnection".equals(m.getName()) ? proxy : call(meta, m, a);
                                });
                    }
                    return result;
                });
    }

    /**
     * {@code target}, noting in {@code named} each text handed to the metadata of the connection or
     * bound to a prepared statement, a name pattern without its escapes.
     */
    private static Connection naming(Connection target, List<String> named) throws SQLException {
        String escape = target.getMetaData().getSearchStringEscape();
        ClassLoader loader = WholeDatabaseContract.class.getClassLoader();
        return (Connection) Proxy.newProxyInstance(loader, new Class<?>[] { Connection.class },
                (proxy, method, args) -> {
                    Object result = call(target, method, args);
                    if (result instanceof DatabaseMetaData meta && "getMetaData".equals(method.getName())) {
                        return Proxy.newProxyInstance(loader, new Class<?>[] { DatabaseMetaData.class },
                                (p, m, a) -> {
                                    note(a, escape, named);
                                    return "getConnection".equals(m.getName()) ? proxy : call(meta, m, a);
                                });
                    }
                    if (result instanceof PreparedStatement statement
                            && "prepareStatement".equals(method.getName())) {
                        return Proxy.newProxyInstance(loader, new Class<?>[] { PreparedStatement.class },
                                (p, m, a) -> {
                                    if (m.getName().startsWith("set")) {
                                        note(a, escape, named);
                                    }
                                    return "getConnection".equals(m.getName()) ? proxy : call(statement, m, a);
                                });
                    }
                    return result;
                });
    }

    private static void note(Object[] args, String escape, List<String> named) {
        if (args == null) {
            return;
        }
        for (Object arg : args) {
            if (arg instanceof String text) {
                named.add(escape == null || escape.isEmpty() ? text : text.replace(escape, ""));
            }
        }
    }

    private static Object call(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
