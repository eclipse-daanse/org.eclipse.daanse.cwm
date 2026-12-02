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

import org.testcontainers.containers.MSSQLServerContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The shop in SQL Server: the schemas {@code shop} and {@code stock} in a database of their own,
 * {@code shopdb}, created by {@code sa}. Roles and users are those of the database; a membership is
 * written {@code ALTER ROLE … ADD MEMBER}. {@code shop_clerk} logs in with a login of its own,
 * {@code shop_boss} is a user without a login. A password must not hold the name of its login.
 *
 * <p>
 * The whole database is read by {@code catalog_reader}, which holds {@code VIEW DEFINITION} on the
 * database and no right on any object: the database shows it every object, principal, membership and
 * grant. Without it, a user sees only the metadata of what it owns or holds a right on, and of that
 * no definition: the clerk's catalog holds the checks without their condition, the trigger, the
 * function and the procedure without their bodies, the view without its query.
 * </p>
 */
@Testcontainers(disabledWithoutDocker = true)
class SqlServerLoadTest extends WholeDatabaseContract {

    @Container
    private static final MSSQLServerContainer<?> MSSQL = new MSSQLServerContainer<>(
            "mcr.microsoft.com/mssql/server:2022-latest").acceptLicense();

    static final List<String> SHOP = List.of(
            "CREATE SCHEMA shop",
            """
            CREATE TABLE shop.customer (
                id int CONSTRAINT pk_customer PRIMARY KEY,
                email varchar(100) NOT NULL CONSTRAINT uc_customer_email UNIQUE,
                name varchar(50),
                CONSTRAINT ck_customer_email CHECK (email LIKE '%@%'))""",
            """
            CREATE TABLE shop.orders (
                id int CONSTRAINT pk_orders PRIMARY KEY,
                customer_id int NOT NULL CONSTRAINT fk_orders_customer REFERENCES shop.customer (id),
                qty int NOT NULL CONSTRAINT ck_orders_qty CHECK (qty > 0),
                total decimal(10, 2))""",
            "CREATE INDEX idx_orders_customer ON shop.orders (customer_id)",
            """
            CREATE VIEW shop.v_customer_orders AS
                SELECT c.name, o.qty, o.total FROM shop.customer c JOIN shop.orders o ON o.customer_id = c.id""",
            """
            CREATE FUNCTION shop.order_count(@p_customer int) RETURNS int AS
            BEGIN
                RETURN (SELECT COUNT(*) FROM shop.orders WHERE customer_id = @p_customer)
            END""",
            """
            CREATE PROCEDURE shop.place_order @p_id int, @p_customer int, @p_qty int AS
                INSERT INTO shop.orders (id, customer_id, qty) VALUES (@p_id, @p_customer, @p_qty)""",
            "CREATE TRIGGER shop.trg_orders_inserted ON shop.orders AFTER INSERT AS SET NOCOUNT ON",
            "CREATE SCHEMA stock",
            "CREATE TABLE stock.product (id int CONSTRAINT pk_product PRIMARY KEY, name varchar(50))",
            "CREATE TABLE stock.secret (id int CONSTRAINT pk_secret PRIMARY KEY, note varchar(100))",
            "CREATE ROLE shop_reader",
            "CREATE ROLE shop_writer",
            "CREATE ROLE shop_auditor",
            "CREATE LOGIN shop_clerk WITH PASSWORD = 'Kasse!Pass123', CHECK_POLICY = OFF",
            "CREATE USER shop_clerk FOR LOGIN shop_clerk",
            "CREATE USER shop_boss WITHOUT LOGIN",
            "CREATE LOGIN catalog_reader WITH PASSWORD = 'Katalog!Lesen123', CHECK_POLICY = OFF",
            "CREATE USER catalog_reader FOR LOGIN catalog_reader",
            "GRANT VIEW DEFINITION TO catalog_reader",
            "GRANT SELECT ON shop.customer TO shop_reader",
            "GRANT SELECT ON shop.orders TO shop_reader",
            "GRANT SELECT ON shop.v_customer_orders TO shop_reader",
            "GRANT SELECT ON stock.product TO shop_reader",
            "GRANT EXECUTE ON shop.order_count TO shop_reader",
            "GRANT INSERT ON shop.orders TO shop_writer",
            "GRANT UPDATE (qty) ON shop.orders TO shop_writer",
            "GRANT EXECUTE ON shop.place_order TO shop_writer",
            "GRANT SELECT ON stock.secret TO shop_auditor",
            "ALTER ROLE shop_reader ADD MEMBER shop_writer",
            "ALTER ROLE shop_writer ADD MEMBER shop_clerk",
            "ALTER ROLE shop_auditor ADD MEMBER shop_boss",
            "GRANT SELECT ON shop.v_customer_orders TO shop_clerk WITH GRANT OPTION");

    @Override
    void createShop() throws SQLException {
        try (Connection master = DriverManager.getConnection(MSSQL.getJdbcUrl(), MSSQL.getUsername(),
                MSSQL.getPassword())) {
            execute(master, List.of("CREATE DATABASE shopdb"));
        }
        try (Connection owner = DriverManager.getConnection(url(), MSSQL.getUsername(), MSSQL.getPassword())) {
            execute(owner, SHOP);
        }
    }

    private static String url() {
        return MSSQL.getJdbcUrl() + ";databaseName=shopdb";
    }

    @Override
    Connection catalogReader() throws SQLException {
        return DriverManager.getConnection(url(), "catalog_reader", "Katalog!Lesen123");
    }

    @Override
    Connection clerk() throws SQLException {
        return DriverManager.getConnection(url(), "shop_clerk", "Kasse!Pass123");
    }

    @Override
    String rightToReadTheDatabase() {
        return "VIEW DEFINITION on the database";
    }

    @Override
    String spelled(String name) {
        return name;
    }

    /**
     * Beyond the hidden table and parties, the clerk does not see a definition: a check or a trigger
     * without its definition is another one than the one with it, a routine or a view differs in its
     * body or query.
     */
    @Override
    List<String> expectedDifferences() {
        return concat(super.expectedDifferences(),
                "check constraint shop.shop.customer.ck_customer_email: only left",
                "check constraint shop.shop.customer.ck_customer_email: only right",
                "check constraint shop.shop.orders.ck_orders_qty: only left",
                "check constraint shop.shop.orders.ck_orders_qty: only right",
                "trigger shop.shop.trg_orders_inserted: only left",
                "trigger shop.shop.trg_orders_inserted: only right",
                "function shop.shop.order_count(integer): body differs",
                "procedure shop.shop.place_order(integer, integer, integer): body differs",
                "view shop.shop.v_customer_orders: query differs");
    }
}
