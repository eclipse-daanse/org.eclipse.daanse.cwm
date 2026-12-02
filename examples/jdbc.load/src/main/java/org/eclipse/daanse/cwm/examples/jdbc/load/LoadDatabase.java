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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

import org.eclipse.daanse.cwm.emf.standalone.impl.CwmPackages;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.UnmatchedRulesException;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.resource.relational.jdbc.standalone.Connections;
import org.eclipse.daanse.cwm.resource.relational.jdbc.standalone.CwmJdbcImport;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.sql.jdbc.api.MetadataScope;

/**
 * Reads a database into one CWM catalog, in plain Java: open a JDBC connection, call
 * {@link CwmJdbcImport#load(Connection, JdbcToCwmConfig)}, done. That one call takes a snapshot of
 * the database's metadata through the metadata provider of its product (Oracle, PostgreSQL, SQL
 * Server, MySQL, MariaDB, H2, …) and maps it onto CWM:
 *
 * <ul>
 * <li>the structure, {@code relational::Schema} with its tables, views, columns and their SQL
 * types, primary keys, unique constraints, checks, foreign keys, indexes, triggers, functions and
 * procedures with their parameters, and the comments;</li>
 * <li>the roles and users as {@code businessinformation::ResponsibleParty}, owned by the catalog
 * and marked by the stereotypes {@code databaseRole} and {@code databaseUser};</li>
 * <li>their privileges, each owned by its grantee: on a table, a view or some of their columns
 * ({@code TablePrivilege}), the {@code EXECUTE} on a function or procedure
 * ({@code ProcedurePrivilege}), the membership in a role ({@code RolePrivilege}).</li>
 * </ul>
 *
 * <p>
 * The call names the scope, from whose point of view the database is read:
 * </p>
 * <ul>
 * <li>{@link MetadataScope#DATABASE}, the whole database as its administrator sees it: every
 * schema, every object, every role and user, every membership and grant. Most databases want a
 * right for it, which the metadata provider of the database checks: Oracle
 * {@code SELECT_CATALOG_ROLE}, SQL Server {@code VIEW DEFINITION} on the database, MySQL
 * {@code SELECT, SHOW VIEW, TRIGGER ON *.*}, MariaDB
 * {@code SELECT, SHOW VIEW, TRIGGER, EXECUTE ON *.*}; PostgreSQL shows every user the whole
 * catalog. MySQL and MariaDB show a reader the structure of an object only where it holds a right
 * on it, and its definition only with some: these rights on every object show it all, and a reader
 * holding them needs no other.</li>
 * <li>{@link MetadataScope#USER}, what the connected user may see: the objects it holds a right on,
 * also in schemas of others, the roles it holds, its memberships and the grants that concern it.
 * What it may not see is missing, without an error.</li>
 * </ul>
 * <p>
 * A connection that may not read the whole database, asked for it, is read in
 * {@link MetadataScope#USER} as a whole, never a mix of both; the catalog says so in its tagged
 * values {@code daanse.jdbc.scope} (the scope read in) and {@code daanse.jdbc.scope.requested}
 * (the scope asked for). With {@link JdbcToCwmConfig#withStrictScope(boolean)} the call fails
 * instead, with a {@code MetadataScopeException} that names the right the connection lacks.
 * </p>
 *
 * <p>
 * Nothing in this class depends on the database: the URL picks the driver, the driver the metadata
 * provider. The rules choose what of the database the catalog gets, in the words of the Maven goal
 * {@code cwm-jdbc:import}; a database holds schemas, users and roles of its own, which a catalog of
 * an application rarely wants.
 * </p>
 */
public final class LoadDatabase {

    /**
     * The rules {@link #main} reads the shop of the README with, in Oracle's spelling: the schemas
     * {@code SHOP} and {@code STOCK} with all they hold, and every role and user whose name starts
     * with {@code SHOP} — the owner {@code SHOP} itself, the roles {@code SHOP_READER},
     * {@code SHOP_WRITER} and {@code SHOP_AUDITOR}, the users {@code SHOP_CLERK} and
     * {@code SHOP_BOSS} — with their privileges. The users and roles the database keeps for itself
     * stay out, and so do the schemas of the users: in Oracle every user is a schema too, which
     * {@code party:} does not take.
     */
    public static final List<String> SHOP_RULES = List.of(
            "schema:SHOP   # the schema with its tables, views, keys, constraints, indexes, triggers, routines",
            "schema:STOCK  # the schema of the products, and of what only the auditors may read",
            "party:SHOP*   # the roles and users of the shop, with their privileges and memberships");

    private LoadDatabase() {
    }

    /**
     * What {@link #load} reads: the catalog {@code catalogName} of what the rules select, read in
     * {@code scope}; falls back to {@link MetadataScope#USER} where the connection may not read in
     * {@link MetadataScope#DATABASE}. {@code withStrictScope(true)} on it fails instead.
     *
     * @param catalogName the name of the catalog
     * @param rules       the selection rules, one each, as {@code cwm-jdbc:import} takes them
     * @param scope       the scope to read in
     * @return the configuration
     */
    public static JdbcToCwmConfig config(String catalogName, List<String> rules, MetadataScope scope) {
        return JdbcToCwmConfig.defaults()
                .withCatalogName(catalogName)
                .withSelection(CwmJdbcImport.selection(rules))
                .withScope(scope);
    }

    /**
     * The catalog {@code catalogName} of what the rules select of the database behind
     * {@code connection}, read in {@code scope}: structure, roles, users and privileges. No rules:
     * everything the scope holds, the database's own schemas, users and roles included.
     *
     * @param connection  the connection, left open
     * @param catalogName the name of the catalog
     * @param rules       the selection rules, one each
     * @param scope       the scope to read in
     * @return the catalog
     * @throws SQLException            when the database cannot be read
     * @throws UnmatchedRulesException when an include rule matches nothing
     */
    public static Catalog load(Connection connection, String catalogName, List<String> rules, MetadataScope scope)
            throws SQLException {
        return CwmJdbcImport.load(connection, config(catalogName, rules, scope));
    }

    /**
     * Loads a database, prints its {@link Inventory} and saves the catalog as XMI below
     * {@code target/cwm-load}. The database is found at {@code -Dload.url}, {@code -Dload.user} and
     * {@code -Dload.password}, else at the environment variables {@code LOAD_URL}, {@code LOAD_USER}
     * and {@code LOAD_PASSWORD}, else at Oracle on {@code localhost:1521/FREEPDB1} as {@code shop}
     * with password {@code shop}. {@code -Dload.scope} ({@code LOAD_SCOPE}) is {@code database}, the
     * default, or {@code user}; {@code -Dload.strict=true} ({@code LOAD_STRICT}) fails where the
     * connection may not read in that scope instead of falling back. The arguments are the rules,
     * one each; without arguments {@link #SHOP_RULES}.
     *
     * @param args the rules
     * @throws SQLException when the database cannot be read
     * @throws IOException  when the XMI cannot be written
     */
    public static void main(String[] args) throws SQLException, IOException {
        String url = setting("url", "jdbc:oracle:thin:@//localhost:1521/FREEPDB1");
        String user = setting("user", "shop");
        String password = setting("password", "shop");
        MetadataScope scope = MetadataScope.valueOf(setting("scope", "database").toUpperCase(Locale.ROOT));
        boolean strict = Boolean.parseBoolean(setting("strict", "false"));
        List<String> rules = args.length > 0 ? List.of(args) : SHOP_RULES;

        try (Connection connection = Connections.connect(url, user, password)) {
            Catalog catalog = CwmJdbcImport.load(connection, config("shop", rules, scope).withStrictScope(strict));

            System.out.println("Read " + url + " as " + user + " in scope " + scope + " by the rules");
            rules.forEach(rule -> System.out.println("  " + rule));
            System.out.println();
            Inventory.of(catalog).print(System.out);

            Path file = Files.createDirectories(Path.of("target", "cwm-load")).resolve(CwmJdbcImport.fileName(catalog));
            CwmPackages.save(file, List.of(catalog));
            System.out.println();
            System.out.println("saved " + file.toAbsolutePath());
        }
    }

    private static String setting(String name, String fallback) {
        String value = System.getProperty("load." + name);
        if (value == null || value.isBlank()) {
            value = System.getenv("LOAD_" + name.toUpperCase(Locale.ROOT));
        }
        return value == null || value.isBlank() ? fallback : value;
    }
}
