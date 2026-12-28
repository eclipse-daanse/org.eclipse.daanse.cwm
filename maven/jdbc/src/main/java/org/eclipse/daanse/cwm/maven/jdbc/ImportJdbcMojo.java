/*********************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 **********************************************************************/
package org.eclipse.daanse.cwm.maven.jdbc;

import java.io.File;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;

import org.apache.maven.model.Resource;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.eclipse.daanse.cwm.emf.standalone.impl.CwmPackages;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.UnmatchedRulesException;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalNames;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.cwm.resource.relational.jdbc.standalone.CwmJdbcImport;
import org.eclipse.daanse.sql.jdbc.api.MetadataScope;
import org.eclipse.daanse.sql.jdbc.api.MetadataScopeException;

/**
 * Reads the structure of a live database over JDBC and writes it as a CWM relational catalog
 * XMI: schemas, tables, columns with their SQL types, primary and unique keys, check constraints,
 * foreign keys, indexes, views, triggers and procedures, column and table comments as
 * descriptions, the roles, users and their privileges; what of it, the rules of
 * {@link #selection} say. Every element gets a readable {@code xmi:id} built from its name path,
 * so mapping files can refer to it. The import itself is {@link CwmJdbcImport}; this goal parses
 * the rules, takes the credentials from {@code settings.xml} and provides the driver.
 *
 * <p>Runs without a project as well ({@code mvn …:import -Dcwm-jdbc.url=…}); the JDBC driver comes
 * as a dependency of the plugin declaration or, on the command line, as Maven coordinates in
 * {@code drivers}.</p>
 */
@Mojo(name = "import", defaultPhase = LifecyclePhase.GENERATE_RESOURCES, requiresProject = false, threadSafe = true)
public class ImportJdbcMojo extends AbstractJdbcMojo {

    /** The name of the CWM catalog; unset: the name the database reports. */
    @Parameter(property = "cwm-jdbc.catalogName")
    private String catalogName;

    /**
     * The rules that say what is read, one per entry, {@code <selector>:<pattern>}; a leading
     * {@code !} leaves out what the rule matches. Without rules everything is read, roles, users
     * and privileges included. The words are those of {@link CwmJdbcImport#vocabulary()}:
     * {@code schema:sales}, {@code table:sales.order*}, {@code view:v_*}, {@code name:tmp_*},
     * {@code is:constraint}, {@code is:index}, {@code is:role}, {@code !is:privilege}, ... An
     * include rule that matches nothing fails the goal.
     */
    @Parameter(property = "cwm-jdbc.selection")
    private List<String> selection;

    /**
     * From whose point of view the database is read: {@code database}, the whole database, every
     * schema, object, role, membership and grant, which most databases allow only with a right
     * (Oracle {@code SELECT_CATALOG_ROLE}, SQL Server {@code VIEW DEFINITION}, MySQL
     * {@code SELECT, SHOW VIEW, TRIGGER ON *.*}, MariaDB these and {@code EXECUTE}); or
     * {@code user}, what the connected user may see. A connection that may not read the whole
     * database is read as its user sees it, unless {@link #strictScope}, and so is a database without
     * a metadata provider of its own. The catalog says the scope it was read in in its tagged value
     * {@code daanse.jdbc.scope}.
     */
    @Parameter(property = "cwm-jdbc.scope", defaultValue = "database")
    private String scope;

    /**
     * Fail the goal, before anything is read, where the connection may not read in {@link #scope},
     * naming the right it lacks or that the database has no metadata provider, instead of reading
     * what its user may see.
     */
    @Parameter(property = "cwm-jdbc.strictScope", defaultValue = "false")
    private boolean strictScope;

    /**
     * On how many connections at most the database is read at once: the steps that ask schema by
     * schema or table by table, the columns, keys, indexes, routines and grants of each schema, ask on
     * all of them, and the catalog is the one a reading on one connection gives. The further
     * connections are opened like the first, when needed, and closed afterwards; where the database
     * allows fewer, the reading goes on with those it opened. An in-memory database without name is
     * read on one.
     */
    @Parameter(property = "cwm-jdbc.parallelism", defaultValue = "1")
    private int parallelism = 1;

    /** Where the XMI is written. */
    @Parameter(property = "cwm-jdbc.outputDirectory", defaultValue = "${project.build.directory}/generated-cwm")
    private File outputDirectory;

    /** File name of the XMI; default: the catalog name with the extension {@code .xmi}. */
    @Parameter(property = "cwm-jdbc.fileName")
    private String fileName;

    /**
     * Add {@link #outputDirectory} as a resource directory, so the XMI lands in the jar; without a
     * project nothing is attached.
     */
    @Parameter(property = "cwm-jdbc.attachResource", defaultValue = "true")
    private boolean attachResource;

    @Override
    protected void run() throws MojoExecutionException, MojoFailureException {
        Login login = login();
        if (parallelism < 1) {
            throw new MojoFailureException("cwm-jdbc: parallelism " + parallelism + " is less than 1");
        }
        JdbcToCwmConfig config = JdbcToCwmConfig.defaults().withCatalogName(catalogName)
                .withSelection(rules(selection)).withScope(scope(scope)).withStrictScope(strictScope)
                .withParallelism(parallelism);
        Catalog catalog;
        try (URLClassLoader driverLoader = driverLoader()) {
            catalog = CwmJdbcImport.load(url, login.user(), login.password(), driverClass, driverLoader, config);
        } catch (UnmatchedRulesException e) {
            throw new MojoFailureException("cwm-jdbc: reading " + shownUrl() + ": " + e.getMessage(), e);
        } catch (MetadataScopeException e) {
            throw new MojoFailureException("cwm-jdbc: reading " + shownUrl() + ": " + e.getMessage(), e);
        } catch (SQLException e) {
            throw new MojoExecutionException("cwm-jdbc: cannot read " + shownUrl() + ": " + e.getMessage(), e);
        } catch (IOException e) {
            throw new MojoExecutionException("cwm-jdbc: " + e.getMessage(), e);
        }
        Path file = outputDirectory.toPath()
                .resolve(fileName != null && !fileName.isBlank() ? fileName.trim() : CwmJdbcImport.fileName(catalog));
        try {
            CwmPackages.save(file, List.of(catalog));
        } catch (RuntimeException e) {
            throw new MojoExecutionException("cwm-jdbc: cannot write " + file + ": " + e.getMessage(), e);
        }
        String read = TaggedValues.value(catalog, RelationalNames.SCOPE_TAG).orElse("?");
        String asked = TaggedValues.value(catalog, RelationalNames.REQUESTED_SCOPE_TAG)
                .map(requested -> ", asked for " + requested).orElse("");
        getLog().info("cwm-jdbc: wrote catalog " + catalog.getName() + " of " + shownUrl() + " (scope " + read
                + asked + ") to " + file);
        // on the command line without a POM there is a project, but no directory to attach to
        if (attachResource && project != null && project.getBasedir() != null) {
            Resource resource = new Resource();
            resource.setDirectory(outputDirectory.getAbsolutePath());
            project.addResource(resource);
        }
    }

    /** The scope {@code value} names, {@code database} or {@code user} in any case. */
    private static MetadataScope scope(String value) throws MojoFailureException {
        String name = value == null || value.isBlank() ? "database" : value.trim();
        for (MetadataScope known : MetadataScope.values()) {
            if (known.name().equalsIgnoreCase(name)) {
                return known;
            }
        }
        throw new MojoFailureException("cwm-jdbc: scope '" + value + "' is neither database nor user");
    }
}
