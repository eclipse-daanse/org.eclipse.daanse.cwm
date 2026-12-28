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

import java.sql.Connection;
import java.sql.Driver;
import java.io.PrintWriter;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Locale;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import javax.sql.DataSource;

/**
 * Opens a JDBC connection by URL, for {@link CwmJdbcImport}, {@link CwmJdbcExport} and every program
 * that starts from a URL rather than a {@code DataSource}.
 */
public final class Connections {

    /** The URLs of an in-memory database without name: H2, DuckDB, SQLite. */
    private static final Pattern PRIVATE_IN_MEMORY = Pattern
            .compile("jdbc:(h2:mem:(;.*)?|duckdb:(:memory:)?(\\?.*)?|sqlite:(:memory:)?)");

    private Connections() {
    }

    /**
     * Opens a connection to {@code url} with the drivers this class sees, as
     * {@link #connect(String, String, String, String, ClassLoader)} does without a driver class.
     */
    public static Connection connect(String url, String user, String password) throws SQLException {
        return connect(url, user, password, null, null);
    }

    /**
     * Opens a connection to {@code url}. The driver is taken from {@code loader}: the class
     * {@code driverClass} when given, otherwise the first {@link Driver} service there that accepts
     * the URL, finally {@link DriverManager}. Looking in {@code loader} first matters where the
     * driver is not on the class path of {@link DriverManager}, as for a driver that comes as a
     * dependency of a Maven plugin.
     *
     * @param user        {@code null} for a URL that carries the credentials, or none needed
     * @param password    {@code null} when there is none
     * @param driverClass {@code null} or blank: the driver that accepts the URL
     * @param loader      {@code null}: the class loader of this class
     * @throws SQLException when the driver class cannot be loaded, naming it; when no driver accepts
     *                      the URL ({@code No suitable driver found for …}); as the driver fails to
     *                      connect
     */
    public static Connection connect(String url, String user, String password, String driverClass,
            ClassLoader loader) throws SQLException {
        if (url == null || url.isBlank()) {
            throw new SQLException("no JDBC URL given");
        }
        Properties props = new Properties();
        if (user != null) {
            props.setProperty("user", user);
        }
        if (password != null) {
            props.setProperty("password", password);
        }
        Driver driver = driver(url, driverClass, loader == null ? Connections.class.getClassLoader() : loader);
        if (driver != null) {
            Connection c = driver.connect(url, props);
            if (c != null) {
                return c;
            }
        }
        return DriverManager.getConnection(url, props);
    }

    /**
     * The connections {@link #connect(String, String, String, String, ClassLoader)} opens, as a
     * {@code DataSource}: each {@link DataSource#getConnection()} opens a new one, unpooled.
     *
     * @param user        {@code null} for a URL that carries the credentials, or none needed
     * @param password    {@code null} when there is none
     * @param driverClass {@code null} or blank: the driver that accepts the URL
     * @param loader      {@code null}: the class loader of this class
     */
    public static DataSource dataSource(String url, String user, String password, String driverClass,
            ClassLoader loader) {
        return new UrlDataSource(url, user, password, driverClass, loader);
    }

    /**
     * Whether each connection to {@code url} opens a database of its own, an in-memory database
     * without name ({@code jdbc:h2:mem:}, {@code jdbc:duckdb:}, {@code jdbc:sqlite::memory:}), so
     * that a second connection does not see what the first holds.
     */
    public static boolean privateToEachConnection(String url) {
        return url != null && PRIVATE_IN_MEMORY.matcher(url.trim().toLowerCase(Locale.ROOT)).matches();
    }

    private static Driver driver(String url, String driverClass, ClassLoader loader) throws SQLException {
        if (driverClass != null && !driverClass.isBlank()) {
            try {
                return (Driver) Class.forName(driverClass.trim(), true, loader).getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | ClassCastException | LinkageError e) {
                throw new SQLException("JDBC driver " + driverClass + " is not available: " + e, e);
            }
        }
        for (Driver d : ServiceLoader.load(Driver.class, loader)) {
            if (d.acceptsURL(url)) {
                return d;
            }
        }
        return null;
    }

    /** Opens a connection on each call, as {@link Connections#connect} does. */
    private record UrlDataSource(String url, String user, String password, String driverClass, ClassLoader loader)
            implements DataSource {

        @Override
        public Connection getConnection() throws SQLException {
            return connect(url, user, password, driverClass, loader);
        }

        @Override
        public Connection getConnection(String username, String pass) throws SQLException {
            return connect(url, username, pass, driverClass, loader);
        }

        @Override
        public PrintWriter getLogWriter() {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) {
        }

        @Override
        public void setLoginTimeout(int seconds) {
        }

        @Override
        public int getLoginTimeout() {
            return 0;
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("not a wrapper of " + iface.getName());
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }

        @Override
        public String toString() {
            return "DataSource of " + url;
        }
    }
}
