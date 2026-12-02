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

import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The shop in MySQL: each schema is a database, {@code shop} and {@code stock}, created by
 * {@code root}. A role and a user are both accounts in MySQL and cannot be told apart by what the
 * database holds: the catalog has the parties of the shop without the stereotype of a role or a
 * user.
 *
 * <p>
 * The whole database is read by {@code catalog_reader}, which holds {@code SELECT},
 * {@code SHOW VIEW} and {@code TRIGGER} on every object and no other right:
 * {@code information_schema} shows it every schema, column, key, check, view with its query,
 * trigger and routine with its body, and it may read the grant tables of the schema {@code mysql}.
 * No {@code root} is needed, but these rights let it read every row of every table too. A reader
 * that may read the grant tables alone sees no schema it holds no other right on, and reads what its
 * user may see.
 * </p>
 *
 * <p>
 * {@code shop_clerk} may not read the grant tables. It sees in {@code information_schema} what its
 * roles let it see, as far as they are active in its session: its role {@code shop_writer} is its
 * default role, which brings {@code shop_reader}, granted to it, along. MySQL shows it less than it
 * may use, though: no trigger, as {@code information_schema.TRIGGERS} shows a trigger only to a
 * holder of the {@code TRIGGER} privilege on its table; not the query of the view, which
 * {@code information_schema.VIEWS} shows only to a holder of {@code SHOW VIEW}; and neither routine,
 * as {@code information_schema.ROUTINES} and {@code PARAMETERS} leave out a routine whose
 * {@code EXECUTE} comes through a role granted on that routine alone. A grant to the user itself,
 * or on all routines of the schema to a role, shows it. Without the routines, their grants have
 * nothing to be on and are left out too.
 * </p>
 *
 * <p>
 * The container is started as a plain one: the MySQL container of Testcontainers writes a
 * configuration the current MySQL no longer starts with.
 * </p>
 */
@Testcontainers(disabledWithoutDocker = true)
class MySqlLoadTest extends WholeDatabaseContract {

    private static final String PASSWORD = "root";

    @Container
    private static final GenericContainer<?> MYSQL = new GenericContainer<>("mysql:lts")
            .withEnv("MYSQL_ROOT_PASSWORD", PASSWORD).withExposedPorts(3306)
            .waitingFor(Wait.forLogMessage(".*ready for connections.*port: 3306.*", 1)
                    .withStartupTimeout(Duration.ofMinutes(3)));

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
            "CREATE ROLE shop_reader, shop_writer, shop_auditor",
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
            "SET DEFAULT ROLE shop_writer TO shop_clerk",
            "SET DEFAULT ROLE shop_auditor TO shop_boss",
            "GRANT SELECT ON shop.v_customer_orders TO shop_clerk WITH GRANT OPTION",
            "CREATE USER catalog_reader IDENTIFIED BY 'reader'",
            "GRANT SELECT, SHOW VIEW, TRIGGER ON *.* TO catalog_reader");

    @Override
    void createShop() throws SQLException {
        try (Connection root = DriverManager.getConnection(url(), "root", PASSWORD)) {
            execute(root, SHOP);
        }
    }

    private static String url() {
        return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306)
                + "/?allowPublicKeyRetrieval=true&useSSL=false";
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
        return "SELECT, SHOW VIEW, TRIGGER ON *.*";
    }

    @Override
    String spelled(String name) {
        return name;
    }

    /**
     * MySQL does not tell a role from a user. The clerk sees neither the trigger nor the routines,
     * nor, therefore, the grants on the routines.
     */
    @Override
    Expected expected(MetadataScope scope) {
        Expected shop = super.expected(scope).moveAll("roles", "otherParties").moveAll("users", "otherParties");
        if (scope == MetadataScope.USER) {
            shop.remove("triggers", "shop.orders trg_orders_inserted after insert")
                    .remove("functions", "shop.order_count (p_customer)")
                    .remove("procedures", "shop.place_order (p_id, p_customer, p_qty)")
                    .remove("privileges", "shop_reader: execute on shop.order_count",
                            "shop_writer: execute on shop.place_order");
        }
        return shop;
    }

    /**
     * The parties the clerk does not see are neither role nor user. Beyond them, the clerk does not
     * see the trigger, the routines with their grants and the query of the view.
     */
    @Override
    List<String> expectedDifferences() {
        return List.of("table shop.stock.secret: only left", "party shop_auditor: only left",
                "party shop_boss: only left",
                "trigger shop.shop.trg_orders_inserted: only left",
                "function shop.shop.order_count(integer): only left",
                "procedure shop.shop.place_order(integer, integer, integer): only left",
                "privilege of shop_reader: execute on shop.shop.order_count(integer) only left",
                "privilege of shop_writer: execute on shop.shop.place_order(integer, integer, integer) only left",
                "view shop.shop.v_customer_orders: query differs");
    }
}
