/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.daanse.cwm.model.daanse.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.Machine;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.ProviderConnection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Model;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Package;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Models;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Packages;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.ShortIds;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.PrivilegeStereotypes;
import org.eclipse.daanse.cwm.model.daanse.validation.CredentialRules;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.emf.ecore.xmi.XMLResource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.ocl.common.OCLConstants;
import org.eclipse.ocl.ecore.delegate.DelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomainFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The data source of a shop in Jena, in the four forms the server meets: a DuckDB file; a PostgreSQL server with a
 * user and an alias; test, production and a local file as three connections over one catalog; two relational catalogs
 * reached by two connections. Each model is built in Java, keeps the metamodel's constraints, the deployment rules and
 * the credential rules, goes through a resource and back, and is read back through {@link Deployments}.
 */
class DeploymentExamplesTest {

    private final Model file = Models.create("jena shop");
    private final Package database = Packages.create(file, "database");
    private final Model deployment = Models.create(file, "deployment");

    @BeforeAll
    static void oclDelegates() {
        OCLDelegateDomain.initialize(null);
        // outside Eclipse no plugin.xml registers the delegate domain; generated packages look it up globally
        DelegateDomain.Factory.Registry.INSTANCE.put(OCLConstants.OCL_DELEGATE_URI_LPG, new OCLDelegateDomainFactory());
    }

    @Test
    void aDuckDbFile() throws IOException {
        Catalog shop = catalog("shop");
        Schemas.create(shop, "main");
        Deployments.Deployment lokal = Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}");
        deployment.getOwnedElement().addAll(lokal.roots());

        assertThat(deployment.getOwnedElement()).as("machines").filteredOn(Machine.class::isInstance).hasSize(1);
        Deployments.Access access = keptAndReadBack("duckdb-file.xmi").get(0);
        assertThat(access.name()).as("name").isEqualTo("lokal");
        assertThat(access.dialect()).as("product").isEqualTo("duckdb");
        assertThat(access.url()).as("url").contains("jdbc:duckdb:${shop.duckdb}");
        assertThat(access.serverId()).as("server id").isEmpty();
        assertThat(access.user()).as("user").isEmpty();
        assertThat(access.dataManager().getPathname()).as("pathname").isEqualTo("${shop.duckdb}");
        assertThat(access.packages()).as("packages").extracting(p -> p.getName()).containsExactly("shop");
    }

    @Test
    void aPostgreSqlServerWithAUserAndAnAlias() throws IOException {
        Catalog shop = catalog("shop");
        Schema sales = Schemas.create(shop, "sales");
        Deployments.Deployment prod = Deployments.of("prod", shop, "postgresql",
                "jdbc:postgresql://${shop.host}:5432/shop");
        deployment.getOwnedElement().addAll(prod.roots());
        Deployments.credentialsAt(prod.connection(), "shop-prod");
        Stereotype databaseUser = PrivilegeStereotypes.create(PrivilegeStereotypes.DATABASE_USER);
        ResponsibleParty reader = Deployments.readAs(prod.connection(), "olap_reader", databaseUser);
        deployment.getOwnedElement().addAll(List.of(databaseUser, reader));
        Deployments.alias(prod.connection(), sales, "shop_sales");

        assertThat(deployment.getOwnedElement()).as("machines").filteredOn(Machine.class::isInstance).hasSize(2);
        Deployments.Access access = keptAndReadBack("postgresql-server.xmi").get(0);
        assertThat(access.name()).as("name").isEqualTo("prod");
        assertThat(access.dialect()).as("product").isEqualTo("postgresql");
        assertThat(access.url()).as("url").contains("jdbc:postgresql://${shop.host}:5432/shop");
        assertThat(access.serverId()).as("server id").contains("shop-prod");
        assertThat(access.user()).as("user").contains("olap_reader");
        assertThat(access.aliases().values()).as("aliases").containsExactly("shop_sales");
        assertThat(access.aliases().keySet()).as("aliased").extracting(p -> p.getName()).containsExactly("sales");
        assertThat(access.dataManager().getMachine().getHostName()).as("host").containsExactly("${shop.host}");
    }

    @Test
    void testProductionAndALocalFileOverOneCatalog() throws IOException {
        Catalog shop = catalog("shop");
        Schemas.create(shop, "sales");
        for (String[] way : List.of(new String[] { "prod", "postgresql", "jdbc:postgresql://${prod.host}:5432/shop" },
                new String[] { "test", "postgresql", "jdbc:postgresql://${test.host}:5432/shop" },
                new String[] { "lokal", "duckdb", "jdbc:duckdb:${shop.duckdb}" })) {
            deployment.getOwnedElement().addAll(Deployments.of(way[0], shop, way[1], way[2]).roots());
        }
        Deployments.credentialsAt(connection("prod"), "shop-prod");
        Deployments.credentialsAt(connection("test"), "shop-test");

        List<Deployments.Access> ways = keptAndReadBack("three-ways.xmi");
        assertThat(ways).as("connections").extracting(Deployments.Access::name).containsExactly("lokal", "prod",
                "test");
        assertThat(ways).as("one provider").extracting(a -> a.connection().getDataProvider()).containsOnly(
                ways.get(0).connection().getDataProvider());
        assertThat(ways).as("one catalog").allSatisfy(a -> assertThat(a.packages()).as("packages of %s", a.name())
                .extracting(p -> p.getName()).containsExactly("shop"));
        assertThat(Deployments.choose(ways, "test").serverId()).as("the chosen one").contains("shop-test");
        assertThat(ways).as("data managers").extracting(a -> a.dataManager().getMachine().getName())
                .containsExactly(Deployments.OLAP_SERVER, "prod.host", "test.host");
    }

    @Test
    void twoRelationalCatalogsReachedByTwoConnections() throws IOException {
        Catalog fileCatalog = catalog("shop");
        Schemas.create(fileCatalog, "main");
        Catalog serverCatalog = catalog("jena_shop");
        Schemas.create(serverCatalog, "public");
        deployment.getOwnedElement()
                .addAll(Deployments.of("lokal", fileCatalog, "duckdb", "jdbc:duckdb:${shop.duckdb}").roots());
        deployment.getOwnedElement().addAll(Deployments
                .of("prod", serverCatalog, "postgresql", "jdbc:postgresql://${shop.host}:5432/jena_shop").roots());

        List<Deployments.Access> ways = keptAndReadBack("two-catalogs.xmi");
        assertThat(ways).as("connections").extracting(Deployments.Access::name).containsExactly("lokal", "prod");
        assertThat(ways).as("catalogs").extracting(a -> a.packages().get(0).getName()).containsExactly("shop",
                "jena_shop");
        assertThat(Deployments.served(deployment, fileCatalog)).as("served from the file")
                .extracting(Deployments.Access::name).containsExactly("lokal");
        assertThat(Deployments.served(deployment, serverCatalog)).as("served from the server")
                .extracting(Deployments.Access::name).containsExactly("prod");
    }

    @Test
    void theExampleOfTheReadme() throws IOException {
        Catalog shop = catalog("shop");
        Schemas.create(shop, "sales");
        Deployments.Deployment prod = Deployments.of("prod", shop, "postgresql",
                "jdbc:postgresql://${shop.host}:5432/shop");
        deployment.getOwnedElement().addAll(prod.roots());
        deployment.getOwnedElement().addAll(
                Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}").roots());
        Deployments.credentialsAt(prod.connection(), "shop-prod");
        Stereotype databaseUser = PrivilegeStereotypes.create(PrivilegeStereotypes.DATABASE_USER);
        deployment.getOwnedElement().addAll(
                List.of(databaseUser, Deployments.readAs(prod.connection(), "olap_reader", databaseUser)));

        assertThat(keptAndReadBack("readme-example.xmi")).as("connections").extracting(Deployments.Access::name)
                .containsExactly("lokal", "prod");
    }

    /** A relational catalog of the database part, in the character set and collation of the shop's databases. */
    private Catalog catalog(String name) {
        Catalog catalog = Catalogs.create(database, name);
        catalog.setDefaultCharacterSetName("UTF8");
        catalog.setDefaultCollationName("de_DE.UTF-8");
        return catalog;
    }

    private ProviderConnection connection(String name) {
        return Deployments.connections(deployment).stream().filter(a -> name.equals(a.name())).findFirst()
                .orElseThrow().connection();
    }

    /**
     * Checks the model, writes it to a resource and reads it into a new one ({@code target/<name>} keeps the file),
     * and gives the connections of the read deployment.
     */
    private List<Deployments.Access> keptAndReadBack(String name) throws IOException {
        Diagnostic diagnostic = Diagnostician.INSTANCE.validate(file);
        assertThat(diagnostic.getSeverity()).as("constraints of the metamodel: %s", messages(diagnostic))
                .isEqualTo(Diagnostic.OK);
        assertThat(DeploymentValidator.check(file)).as("deployment rules").isEmpty();
        assertThat(CredentialRules.check(file)).as("credential rules").isEmpty();
        List<Deployments.Access> before = Deployments.connections(deployment);

        ResourceSet written = resourceSet();
        Resource resource = written.createResource(URI.createURI(name));
        resource.getContents().add(file);
        ShortIds.assign(resource);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        resource.save(out, Map.of(XMLResource.OPTION_ENCODING, "UTF-8"));
        Files.write(Path.of(System.getProperty("user.dir"), "target", name), out.toByteArray());

        Resource read = resourceSet().createResource(URI.createURI(name));
        read.load(new ByteArrayInputStream(out.toByteArray()), Map.of());
        Model again = (Model) read.getContents().get(0);
        EObject part = again.getOwnedElement().stream().filter(e -> "deployment".equals(e.getName())).findFirst()
                .orElseThrow();
        List<Deployments.Access> after = Deployments.connections(part);
        assertThat(after).as("connections read back").extracting(Deployments.Access::name)
                .containsExactlyElementsOf(before.stream().map(Deployments.Access::name).toList());
        for (int i = 0; i < after.size(); i++) {
            Deployments.Access a = after.get(i);
            Deployments.Access b = before.get(i);
            assertThat(List.of(a.dialect(), a.url(), a.serverId(), a.user(), a.aliases().values().stream()
                    .toList(), a.packages().stream().map(p -> p.getName()).toList(), a.readOnly()))
                    .as("%s read back", a.name()).isEqualTo(List.of(b.dialect(), b.url(), b.serverId(),
                            b.user(), b.aliases().values().stream().toList(),
                            b.packages().stream().map(p -> p.getName()).toList(), b.readOnly()));
        }
        assertThat(DeploymentValidator.check(again)).as("deployment rules read back").isEmpty();
        return after;
    }

    private static ResourceSet resourceSet() {
        ResourceSet rs = new ResourceSetImpl();
        rs.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        return rs;
    }

    private static List<String> messages(Diagnostic diagnostic) {
        List<String> messages = new ArrayList<>();
        if (diagnostic.getSeverity() != Diagnostic.OK && diagnostic.getChildren().isEmpty()) {
            messages.add(diagnostic.getMessage());
        }
        diagnostic.getChildren().forEach(child -> messages.addAll(messages(child)));
        return messages;
    }
}
