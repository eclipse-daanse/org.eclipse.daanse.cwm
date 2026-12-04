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

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.UnmatchedRulesException;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.sql.jdbc.api.SchemaFilter;
import org.eclipse.daanse.sql.jdbc.api.meta.MetaInfo;

/**
 * Builds a CWM relational {@link Catalog} from a JDBC {@link MetaInfo} snapshot,
 * the inverse of DDL generation; the {@link CatalogPartLoader}s add what lies
 * beyond the structure. Registered as an OSGi service.
 *
 * <p>
 * The catalog holds what {@link JdbcToCwmConfig#selection()} selects, as
 * {@code Selections.copy} would cut the catalog of the whole database: the
 * selected elements, their owners as containers, what they need (the SQL types
 * of their columns), with the consequences of the relational model and of the
 * parts for what is left out. What the selection excludes is not read at all:
 * a schema or table it excludes, or a whole kind ({@link Selection#excludesKind}).
 * </p>
 *
 * <p>
 * A table of a database without schemas is put into a schema without name. A
 * materialized view is a {@code View}, read-only and tagged
 * {@code RelationalRules.MATERIALIZED_TAG}; a system or temporary table says so
 * in {@code Table.isSystem} and {@code Table.isTemporary}. A trigger of several
 * events is one {@code Trigger} per event, named {@code <trigger>_<EVENT>}; an
 * Oracle compound trigger stays one, tagged {@code RelationalRules.COMPOUND_TAG}
 * with its events.
 * </p>
 *
 * <p>
 * The catalog says from whose point of view the snapshot was read: the tagged
 * value {@code RelationalNames.SCOPE_TAG} holds the scope it was read in,
 * {@code DATABASE} or {@code USER}, and {@code RelationalNames.REQUESTED_SCOPE_TAG}
 * the scope it was asked for where the two differ. The scope is chosen where the
 * snapshot is taken, by the metadata provider of the scope
 * ({@code MetadataProviders.forConnection(connection, scope)}) and
 * {@code DatabaseService.createMetaInfo(connection, provider, strict)}. A snapshot
 * read through the JDBC metadata alone ({@code createMetaInfo(connection)}) says
 * {@code USER}; one that names no scope is tagged so too.
 * </p>
 */
public interface CwmLoader {

    /**
     * Loads {@code info} into a new {@link Catalog} as {@code config} says
     * ({@code null}: {@link JdbcToCwmConfig#defaults()}).
     *
     * @throws UnmatchedRulesException when an include rule of the selection matches
     *                                 nothing in the database, usually a mistyped name
     */
    Catalog load(MetaInfo info, JdbcToCwmConfig config);

    /**
     * The schemas of which a load with {@code config} may keep something, for a snapshot that reads no
     * other ({@code SnapshotBuilder.createMetaInfo(connection, provider, strict, schemas)}). It rejects
     * a schema the selection leaves out as a whole: one an exclude rule matches, or, where there are
     * include rules, one none of them selects or can reach anything in. The catalog of the decision is
     * named as {@link #load} names it, by {@code config}, else by the database product. A catalog
     * loaded from a snapshot read with this filter is the one loaded from a snapshot of everything.
     * The default implementation reads every schema.
     *
     * @param databaseProductName the name the database gives its product, as
     *                            {@code DatabaseMetaData.getDatabaseProductName()} reports it
     */
    default SchemaFilter schemaFilter(JdbcToCwmConfig config, String databaseProductName) {
        return SchemaFilter.EVERY_SCHEMA;
    }
}
