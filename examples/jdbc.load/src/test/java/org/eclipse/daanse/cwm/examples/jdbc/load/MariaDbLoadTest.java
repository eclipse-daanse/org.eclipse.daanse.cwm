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
import java.util.List;

import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.testcontainers.containers.MariaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The shop in MariaDB: each schema is a database, {@code shop} and {@code stock}, created by
 * {@code root}. Unlike MySQL, MariaDB keeps a role apart from a user.
 *
 * <p>
 * The whole database is read by {@code catalog_reader}, which holds {@code SELECT},
 * {@code SHOW VIEW}, {@code TRIGGER} and {@code EXECUTE} on every object and no other right:
 * {@code information_schema} shows it every schema, column, key, check, view with its query, trigger
 * and routine with its body, and it may read the grant tables of the schema {@code mysql}.
 * {@code EXECUTE} it needs for the columns of a view that calls a function, which MariaDB finds by
 * opening the view. No {@code root} is needed, but these rights let it read every row of every
 * table and run every routine too. A reader that may read the grant tables alone sees no schema it
 * holds no other right on, and reads what its user may see.
 * </p>
 *
 * <p>
 * {@code shop_clerk} may not read the grant tables. It sees in {@code information_schema} what its
 * roles let it see, as far as they are active in its session: its role {@code shop_writer} is its
 * default role, which brings {@code shop_reader}, granted to it, along. {@code information_schema}
 * shows no grant to a role; the clerk reads them with {@code SHOW GRANTS FOR} its role, which shows
 * those of the role granted to it as well.
 * </p>
 *
 * <p>
 * MariaDB shows the clerk less than it may use: no check, as {@code information_schema} shows a
 * check only to a holder of a right on the whole schema; and no definition, the trigger, the
 * function and the procedure without their bodies, the view without its query.
 * </p>
 */
@Testcontainers(disabledWithoutDocker = true)
class MariaDbLoadTest extends WholeDatabaseContract {

    @Container
    private static final MariaDBContainer<?> MARIADB = new MariaDBContainer<>("mariadb:lts");

    static final List<String> SHOP = List.of(
            "CREATE DATABASE shop",
            """
            CREATE TABLE shop.customer (
                id int,
                email varchar(100) NOT NULL,
                name varchar(50),
                CONSTRAINT pk_customer PRIMARY KEY (id),
                CONSTRAINT uc_customer_email UNIQUE (email),
                CONSTRAINT ck_customer_email CHECK (email LIKE '%@%'))""",
            """
            CREATE TABLE shop.orders (
                id int,
                customer_id int NOT NULL,
                qty int NOT NULL,
                total decimal(10, 2),
                CONSTRAINT pk_orders PRIMARY KEY (id),
                INDEX idx_orders_customer (customer_id),
                CONSTRAINT fk_orders_customer FOREIGN KEY (customer_id) REFERENCES shop.customer (id),
                CONSTRAINT ck_orders_qty CHECK (qty > 0))""",
            """
            CREATE VIEW shop.v_customer_orders AS
                SELECT c.name, o.qty, o.total FROM shop.customer c JOIN shop.orders o ON o.customer_id = c.id""",
            """
            CREATE FUNCTION shop.order_count(p_customer int) RETURNS int READS SQL DATA
                RETURN (SELECT COUNT(*) FROM shop.orders WHERE customer_id = p_customer)""",
            """
            CREATE PROCEDURE shop.place_order(IN p_id int, IN p_customer int, IN p_qty int)
                INSERT INTO shop.orders (id, customer_id, qty) VALUES (p_id, p_customer, p_qty)""",
            "CREATE TRIGGER shop.trg_orders_inserted AFTER INSERT ON shop.orders FOR EACH ROW SET @last_order = NEW.id",
            "CREATE DATABASE stock",
            "CREATE TABLE stock.product (id int, name varchar(50), CONSTRAINT pk_product PRIMARY KEY (id))",
            "CREATE TABLE stock.secret (id int, note varchar(100), CONSTRAINT pk_secret PRIMARY KEY (id))",
            "CREATE ROLE shop_reader",
            "CREATE ROLE shop_writer",
            "CREATE ROLE shop_auditor",
            "CREATE USER shop_clerk IDENTIFIED BY 'clerk'",
            "CREATE USER shop_boss IDENTIFIED BY 'boss'",
            "GRANT SELECT ON shop.customer TO shop_reader",
            "GRANT SELECT ON shop.orders TO shop_reader",
            "GRANT SELECT ON shop.v_customer_orders TO shop_reader",
            "GRANT SELECT ON stock.product TO shop_reader",
            "GRANT EXECUTE ON FUNCTION shop.order_count TO shop_reader",
            "GRANT INSERT ON shop.orders TO shop_writer",
            "GRANT UPDATE (qty) ON shop.orders TO shop_writer",
            "GRANT EXECUTE ON PROCEDURE shop.place_order TO shop_writer",
            "GRANT SELECT ON stock.secret TO shop_auditor",
            "GRANT shop_reader TO shop_writer",
            "GRANT shop_writer TO shop_clerk",
            "GRANT shop_auditor TO shop_boss",
            "SET DEFAULT ROLE shop_writer FOR shop_clerk",
            "SET DEFAULT ROLE shop_auditor FOR shop_boss",
            "GRANT SELECT ON shop.v_customer_orders TO shop_clerk WITH GRANT OPTION",
            "CREATE USER catalog_reader IDENTIFIED BY 'reader'",
            "GRANT SELECT, SHOW VIEW, TRIGGER, EXECUTE ON *.* TO catalog_reader");

    @Override
    void createShop() throws SQLException {
        try (Connection root = DriverManager.getConnection(url(), "root", MARIADB.getPassword())) {
            execute(root, SHOP);
        }
    }

    /** The server, not the database {@code test} of the container, which the clerk may not use. */
    private static String url() {
        return "jdbc:mariadb://" + MARIADB.getHost() + ":" + MARIADB.getMappedPort(3306) + "/";
    }

    @Override
    Connection catalogReader() throws SQLException {
        return DriverManager.getConnection(url(), "catalog_reader", "reader");
    }

    @Override
    Connection clerk() throws SQLException {
        return DriverManager.getConnection(url(), "shop_clerk", "clerk");
    }

    @Override
    String rightToReadTheDatabase() {
        return "SELECT, SHOW VIEW, TRIGGER, EXECUTE ON *.*";
    }

    @Override
    String spelled(String name) {
        return name;
    }

    /** The clerk sees no check. */
    @Override
    Expected expected(MetadataScope scope) {
        Expected shop = super.expected(scope);
        if (scope == MetadataScope.USER) {
            shop.remove("checks", "shop.customer ck_customer_email", "shop.orders ck_orders_qty");
        }
        return shop;
    }

    /**
     * Beyond the hidden table and parties, the clerk sees neither the checks nor a definition: a
     * trigger without its body is another one than the one with it, a routine or a view differs in
     * its body or query.
     */
    @Override
    List<String> expectedDifferences() {
        return concat(super.expectedDifferences(),
                "check constraint shop.shop.customer.ck_customer_email: only left",
                "check constraint shop.shop.orders.ck_orders_qty: only left",
                "trigger shop.shop.trg_orders_inserted: only left",
                "trigger shop.shop.trg_orders_inserted: only right",
                "function shop.shop.order_count(integer): body differs",
                "procedure shop.shop.place_order(integer, integer, integer): body differs",
                "view shop.shop.v_customer_orders: query differs");
    }
}
