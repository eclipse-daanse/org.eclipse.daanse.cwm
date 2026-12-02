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
import java.util.Locale;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The shop in PostgreSQL, created and read as a whole by the container's user, which owns it. A
 * role that may log in is a user, one that may not a role. The trigger runs a function of its own,
 * named for it ({@code trg_orders_inserted_fn}); the catalog holds that function as the body of the
 * trigger, not as a routine of the schema.
 *
 * <p>
 * A role sees the objects of a schema only with {@code USAGE} on the schema, which the readers and
 * the auditors get. The system catalog shows every user every schema, object, role and grant: the
 * clerk, asked for the whole database, reads it, strictly or not.
 * </p>
 */
@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlLoadTest extends WholeDatabaseContract {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static final List<String> SHOP = List.of(
            "CREATE SCHEMA shop",
            """
            CREATE TABLE shop.customer (
                id integer CONSTRAINT pk_customer PRIMARY KEY,
                email varchar(100) NOT NULL CONSTRAINT uc_customer_email UNIQUE,
                name varchar(50),
                CONSTRAINT ck_customer_email CHECK (email LIKE '%@%'))""",
            """
            CREATE TABLE shop.orders (
                id integer CONSTRAINT pk_orders PRIMARY KEY,
                customer_id integer NOT NULL CONSTRAINT fk_orders_customer REFERENCES shop.customer (id),
                qty integer NOT NULL CONSTRAINT ck_orders_qty CHECK (qty > 0),
                total numeric(10, 2))""",
            "CREATE INDEX idx_orders_customer ON shop.orders (customer_id)",
            """
            CREATE VIEW shop.v_customer_orders AS
                SELECT c.name, o.qty, o.total FROM shop.customer c JOIN shop.orders o ON o.customer_id = c.id""",
            """
            CREATE FUNCTION shop.order_count(p_customer integer) RETURNS bigint LANGUAGE sql AS $$
                SELECT count(*) FROM shop.orders WHERE customer_id = p_customer
            $$""",
            """
            CREATE PROCEDURE shop.place_order(p_id integer, p_customer integer, p_qty integer) LANGUAGE sql AS $$
                INSERT INTO shop.orders (id, customer_id, qty) VALUES (p_id, p_customer, p_qty)
            $$""",
            """
            CREATE FUNCTION shop.trg_orders_inserted_fn() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN
                RETURN NULL;
            END
            $$""",
            """
            CREATE TRIGGER trg_orders_inserted AFTER INSERT ON shop.orders
                FOR EACH ROW EXECUTE FUNCTION shop.trg_orders_inserted_fn()""",
            "CREATE SCHEMA stock",
            "CREATE TABLE stock.product (id integer CONSTRAINT pk_product PRIMARY KEY, name varchar(50))",
            "CREATE TABLE stock.secret (id integer CONSTRAINT pk_secret PRIMARY KEY, note varchar(100))",
            "CREATE ROLE shop_reader",
            "CREATE ROLE shop_writer",
            "CREATE ROLE shop_auditor",
            "CREATE ROLE shop_clerk LOGIN PASSWORD 'clerk'",
            "CREATE ROLE shop_boss LOGIN PASSWORD 'boss'",
            "GRANT USAGE ON SCHEMA shop, stock TO shop_reader",
            "GRANT USAGE ON SCHEMA stock TO shop_auditor",
            "GRANT SELECT ON shop.customer, shop.orders, shop.v_customer_orders, stock.product TO shop_reader",
            "GRANT EXECUTE ON FUNCTION shop.order_count(integer) TO shop_reader",
            "GRANT INSERT ON shop.orders TO shop_writer",
            "GRANT UPDATE (qty) ON shop.orders TO shop_writer",
            "GRANT EXECUTE ON PROCEDURE shop.place_order(integer, integer, integer) TO shop_writer",
            "GRANT SELECT ON stock.secret TO shop_auditor",
            "GRANT shop_reader TO shop_writer",
            "GRANT shop_writer TO shop_clerk",
            "GRANT shop_auditor TO shop_boss",
            "GRANT SELECT ON shop.v_customer_orders TO shop_clerk WITH GRANT OPTION");

    @Override
    void createShop() throws SQLException {
        try (Connection owner = owner()) {
            execute(owner, SHOP);
        }
    }

    /** The user of the container, which creates the shop and owns it. */
    private static Connection owner() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    @Override
    Connection catalogReader() throws SQLException {
        return owner();
    }

    @Override
    Connection clerk() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), "shop_clerk", "clerk");
    }

    @Override
    String spelled(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** PostgreSQL shows every user the whole catalog. */
    @Override
    boolean everyReaderMayReadTheDatabase() {
        return true;
    }
}
