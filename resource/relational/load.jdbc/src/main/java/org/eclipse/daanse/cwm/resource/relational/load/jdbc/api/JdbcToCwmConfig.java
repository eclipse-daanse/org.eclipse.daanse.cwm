/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   SmartCity Jena - initial
 *   Stefan Bischof (bipolis.org) - initial
 */
package org.eclipse.daanse.cwm.resource.relational.load.jdbc.api;

import java.util.Objects;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.util.Descriptions;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.sql.jdbc.api.MetadataScope;

/**
 * What a {@link CwmLoader} reads and how it names it. Never changes; start from
 * {@link #defaults()} and derive with the {@code with} methods.
 *
 * <p>
 * {@link #scope()}, {@link #strictScope()} and {@link #parallelism()} say how the database is read, so
 * they count where the snapshot is taken, as {@code CwmJdbcImport.load} takes it. A {@link CwmLoader} given a snapshot
 * takes the scope from the snapshot, which says the scope it was asked for and the one it was read
 * in.
 * </p>
 *
 * @param catalogName the name of the catalog; {@code null} or blank: the name of the database product
 * @param selection   what is read, as {@link Selection} decides it on the catalog read: rules on schemas,
 *                    tables and views, on kinds such as indexes or privileges, on tagged values. Write rule
 *                    texts in the vocabulary of the model read, such as {@code RelationalRules.VOCABULARY}
 * @param commentType the {@code type} of the descriptions the comments of the database are read into
 * @param scope       from whose point of view the database is read: {@link MetadataScope#DATABASE}, the
 *                    whole database, or {@link MetadataScope#USER}, what the connected user may see
 * @param strictScope whether a connection that may not read in {@code scope} fails the read; without, it
 *                    is read in {@link MetadataScope#USER} as a whole, and the catalog says so
 * @param parallelism on how many connections at most the database is read at once, {@code 1} or more:
 *                    the steps that ask schema by schema or table by table ask on all of them, and the
 *                    catalog is the one a reading on one connection gives. More than one needs a source
 *                    of connections, such as a {@code DataSource}
 */
public record JdbcToCwmConfig(String catalogName, Selection selection, String commentType, MetadataScope scope,
        boolean strictScope, int parallelism) {

    public JdbcToCwmConfig {
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(commentType, "commentType");
        Objects.requireNonNull(scope, "scope");
        if (commentType.isBlank()) {
            throw new IllegalArgumentException("commentType must not be blank; leave comments out with !is:comment");
        }
        if (parallelism < 1) {
            throw new IllegalArgumentException("parallelism " + parallelism + " is less than 1");
        }
    }

    /**
     * A configuration read on one connection.
     *
     * @param catalogName the name of the catalog; {@code null} or blank: the name of the database product
     * @param selection   what is read
     * @param commentType the {@code type} of the descriptions the comments of the database are read into
     * @param scope       from whose point of view the database is read
     * @param strictScope whether a connection that may not read in {@code scope} fails the read
     */
    public JdbcToCwmConfig(String catalogName, Selection selection, String commentType, MetadataScope scope,
            boolean strictScope) {
        this(catalogName, selection, commentType, scope, strictScope, 1);
    }

    /**
     * A configuration read in {@link MetadataScope#DATABASE}, falling back where the connection may
     * not.
     *
     * @param catalogName the name of the catalog; {@code null} or blank: the name of the database product
     * @param selection   what is read
     * @param commentType the {@code type} of the descriptions the comments of the database are read into
     */
    public JdbcToCwmConfig(String catalogName, Selection selection, String commentType) {
        this(catalogName, selection, commentType, MetadataScope.DATABASE, false);
    }

    /**
     * The name of the database, everything, the comments as {@link Descriptions#JDBC_REMARKS}, the
     * whole database ({@link MetadataScope#DATABASE}) where the connection may read it and else what
     * the connected user may see.
     */
    public static JdbcToCwmConfig defaults() {
        return new JdbcToCwmConfig(null, Selection.all(), Descriptions.JDBC_REMARKS);
    }

    public JdbcToCwmConfig withCatalogName(String name) {
        return new JdbcToCwmConfig(name, selection, commentType, scope, strictScope, parallelism);
    }

    public JdbcToCwmConfig withSelection(Selection value) {
        return new JdbcToCwmConfig(catalogName, value, commentType, scope, strictScope, parallelism);
    }

    public JdbcToCwmConfig withCommentType(String type) {
        return new JdbcToCwmConfig(catalogName, selection, type, scope, strictScope, parallelism);
    }

    /**
     * This configuration reading the database in {@code value}: {@link MetadataScope#DATABASE}, the
     * whole database, which some databases allow only with a right, or {@link MetadataScope#USER}, what the
     * connected user may see.
     *
     * @param value the scope
     * @return the configuration with that scope
     */
    public JdbcToCwmConfig withScope(MetadataScope value) {
        return new JdbcToCwmConfig(catalogName, selection, commentType, value, strictScope, parallelism);
    }

    /**
     * This configuration failing ({@code true}) or falling back ({@code false}) where the connection
     * may not read in {@link #scope()}. Strict, the read fails before anything is read, with the
     * {@code MetadataScopeException} of the database service that names the right the connection
     * lacks.
     *
     * @param value whether the read fails where the connection may not read in {@link #scope()}
     * @return the configuration so strict
     */
    public JdbcToCwmConfig withStrictScope(boolean value) {
        return new JdbcToCwmConfig(catalogName, selection, commentType, scope, value, parallelism);
    }

    /**
     * This configuration reading on up to {@code value} connections at once.
     *
     * @param value how many connections at most, {@code 1} or more
     * @return the configuration with that parallelism
     * @throws IllegalArgumentException where {@code value} is less than {@code 1}
     */
    public JdbcToCwmConfig withParallelism(int value) {
        return new JdbcToCwmConfig(catalogName, selection, commentType, scope, strictScope, value);
    }
}
