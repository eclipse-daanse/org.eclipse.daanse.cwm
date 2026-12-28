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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.apache.maven.settings.Server;
import org.apache.maven.settings.Settings;
import org.h2.Driver;

import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.resolution.DependencyRequest;
import org.eclipse.aether.resolution.DependencyResult;
import org.eclipse.daanse.cwm.emf.standalone.impl.CwmPackages;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalNames;
import org.eclipse.emf.ecore.resource.Resource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The goal against an in-memory database, the way a build runs it: the Mojo is instantiated, its
 * parameters set as a POM or the command line sets them, and executed; the written XMI is loaded
 * again.
 */
class ImportJdbcMojoTest {

    private static final String URL = "jdbc:h2:mem:import;DB_CLOSE_DELAY=-1";

    private static Connection keepAlive;

    @BeforeAll
    static void database() throws Exception {
        keepAlive = DriverManager.getConnection(URL, "sa", "");
        try (Statement s = keepAlive.createStatement()) {
            s.execute("CREATE SCHEMA SHOP");
            s.execute("CREATE TABLE SHOP.CUSTOMER (ID BIGINT PRIMARY KEY, NAME VARCHAR(100) NOT NULL)");
            s.execute("CREATE TABLE SHOP.ORDERS (ID BIGINT PRIMARY KEY, CUSTOMER_ID BIGINT)");
            s.execute("CREATE TABLE SHOP.ORDERS_OLD (ID BIGINT)");
            s.execute("CREATE SCHEMA OTHER");
            s.execute("CREATE TABLE OTHER.T (ID BIGINT)");
        }
    }

    @Test
    void writesTheChosenSchemaAndTablesAsCatalogXmiWithReadableIds(@TempDir Path out) throws Exception {
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "catalogName", "shop");
        set(mojo, "selection", List.of("schema:SHOP", " !table:*_OLD "));

        mojo.execute();

        Path file = out.resolve("shop.xmi");
        assertThat(Files.readString(file)).contains("xmi:id=\"Table_shop.SHOP.CUSTOMER\"")
                .contains("xmi:id=\"Column_shop.SHOP.CUSTOMER.NAME\"").doesNotContain("ORDERS_OLD")
                .doesNotContain("OTHER");
        CwmPackages.registerKnown();
        Resource loaded = CwmPackages.load(CwmPackages.newResourceSet(), file);
        Catalog catalog = (Catalog) loaded.getContents().get(0);
        assertThat(catalog.getName()).isEqualTo("shop");
        assertThat(loaded.getEObject("Table_shop.SHOP.ORDERS")).isInstanceOf(Table.class);
    }

    @Test
    void severalConnectionsWriteTheFileOfOneAndLessThanOneFailsTheGoal(@TempDir Path out) throws Exception {
        ImportJdbcMojo mojo = mojo(out.resolve("one"));
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "catalogName", "shop");
        mojo.execute();
        ImportJdbcMojo several = mojo(out.resolve("several"));
        set(several, "user", "sa");
        set(several, "password", "");
        set(several, "catalogName", "shop");
        set(several, "parallelism", 3);
        several.execute();

        assertThat(Files.readString(out.resolve("several/shop.xmi")))
                .isEqualTo(Files.readString(out.resolve("one/shop.xmi")));
        set(several, "parallelism", 0);
        assertThatThrownBy(several::execute).isInstanceOf(MojoFailureException.class)
                .hasMessage("cwm-jdbc: parallelism 0 is less than 1");
    }

    @Test
    void ruleTextsSelectWhatIsRead_kindsInclusive(@TempDir Path out) throws Exception {
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "catalogName", "shop");
        set(mojo, "selection", List.of("table:SHOP.ORDERS", "!is:primaryKey"));

        mojo.execute();

        assertThat(Files.readString(out.resolve("shop.xmi"))).contains("xmi:id=\"Table_shop.SHOP.ORDERS\"")
                .doesNotContain("Table_shop.SHOP.CUSTOMER\"").doesNotContain("ORDERS_OLD")
                .doesNotContain("PrimaryKey");
    }

    @Test
    void aRuleThatMatchesNothingOrIsNoRuleFailsTheGoal(@TempDir Path out) throws Exception {
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "selection", List.of("schema:SHOP", "schema:shop"));

        assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("matches nothing").hasMessageContaining("schema:shop")
                .hasMessageNotContaining("schema:SHOP,");
        assertThat(out).isEmptyDirectory();

        set(mojo, "selection", List.of("schemas:SHOP"));
        assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("Unknown selector 'schemas'").hasMessageContaining("schema, stereotype");
    }

    @Test
    void theScopeIsReadAsConfiguredAndAnUnknownScopeFailsTheGoal(@TempDir Path out) throws Exception {
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "catalogName", "shop");
        set(mojo, "selection", List.of("schema:SHOP"));
        set(mojo, "scope", "user");
        set(mojo, "strictScope", true);

        mojo.execute();

        CwmPackages.registerKnown();
        Catalog catalog = (Catalog) CwmPackages.load(CwmPackages.newResourceSet(), out.resolve("shop.xmi"))
                .getContents().get(0);
        assertThat(TaggedValues.value(catalog, RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_USER);
        assertThat(TaggedValues.find(catalog, RelationalNames.REQUESTED_SCOPE_TAG)).isEmpty();
        assertThat(catalog.getOwnedElement()).isNotEmpty();

        set(mojo, "scope", "DATABASE");
        mojo.execute();
        catalog = (Catalog) CwmPackages.load(CwmPackages.newResourceSet(), out.resolve("shop.xmi")).getContents()
                .get(0);
        assertThat(TaggedValues.value(catalog, RelationalNames.SCOPE_TAG)).contains(RelationalNames.SCOPE_DATABASE);

        Files.delete(out.resolve("shop.xmi"));
        set(mojo, "scope", "users");
        assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("'users'").hasMessageContaining("database").hasMessageContaining("user");
        assertThat(out).isEmptyDirectory();
    }

    @Test
    void credentialsFromASettingsServerAndAChosenFileName(@TempDir Path out) throws Exception {
        Server server = new Server();
        server.setId("dev-db");
        server.setUsername("sa");
        server.setPassword("");
        Settings settings = new Settings();
        settings.addServer(server);
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "settings", settings);
        set(mojo, "serverId", "dev-db");
        set(mojo, "selection", List.of("schema:OTHER"));
        set(mojo, "fileName", "other.xmi");

        mojo.execute();

        assertThat(Files.readString(out.resolve("other.xmi"))).contains("name=\"T\"").doesNotContain("CUSTOMER");

        set(mojo, "serverId", "missing");
        assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class).hasMessageContaining("'missing'");
    }

    @Test
    void anUnreachableDatabaseFailsAndSkipDoesNothing(@TempDir Path out) throws Exception {
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "url", "jdbc:h2:file:" + out.resolve("absent/db") + ";IFEXISTS=TRUE");

        assertThatThrownBy(mojo::execute).isInstanceOf(MojoExecutionException.class).hasMessageContaining("absent");

        set(mojo, "skip", true);
        mojo.execute();
        assertThat(out).isEmptyDirectory();

    }

    @Test
    void theUrlIsShownWithoutUserAndParameters(@TempDir Path out) throws Exception {
        assertThat(AbstractJdbcMojo.shown("jdbc:postgresql://localhost:5432/shop")).isEqualTo(
                "jdbc:postgresql://localhost:5432/shop");
        assertThat(AbstractJdbcMojo.shown("jdbc:postgresql://db/shop?user=bob&password=secret")).isEqualTo(
                "jdbc:postgresql://db/shop");
        assertThat(AbstractJdbcMojo.shown("jdbc:mysql://bob:secret@db:3306/shop?useSSL=true")).isEqualTo(
                "jdbc:mysql://db:3306/shop");
        assertThat(AbstractJdbcMojo.shown("jdbc:sqlserver://db:1433;databaseName=shop;user=bob;password=secret"))
                .isEqualTo("jdbc:sqlserver://db:1433");
        assertThat(AbstractJdbcMojo.shown("jdbc:oracle:thin:bob/secret@//db:1521/shop")).isEqualTo(
                "jdbc:oracle:thin:@//db:1521/shop");
        assertThat(AbstractJdbcMojo.shown("jdbc:oracle:thin:bob/secret@db:1521:shop")).isEqualTo(
                "jdbc:oracle:thin:@db:1521:shop");
        assertThat(AbstractJdbcMojo.shown("jdbc:oracle:thin:@//db:1521/shop")).isEqualTo(
                "jdbc:oracle:thin:@//db:1521/shop");
        assertThat(AbstractJdbcMojo.shown("jdbc:h2:mem:shop;USER=bob@home;PASSWORD=secret")).isEqualTo(
                "jdbc:h2:mem:shop");

        List<String> info = new ArrayList<>();
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "url", URL + ";USER=sa;PASSWORD=");
        set(mojo, "selection", List.of("schema:OTHER"));
        mojo.setLog(new SystemStreamLog() {
            @Override
            public void info(CharSequence content) {
                info.add(content.toString());
            }
        });

        mojo.execute();

        assertThat(info).anySatisfy(line -> assertThat(line).contains(" of jdbc:h2:mem:import (scope "))
                .noneSatisfy(line -> assertThat(line).contains("PASSWORD"));

        set(mojo, "selection", List.of("schema:absent"));
        assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class)
                .hasMessageContaining("reading jdbc:h2:mem:import:").hasMessageNotContaining("PASSWORD");
    }

    @Test
    void withoutAProjectDirectoryNothingIsAttached(@TempDir Path out) throws Exception {
        MavenProject standalone = new MavenProject();
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "selection", List.of("schema:OTHER"));
        set(mojo, "fileName", "other.xmi");
        set(mojo, "attachResource", true);
        set(mojo, "project", standalone);

        mojo.execute();

        assertThat(out.resolve("other.xmi")).exists();
        assertThat(standalone.getResources()).isEmpty();

        MavenProject inADirectory = new MavenProject();
        inADirectory.setFile(out.resolve("pom.xml").toFile());
        set(mojo, "project", inADirectory);

        mojo.execute();

        assertThat(inADirectory.getResources()).extracting(r -> r.getDirectory())
                .containsExactly(out.toFile().getAbsolutePath());
    }

    @Test
    void driversGivenAsCoordinatesAreResolvedByMaven(@TempDir Path out) throws Exception {
        List<String> requested = new ArrayList<>();
        Path h2 = Path.of(Driver.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        ImportJdbcMojo mojo = mojo(out);
        set(mojo, "user", "sa");
        set(mojo, "password", "");
        set(mojo, "selection", List.of("schema:OTHER"));
        set(mojo, "fileName", "other.xmi");
        set(mojo, "drivers", List.of(" com.h2database:h2:2.2.224 "));
        set(mojo, "repositorySession", proxy(RepositorySystemSession.class, (m, a) -> null));
        set(mojo, "repositorySystem", proxy(RepositorySystem.class, (m, args) -> {
            if (!m.getName().equals("resolveDependencies")) {
                return null;
            }
            DependencyRequest request = (DependencyRequest) args[1];
            request.getCollectRequest().getDependencies().forEach(d -> requested.add(d.getArtifact().toString()));
            ArtifactResult jar = new ArtifactResult(new ArtifactRequest());
            jar.setArtifact(new DefaultArtifact("com.h2database:h2:2.2.224").setFile(h2.toFile()));
            DependencyResult result = new DependencyResult(request);
            result.setArtifactResults(List.of(jar));
            return result;
        }));

        mojo.execute();

        assertThat(requested).containsExactly("com.h2database:h2:jar:2.2.224");
        assertThat(out.resolve("other.xmi")).exists();

        set(mojo, "drivers", List.of("h2"));
        assertThatThrownBy(mojo::execute).isInstanceOf(MojoFailureException.class).hasMessageContaining("'h2'");
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, BiFunction<Method, Object[], Object> answer) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type },
                (p, m, args) -> answer.apply(m, args));
    }

    private static ImportJdbcMojo mojo(Path out) throws ReflectiveOperationException {
        ImportJdbcMojo mojo = new ImportJdbcMojo();
        set(mojo, "url", URL);
        set(mojo, "outputDirectory", out.toFile());
        return mojo;
    }

    /** Sets a parameter of the goal, declared by its class or by the class the goals share. */
    static void set(Object target, String field, Object value) throws ReflectiveOperationException {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field f = type.getDeclaredField(field);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException notHere) {
                // declared further up
            }
        }
        throw new NoSuchFieldException(field);
    }
}
