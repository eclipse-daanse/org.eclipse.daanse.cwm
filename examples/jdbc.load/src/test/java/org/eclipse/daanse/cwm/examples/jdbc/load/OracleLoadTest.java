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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.oracle.OracleContainer;

/**
 * The shop in Oracle. A schema is a user: {@code SYSTEM} creates the user {@code SHOP}, which owns
 * the shop, the user {@code STOCK}, which owns the products and the secret but cannot log in, and
 * the users {@code SHOP_CLERK} and {@code SHOP_BOSS}; {@code SHOP} creates its tables, routines and
 * roles and grants.
 *
 * <p>
 * The whole database is read by {@code CATALOG_READER}, which holds {@code SELECT_CATALOG_ROLE} and
 * no right on any object: the {@code DBA_} views show it every schema, object, role, membership and
 * grant, while the {@code ALL_} views show it nothing of the shop. No DBA is needed. Without that
 * role, or {@code SELECT ANY DICTIONARY}, a connection reads what its user may see.
 * </p>
 *
 * <p>
 * Oracle grants a role to the user that creates it, {@code WITH ADMIN OPTION}: {@code SHOP} is a
 * member of {@code SHOP_READER}, {@code SHOP_WRITER} and {@code SHOP_AUDITOR}, and the catalog of
 * the whole database holds these memberships too.
 * </p>
 *
 * <p>
 * Oracle names every user to every user ({@code ALL_USERS}), so the clerk's catalog holds the users
 * {@code SHOP} and {@code SHOP_BOSS} too, but none of their memberships: Oracle shows no one the
 * memberships of another user, not even the owner of the role.
 * </p>
 */
@Testcontainers(disabledWithoutDocker = true)
class OracleLoadTest extends WholeDatabaseContract {

    @Container
    private static final OracleContainer ORACLE = new OracleContainer("gvenzl/oracle-free:23-slim-faststart")
            .withStartupTimeout(Duration.ofMinutes(5));

    /** What {@code SYSTEM} does first: the users, the schema of the stock with its tables, the reader. */
    static final List<String> ADMIN = List.of(
            "CREATE USER shop IDENTIFIED BY shop QUOTA UNLIMITED ON users",
            "GRANT CREATE SESSION, CREATE TABLE, CREATE VIEW, CREATE PROCEDURE, CREATE TRIGGER, CREATE ROLE TO shop",
            "CREATE USER stock NO AUTHENTICATION QUOTA UNLIMITED ON users",
            "CREATE TABLE stock.product (id NUMBER(10) CONSTRAINT pk_product PRIMARY KEY, name VARCHAR2(50))",
            "CREATE TABLE stock.secret (id NUMBER(10) CONSTRAINT pk_secret PRIMARY KEY, note VARCHAR2(100))",
            "CREATE USER shop_clerk IDENTIFIED BY clerk",
            "GRANT CREATE SESSION TO shop_clerk",
            "CREATE USER shop_boss IDENTIFIED BY boss",
            "GRANT CREATE SESSION TO shop_boss",
            "CREATE USER catalog_reader IDENTIFIED BY reader",
            "GRANT CREATE SESSION, SELECT_CATALOG_ROLE TO catalog_reader");

    /** What {@code SHOP} does: its tables, view, routines and trigger, its roles and grants. */
    static final List<String> OWNER = List.of(
            """
            CREATE TABLE customer (
                id NUMBER(10) CONSTRAINT pk_customer PRIMARY KEY,
                email VARCHAR2(100) NOT NULL CONSTRAINT uc_customer_email UNIQUE,
                name VARCHAR2(50),
                CONSTRAINT ck_customer_email CHECK (email LIKE '%@%'))""",
            """
            CREATE TABLE orders (
                id NUMBER(10) CONSTRAINT pk_orders PRIMARY KEY,
                customer_id NUMBER(10) NOT NULL CONSTRAINT fk_orders_customer REFERENCES customer (id),
                qty NUMBER(10) NOT NULL CONSTRAINT ck_orders_qty CHECK (qty > 0),
                total NUMBER(10, 2))""",
            "CREATE INDEX idx_orders_customer ON orders (customer_id)",
            """
            CREATE VIEW v_customer_orders AS
                SELECT c.name, o.qty, o.total FROM customer c JOIN orders o ON o.customer_id = c.id""",
            """
            CREATE FUNCTION order_count(p_customer IN NUMBER) RETURN NUMBER IS
                n NUMBER;
            BEGIN
                SELECT COUNT(*) INTO n FROM orders WHERE customer_id = p_customer;
                RETURN n;
            END;""",
            """
            CREATE PROCEDURE place_order(p_id IN NUMBER, p_customer IN NUMBER, p_qty IN NUMBER) IS
            BEGIN
                INSERT INTO orders (id, customer_id, qty) VALUES (p_id, p_customer, p_qty);
            END;""",
            """
            CREATE TRIGGER trg_orders_inserted AFTER INSERT ON orders FOR EACH ROW
            BEGIN
                NULL;
            END;""",
            "CREATE ROLE shop_reader",
            "CREATE ROLE shop_writer",
            "CREATE ROLE shop_auditor",
            "GRANT SELECT ON customer TO shop_reader",
            "GRANT SELECT ON orders TO shop_reader",
            "GRANT SELECT ON v_customer_orders TO shop_reader",
            "GRANT EXECUTE ON order_count TO shop_reader",
            "GRANT INSERT ON orders TO shop_writer",
            "GRANT UPDATE (qty) ON orders TO shop_writer",
            "GRANT EXECUTE ON place_order TO shop_writer",
            "GRANT shop_reader TO shop_writer",
            "GRANT shop_writer TO shop_clerk",
            "GRANT shop_auditor TO shop_boss",
            "GRANT SELECT ON v_customer_orders TO shop_clerk WITH GRANT OPTION");

    /** What {@code SYSTEM} does last: the grants on the stock to the roles of the shop. */
    static final List<String> STOCK = List.of(
            "GRANT SELECT ON stock.product TO shop_reader",
            "GRANT SELECT ON stock.secret TO shop_auditor");

    @Override
    void createShop() throws SQLException {
        try (Connection system = system()) {
            execute(system, ADMIN);
        }
        try (Connection owner = DriverManager.getConnection(ORACLE.getJdbcUrl(), "shop", "shop")) {
            execute(owner, OWNER);
        }
        try (Connection system = system()) {
            execute(system, STOCK);
        }
    }

    private static Connection system() throws SQLException {
        return DriverManager.getConnection(ORACLE.getJdbcUrl(), "system", ORACLE.getPassword());
    }

    @Override
    Connection catalogReader() throws SQLException {
        return DriverManager.getConnection(ORACLE.getJdbcUrl(), "catalog_reader", "reader");
    }

    @Override
    Connection clerk() throws SQLException {
        return DriverManager.getConnection(ORACLE.getJdbcUrl(), "shop_clerk", "clerk");
    }

    @Override
    String rightToReadTheDatabase() {
        return "SELECT_CATALOG_ROLE or SELECT ANY DICTIONARY";
    }

    @Override
    String spelled(String name) {
        return name.toUpperCase(Locale.ROOT);
    }

    /**
     * The owner of the shop is a user of the shop too, a member of the roles it created. The clerk
     * sees every user, without their memberships.
     */
    @Override
    Expected expected(MetadataScope scope) {
        Expected shop = super.expected(scope).add("users", "shop");
        if (scope == MetadataScope.DATABASE) {
            shop.add("privileges", "shop: member of shop_reader with admin option",
                    "shop: member of shop_writer with admin option",
                    "shop: member of shop_auditor with admin option");
        } else {
            shop.add("users", "shop_boss");
        }
        return shop;
    }

    /**
     * The clerk sees the users {@code SHOP} and {@code SHOP_BOSS}, but not their memberships: what it
     * does not see of them is these.
     */
    @Override
    List<String> expectedDifferences() {
        return List.of("table shop.stock.secret: only left", "role shop_auditor: only left",
                "membership of shop_boss: member of shop_auditor only left",
                "membership of shop: member of shop_reader only left",
                "membership of shop: member of shop_writer only left",
                "membership of shop: member of shop_auditor only left");
    }
}
