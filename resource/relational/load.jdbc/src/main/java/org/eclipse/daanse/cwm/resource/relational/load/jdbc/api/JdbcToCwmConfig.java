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
 * {@link #scope()} and {@link #strictScope()} say how the database is read, so they count where the
 * snapshot is taken, as {@code CwmJdbcImport.load} takes it. A {@link CwmLoader} given a snapshot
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
 */
public record JdbcToCwmConfig(String catalogName, Selection selection, String commentType, MetadataScope scope,
        boolean strictScope) {

    public JdbcToCwmConfig {
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(commentType, "commentType");
        Objects.requireNonNull(scope, "scope");
        if (commentType.isBlank()) {
            throw new IllegalArgumentException("commentType must not be blank; leave comments out with !is:comment");
        }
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
        return new JdbcToCwmConfig(name, selection, commentType, scope, strictScope);
    }

    public JdbcToCwmConfig withSelection(Selection value) {
        return new JdbcToCwmConfig(catalogName, value, commentType, scope, strictScope);
    }

    public JdbcToCwmConfig withCommentType(String type) {
        return new JdbcToCwmConfig(catalogName, selection, type, scope, strictScope);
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
        return new JdbcToCwmConfig(catalogName, selection, commentType, value, strictScope);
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
        return new JdbcToCwmConfig(catalogName, selection, commentType, scope, value);
    }
}
