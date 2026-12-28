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

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import javax.sql.DataSource;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.RuleVocabulary;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.UnmatchedRulesException;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.PrivilegeRules;
import org.eclipse.daanse.cwm.resource.relational.ddl.render.Dialects;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.internal.CwmLoaderImpl;
import org.eclipse.daanse.cwm.resource.relational.load.privilege.internal.PrivilegeLoaderImpl;
import org.eclipse.daanse.sql.jdbc.api.MetadataProvider;
import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.eclipse.daanse.sql.jdbc.api.MetadataProviders;
import org.eclipse.daanse.sql.jdbc.api.MetadataScopeException;
import org.eclipse.daanse.sql.jdbc.api.SchemaFilter;
import org.eclipse.daanse.sql.jdbc.api.meta.MetaInfo;
import org.eclipse.daanse.sql.jdbc.api.meta.StructureInfo;
import org.eclipse.daanse.sql.jdbc.impl.DatabaseServiceImpl;
import org.eclipse.daanse.sql.jdbc.record.meta.MetaInfoRecord;
import org.eclipse.daanse.sql.jdbc.record.meta.StructureInfoRecord;

/**
 * Loads a live database into a CWM relational {@code Catalog}: connect, take one JDBC metadata
 * snapshot with the metadata provider of the database product (or the generic JDBC reading when
 * there is none), run the {@code CwmLoader} on it for the structure, with the
 * {@code PrivilegeLoader} as its part for roles, users and their privileges, and cut the catalog to
 * the selection of the configuration. These are the steps of the Maven goal
 * {@code cwm-jdbc:import}, for use from Java; {@code CwmPackages.save} of {@code emf/standalone.impl}
 * writes the catalog, {@link CwmJdbcExport} takes the way back:
 *
 * <pre>{@code
 * JdbcToCwmConfig config = JdbcToCwmConfig.defaults().withCatalogName("shop")
 *         .withSelection(CwmJdbcImport.selection(List.of("schema:sales", "!table:tmp_*", "is:role")));
 * Catalog catalog = CwmJdbcImport.load("jdbc:postgresql://localhost:5432/shop", "reader", "secret", null,
 *         getClass().getClassLoader(), config);
 * CwmPackages.save(Path.of("target/generated-cwm", CwmJdbcImport.fileName(catalog)), List.of(catalog));
 * }</pre>
 *
 * <p>Inside OSGi the {@code CwmLoader} and {@code PrivilegeLoader} services are the entry; this
 * class wires by hand what the service registry wires there.</p>
 *
 * <p>The metadata provider of a database comes from its module, {@link Dialects#module(String)},
 * through {@link MetadataProviders}; without that module on the class path the import reads the
 * JDBC metadata alone, in scope {@code USER}, and warns, naming the module.</p>
 *
 * <p>The import logs each of its steps at INFO: the snapshot through SLF4J, the catalog built from
 * it through {@link System.Logger}. An application that logs through SLF4J takes both into one
 * output with {@code org.slf4j:slf4j-jdk-platform-logging} on its class path.</p>
 */
public final class CwmJdbcImport {

    private static final Logger LOGGER = System.getLogger(CwmJdbcImport.class.getName());

    private CwmJdbcImport() {
    }

    /**
     * The catalog of the database at {@code url}, as {@link #load(Connection, JdbcToCwmConfig)}
     * gives it: connects as {@link Connections#connect(String, String, String, String, ClassLoader)}
     * does, loads, and closes the connection. With a {@link JdbcToCwmConfig#parallelism()} above one
     * the further connections are opened the same way; an in-memory database without name, which is
     * a database of its own for each connection ({@link Connections#privateToEachConnection}), is
     * read on one.
     */
    public static Catalog load(String url, String user, String password, String driverClass, ClassLoader loader,
            JdbcToCwmConfig config) throws SQLException {
        JdbcToCwmConfig settings = config == null ? JdbcToCwmConfig.defaults() : config;
        if (settings.parallelism() > 1 && Connections.privateToEachConnection(url)) {
            LOGGER.log(Level.INFO, "{0} is a database of its own for each connection: read on one", url);
            settings = settings.withParallelism(1);
        }
        try (Connection connection = Connections.connect(url, user, password, driverClass, loader)) {
            return load(connection, Connections.dataSource(url, user, password, driverClass, loader), settings);
        }
    }

    /**
     * The catalog of the database behind {@code dataSource}, as
     * {@link #load(Connection, JdbcToCwmConfig)} gives it: for a configured {@code DataSource}
     * (a pool, an OSGi service, a remote DuckDB that attaches its server on connect) where a URL is
     * not enough. The connection is closed afterwards. With a {@link JdbcToCwmConfig#parallelism()}
     * above one the further connections come from {@code dataSource} too, opened when needed and
     * closed afterwards: a pool must give that many at once, and each must reach the same database.
     */
    public static Catalog load(DataSource dataSource, JdbcToCwmConfig config) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return load(connection, dataSource, config);
        }
    }

    /** The file name of the catalog's XMI: its name with {@code .xmi}, {@code catalog.xmi} without name. */
    public static String fileName(Catalog catalog) {
        String name = catalog.getName();
        return (name == null || name.isBlank() ? "catalog" : name) + ".xmi";
    }

    /**
     * The catalog of the database behind {@code connection}, as {@code config} selects it
     * ({@code null}: everything). The catalog also owns the database's roles and users
     * ({@code businessinformation::ResponsibleParty}, marked by the stereotypes {@code databaseRole}
     * and {@code databaseUser}, which it owns too) with their table, column, routine and role
     * privileges on the loaded elements, as far as the selection holds them: an include rule on
     * schemas does not reach them, {@code is:role} does. How many privileges a database reports
     * depends on its metadata provider.
     *
     * <p>
     * The database is read in the scope of the configuration, {@link JdbcToCwmConfig#scope()}: the
     * whole database ({@code DATABASE}) or what the connected user may see ({@code USER}). A
     * connection that may not read the whole database, asked for it, is read as its user sees the
     * database, as a whole; with {@link JdbcToCwmConfig#strictScope()} the read fails instead,
     * before anything is read. The catalog says the scope it was read in, as the tagged value
     * {@code RelationalNames.SCOPE_TAG}, and the scope asked for where the two differ, as
     * {@code RelationalNames.REQUESTED_SCOPE_TAG}. A database without a metadata provider, one no
     * module knows or one whose module is not on the class path, is read through the JDBC metadata,
     * which show what the connected user sees: its catalog says {@code USER}, and {@code DATABASE}
     * as the scope asked for where it was. A warning names the missing module, or, where
     * {@code DATABASE} was asked for, says that there is none; a strict read in scope
     * {@code DATABASE} fails instead, saying the same.
     * </p>
     * <p>
     * Read on {@code connection} alone: a {@link JdbcToCwmConfig#parallelism()} above one needs a
     * source of further connections, {@link #load(DataSource, JdbcToCwmConfig)}.
     * </p>
     * <p>
     * A schema the selection leaves out as a whole is not read at all: one an exclude rule matches
     * ({@code !schema:SYS}, {@code !is:systemSchema}), or, where all include rules are bound to
     * schemas, one none of them names. The catalog is the one a reading of everything would give.
     * </p>
     *
     * <pre>{@code
     * Catalog all = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults().withCatalogName("shop")
     *         .withScope(MetadataScope.DATABASE).withStrictScope(true));
     * Catalog mine = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults().withCatalogName("shop")
     *         .withScope(MetadataScope.USER));
     * }</pre>
     *
     * @throws UnmatchedRulesException when an include rule matches nothing in the database
     * @throws MetadataScopeException  when the configuration is strict and the connection may not read
     *                                 in its scope; it names the right the connection lacks, the
     *                                 missing provider module, or that the database has none
     */
    public static Catalog load(Connection connection, JdbcToCwmConfig config) throws SQLException {
        return load(connection, null, config);
    }

    /** As {@link #load(Connection, JdbcToCwmConfig)}, on further connections of {@code further}. */
    private static Catalog load(Connection connection, DataSource further, JdbcToCwmConfig config)
            throws SQLException {
        JdbcToCwmConfig settings = config == null ? JdbcToCwmConfig.defaults() : config;
        boolean logged = LOGGER.isLoggable(Level.INFO);
        DatabaseServiceImpl service = new DatabaseServiceImpl();
        Optional<MetadataProvider> provider = MetadataProviders.forConnection(connection, settings.scope());
        if (provider.isEmpty()) {
            providerMissing(connection, settings);
        }
        if (logged) {
            LOGGER.log(Level.INFO,
                    "Importing catalog {0} in scope {1}{2} with {3}, {4,number,#} selection rules, on up to "
                            + "{5,number,#} connections",
                    settings.catalogName() == null ? "(named by the database)" : settings.catalogName(),
                    settings.scope(), settings.strictScope() ? " strictly" : "",
                    provider.map(p -> p.getClass().getSimpleName()).orElse("the JDBC metadata alone"),
                    settings.selection().includes().size() + settings.selection().excludes().size(),
                    further == null || provider.isEmpty() ? 1 : settings.parallelism());
        }
        if (settings.parallelism() > 1 && (further == null || provider.isEmpty())) {
            LOGGER.log(Level.WARNING, "parallelism {0,number,#} not used: read on one connection, {1}",
                    settings.parallelism(), further == null ? "there is no source of further connections"
                            : "as the JDBC metadata alone are");
        }
        CwmLoaderImpl loader = new CwmLoaderImpl(List.of(new PrivilegeLoaderImpl()));
        SchemaFilter selected = loader.schemaFilter(settings, connection.getMetaData().getDatabaseProductName());
        Set<String> notRead = new TreeSet<>();
        SchemaFilter schemas = !logged || selected == SchemaFilter.EVERY_SCHEMA ? selected : (name, system) -> {
            boolean reads = selected.reads(name, system);
            if (!reads) {
                notRead.add(name);
            }
            return reads;
        };
        MetaInfo info = provider.isPresent()
                ? service.createMetaInfo(connection, provider.get(), settings.strictScope(), schemas, further,
                        settings.parallelism())
                : askedFor(service.createMetaInfo(connection, schemas), settings.scope());
        if (logged) {
            StructureInfo structure = info.structureInfo();
            LOGGER.log(Level.INFO, "snapshot read in scope {0}, asked for {1}", structure.scope(),
                    structure.requestedScope());
            if (selected != SchemaFilter.EVERY_SCHEMA) {
                LOGGER.log(Level.INFO, "{0,number,#} schemas not read, the selection leaves them out", notRead.size());
                LOGGER.log(Level.DEBUG, "schemas not read: {0}", notRead);
            }
        }
        Catalog catalog = loader.load(info, settings);
        LOGGER.log(Level.INFO, "Imported catalog {0}", catalog.getName());
        return catalog;
    }

    /**
     * Fails a strict read in scope {@code DATABASE}, naming the missing module or that there is none;
     * otherwise warns, naming the module, and for a database no module knows only where
     * {@code DATABASE} was asked for.
     */
    private static void providerMissing(Connection connection, JdbcToCwmConfig settings) throws SQLException {
        boolean whole = settings.scope() == MetadataScope.DATABASE;
        boolean strict = settings.strictScope() && whole;
        if (!strict && !LOGGER.isLoggable(Level.WARNING)) {
            return;
        }
        DatabaseMetaData metaData = connection.getMetaData();
        String product = metaData.getDatabaseProductName();
        Optional<String> module = providerModule(metaData);
        if (strict) {
            throw new MetadataScopeException(product, MetadataScope.DATABASE, MetadataScope.USER,
                    module.map(m -> "the metadata provider of " + m + " on the class path")
                            .orElse("a metadata provider, and there is none for " + product));
        }
        if (module.isPresent()) {
            LOGGER.log(Level.WARNING,
                    "no metadata provider for {0}: add {1}; reading the JDBC metadata alone, in scope USER",
                    product, module.get());
        } else if (whole) {
            LOGGER.log(Level.WARNING, "no metadata provider for {0}; reading the JDBC metadata alone, in scope USER",
                    product);
        }
    }

    /** By product name and URL; empty for a database no module knows. */
    static Optional<String> providerModule(DatabaseMetaData metaData) throws SQLException {
        return Dialects.forProduct(metaData.getDatabaseProductName(), metaData.getURL()).map(Dialects::module);
    }

    /**
     * {@code info}, asked for {@code requested}: a snapshot read through the JDBC metadata alone knows
     * the scope it was read in, {@code USER}, not the one the configuration asked for.
     */
    private static MetaInfo askedFor(MetaInfo info, MetadataScope requested) {
        StructureInfo s = info.structureInfo();
        if (s.requestedScope() == requested) {
            return info;
        }
        StructureInfo structure = new StructureInfoRecord(s.catalogs(), s.schemas(), s.tables(), s.columns(),
                s.importedKeys(), s.primaryKeys(), s.triggers(), s.sequences(), s.checkConstraints(),
                s.uniqueConstraints(), s.userDefinedTypes(), s.viewDefinitions(), s.procedures(), s.functions(),
                s.materializedViews(), s.partitions(), s.tablePrivileges(), s.columnPrivileges(),
                s.objectPrivileges(), s.roleMemberships(), s.principals(), s.synonyms(), requested, s.scope(),
                s.systemSchemas());
        return new MetaInfoRecord(info.databaseInfo(), structure, info.identifierInfo(), info.typeInfos(),
                info.indexInfos());
    }

    /**
     * The words a selection of an imported catalog is written in: those of the relational model,
     * the business information and the privileges, {@link PrivilegeRules#VOCABULARY}.
     */
    public static RuleVocabulary vocabulary() {
        return PrivilegeRules.VOCABULARY;
    }

    /**
     * The selection the rule texts {@code rules} describe in {@link #vocabulary()}, one rule per
     * text or line: {@code schema:sales}, {@code !table:tmp_*}, {@code !is:privilege}.
     *
     * @throws IllegalArgumentException for a rule the vocabulary does not know
     */
    public static Selection selection(List<String> rules) {
        return Selection.parse(vocabulary(), rules == null ? List.of() : rules);
    }
}
