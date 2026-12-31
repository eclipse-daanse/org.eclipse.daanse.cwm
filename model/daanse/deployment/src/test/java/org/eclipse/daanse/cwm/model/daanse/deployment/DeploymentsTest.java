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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.Component;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.Machine;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.PackageUsage;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Model;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Package;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.TaggedValue;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Models;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Packages;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.PrivilegeStereotypes;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Test;

/** The database of a shop in Jena, reached in the ways the helper builds. */
class DeploymentsTest {

    private final Model file = Models.create("jena shop");
    private final Package database = Packages.create(file, "database");
    private final Catalog shop = Catalogs.create(database, "shop");
    private final Schema sales = Schemas.create(shop, "sales");
    private final Model deployment = Models.create(file, "deployment");

    private Deployments.Deployment added(Deployments.Deployment made) {
        deployment.getOwnedElement().addAll(made.roots());
        return made;
    }

    @Test
    void aDuckDbFileIsOnTheServersMachine() {
        Deployments.Deployment duck = added(Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}"));

        assertThat(duck.roots()).as("roots").extracting(e -> e.getName())
                .containsExactly(Deployments.OLAP_SERVER, Deployments.JDBC, "duckdb",
                        DeploymentStereotypes.JDBC_CONNECTION);
        assertThat(duck.provider().getName()).as("provider").isEqualTo(Deployments.JDBC);
        assertThat(duck.provider().getComponent().getName()).as("component of the provider")
                .isEqualTo(Deployments.JDBC);
        assertThat(duck.provider().getDataPackage()).as("data packages of the provider").isEmpty();
        assertThat(duck.dataManager().getMachine()).as("machine of the data manager")
                .isSameAs(duck.provider().getMachine());
        assertThat(duck.dataManager().getName()).as("name of the data manager").isEqualTo("shop");
        assertThat(duck.dataManager().getComponent().getName()).as("product").isEqualTo("duckdb");
        assertThat(duck.dataManager().getPathname()).as("pathname").isEqualTo("${shop.duckdb}");
        assertThat(duck.dataManager().isIsCaseSensitive()).as("case sensitive").isFalse();
        assertThat(duck.dataManager().getDataPackage()).as("data packages").containsExactly(shop);
        assertThat(duck.connection().getName()).as("connection").isEqualTo("lokal");
        assertThat(duck.connection().isIsReadOnly()).as("read only").isTrue();
        assertThat(TaggedValues.value(duck.connection(), Deployments.URL)).as("url")
                .contains("jdbc:duckdb:${shop.duckdb}");
    }

    /** The stereotype states the form: what it extends, the tag it requires, what the optional tag holds. */
    @Test
    void everyConnectionCarriesTheOneStereotypeThatRequiresItsUrl() {
        Deployments.Deployment lokal = added(Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}"));
        Deployments.Deployment prod = added(
                Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://${shop.host}:5432/shop"));

        List<Stereotype> stereotypes = deployment.getOwnedElement().stream().filter(Stereotype.class::isInstance)
                .map(Stereotype.class::cast).toList();
        assertThat(stereotypes).as("stereotypes of the part").singleElement().satisfies(stereotype -> {
            assertThat(stereotype.getName()).as("name").isEqualTo("jdbcConnection");
            assertThat(stereotype.getBaseClass()).as("base class")
                    .isEqualTo(prod.connection().eClass().getName());
            assertThat(stereotype.getExtendedElement()).as("extended").containsExactlyInAnyOrder(lokal.connection(),
                    prod.connection());
            assertThat(stereotype.getRequiredTag()).as("required tags").extracting(TaggedValue::getTag)
                    .containsExactly(Deployments.URL);
            assertThat(stereotype.getStereotypeConstraint()).as("what is said of the optional tag").singleElement()
                    .satisfies(constraint -> {
                        assertThat(constraint.getName()).as("the tag").isEqualTo(Deployments.SERVER_ID);
                        assertThat(constraint.getBody().getBody()).as("the words").contains(Deployments.SERVER_ID);
                    });
        });
        assertThat(DeploymentStereotypes.isJdbcConnection(prod.connection())).as("prod is a JDBC connection").isTrue();
    }

    @Test
    void aServerIsOnTheMachineOfItsHost() {
        Deployments.Deployment pg = added(
                Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://${shop.host}:5432/shop"));

        Machine host = pg.dataManager().getMachine();
        assertThat(host).as("machine of the data manager").isNotSameAs(pg.provider().getMachine());
        assertThat(host.getName()).as("name of the machine").isEqualTo("shop.host");
        assertThat(host.getHostName()).as("host name").containsExactly("${shop.host}");
        assertThat(pg.dataManager().getPathname()).as("pathname").isEmpty();
        assertThat(pg.dataManager().isIsCaseSensitive()).as("case sensitive").isTrue();
        assertThat(host.getNamespace()).as("owner of the machine").isSameAs(deployment);
    }

    @Test
    void anAliasOfTheProductNamesTheComponentByTheId() {
        Deployments.Deployment pg = added(
                Deployments.of("prod", shop, "Postgres", "jdbc:postgresql://db1.jena.test:5432/shop"));
        assertThat(pg.dataManager().getComponent().getName()).as("product").isEqualTo("postgresql");
        assertThatThrownBy(() -> Deployments.of("other", shop, "informix", "jdbc:informix-sqli://db1:1526/shop"))
                .as("an unknown product").isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("informix").hasMessageContaining("postgresql");
    }

    @Test
    void severalCallsOverOneCatalogAreConnectionsOfOneProvider() {
        Deployments.Deployment prod = added(
                Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://${prod.host}:5432/shop"));
        Deployments.Deployment test = added(
                Deployments.of("test", shop, "postgresql", "jdbc:postgresql://${test.host}:5432/shop"));
        Deployments.Deployment lokal = added(
                Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}"));
        Deployments.Deployment again = added(
                Deployments.of("prod-2", shop, "postgresql", "jdbc:postgresql://${prod.host}:6432/shop"));

        assertThat(List.of(test, lokal, again)).as("providers").allSatisfy(
                d -> assertThat(d.provider()).as("provider of %s", d.connection().getName()).isSameAs(prod.provider()));
        assertThat(prod.provider().getResourceConnection()).as("connections").extracting(c -> c.getName())
                .containsExactlyInAnyOrder("prod", "test", "lokal", "prod-2");
        assertThat(List.of(test, lokal, again)).as("later roots").allSatisfy(
                d -> assertThat(d.roots()).as("roots of %s", d.connection().getName()).isEmpty());
        assertThat(again.dataManager().getMachine()).as("machine of the same host")
                .isSameAs(prod.dataManager().getMachine());
        assertThat(test.dataManager().getMachine()).as("machine of another host")
                .isNotSameAs(prod.dataManager().getMachine());
        assertThat(test.dataManager().getComponent()).as("component of the same product")
                .isSameAs(prod.dataManager().getComponent());
        assertThat(deployment.getOwnedElement()).as("the part").extracting(e -> e.getName())
                .containsExactlyInAnyOrder(Deployments.OLAP_SERVER, Deployments.JDBC, "prod.host", "postgresql",
                        DeploymentStereotypes.JDBC_CONNECTION, "test.host", "duckdb");
        assertThat(deployment.getOwnedElement()).filteredOn(Component.class::isInstance).as("components")
                .hasSize(3);
        assertThatThrownBy(() -> Deployments.of("prod", shop, "duckdb", "jdbc:duckdb:")).as("a second prod")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("prod");
    }

    @Test
    void callsOverTheRootsOfADeploymentNoResourceHoldsAreConnectionsOfOneProvider() {
        Catalog unheld = Catalogs.create("harbour");
        List<EObject> roots = new ArrayList<>();
        Deployments.Deployment kiel = Deployments.of("kiel", unheld, "duckdb", "jdbc:duckdb:${kiel.duckdb}", roots);
        roots.addAll(kiel.roots());
        Deployments.Deployment rostock = Deployments.of("rostock", unheld, "postgresql",
                "jdbc:postgresql://${rostock.host}:5432/harbour", roots);
        roots.addAll(rostock.roots());

        assertThat(unheld.eResource()).as("resource of the catalog").isNull();
        assertThat(rostock.provider()).as("provider of the second call").isSameAs(kiel.provider());
        assertThat(kiel.provider().getResourceConnection()).as("connections").extracting(c -> c.getName())
                .containsExactly("kiel", "rostock");
        assertThat(rostock.roots()).as("roots of the second call").extracting(e -> e.getName())
                .containsExactly("rostock.host", "postgresql");
        assertThat(roots).filteredOn(Component.class::isInstance).as("components")
                .extracting(e -> ((Component) e).getName()).containsExactly(Deployments.JDBC, "duckdb", "postgresql");
        assertThatThrownBy(() -> Deployments.of("kiel", unheld, "duckdb", "jdbc:duckdb:", roots))
                .as("a second kiel over the same roots").isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kiel");
        Deployments.Deployment apart = Deployments.of("kiel", unheld, "duckdb", "jdbc:duckdb:", List.of());
        assertThat(apart.provider()).as("provider over no roots").isNotSameAs(kiel.provider());
    }

    @Test
    void aLoginIsTakenWhereTheDatabaseIsReachedOverTheNetwork() {
        Map<String, Boolean> takes = Map.of("jdbc:duckdb:${kiel.duckdb}", false, "jdbc:duckdb:", false,
                "jdbc:h2:mem:shop", false, "jdbc:sqlite:/srv/shop.db", false, "jdbc:derby:/srv/shop;create=true", false,
                "jdbc:h2:tcp://${h2.host}:9092/~/shop", true, "jdbc:postgresql://db1.jena.test:5432/shop", true,
                "jdbc:postgresql:shop", true, "jdbc:sqlserver://db2.jena.test;databaseName=shop", true);
        takes.forEach((url, login) -> assertThat(Deployments.takesLogin(url.split(":")[1], url))
                .as("a login at %s", url).isEqualTo(login));
        assertThatThrownBy(() -> Deployments.takesLogin("informix", "jdbc:informix-sqli://db1:1526/shop"))
                .as("an unknown product").isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("informix");
    }

    @Test
    void whereAUrlLeads() {
        Map<String, String> hosts = Map.of("jdbc:postgresql://db1.jena.test:5432/shop", "db1.jena.test",
                "jdbc:sqlserver://db2.jena.test;databaseName=shop", "db2.jena.test",
                "jdbc:oracle:thin:@//db3.jena.test:1521/shop", "db3.jena.test",
                "jdbc:oracle:thin:@db4.jena.test:1521:shop", "db4.jena.test",
                "jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=TCP)(HOST=db5.jena.test)(PORT=1521)))",
                "db5.jena.test", "jdbc:mysql://[fd00::5]:3306/shop", "[fd00::5]",
                "jdbc:h2:tcp://${h2.host}:9092/~/shop", "${h2.host}",
                "jdbc:postgresql://${shop.host}:${shop.port}/shop", "${shop.host}",
                "jdbc:clickhouse://ch.jena.test:8123/shop", "ch.jena.test");
        hosts.forEach((url, host) -> assertThat(Deployments.host(url)).as("host of %s", url).isEqualTo(host));
        for (String url : List.of("jdbc:duckdb:/srv/shop.duckdb", "jdbc:h2:mem:shop", "jdbc:sqlite::memory:",
                "jdbc:derby:/srv/shop;create=true", "jdbc:duckdb:")) {
            assertThat(Deployments.host(url)).as("host of %s", url).isNull();
        }
        Map<String, String> files = Map.of("jdbc:duckdb:/srv/shop.duckdb", "/srv/shop.duckdb",
                "jdbc:duckdb:", Deployments.IN_MEMORY,
                "jdbc:duckdb::memory:", Deployments.IN_MEMORY,
                "jdbc:h2:mem:shop", Deployments.IN_MEMORY,
                "jdbc:h2:file:/srv/shop;MODE=PostgreSQL", "/srv/shop",
                "jdbc:sqlite:/srv/shop.db", "/srv/shop.db",
                "jdbc:derby:/srv/shop;create=true", "/srv/shop",
                "jdbc:derby:memory:shop", Deployments.IN_MEMORY);
        files.forEach((url, pathname) -> assertThat(Deployments.where(Deployments.dialectId(url.split(":")[1])
                .orElseThrow(), url)).as("where %s leads", url).isEqualTo(new Deployments.Where(null, pathname)));
        assertThat(Deployments.where("postgresql", "jdbc:postgresql:shop")).as("a server on the server's machine")
                .isEqualTo(new Deployments.Where(null, ""));
        assertThatThrownBy(() -> Deployments.of("whole", shop, "postgresql", "${shop.url}"))
                .as("a stand-in for the whole URL").isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("jdbc:");
    }

    @Test
    void theServerIdTheUserAndTheAlias() {
        Deployments.Deployment pg = added(
                Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://${shop.host}:5432/shop"));
        Deployments.credentialsAt(pg.connection(), "shop-prod");
        Stereotype databaseUser = PrivilegeStereotypes.create(PrivilegeStereotypes.DATABASE_USER);
        ResponsibleParty reader = Deployments.readAs(pg.connection(), "olap_reader", databaseUser);
        PackageUsage alias = Deployments.alias(pg.connection(), sales, "shop_sales");
        deployment.getOwnedElement().addAll(List.of(databaseUser, reader));

        assertThat(reader.getResponsibility()).as("responsibility").isEqualTo(Deployments.READS);
        assertThat(reader.getModelElement()).as("what the party is responsible for").containsExactly(pg.connection());
        assertThat(databaseUser.getExtendedElement()).as("marked").containsExactly(reader);
        assertThat(alias.getClient()).as("client of the alias").containsExactly(pg.connection());
        assertThat(alias.getSupplier()).as("supplier of the alias").containsExactly(sales);
        assertThat(alias.getNamespace()).as("owner of the alias").isSameAs(pg.provider());

        Deployments.Access access = Deployments.served(deployment, shop).get(0);
        assertThat(access.name()).as("name").isEqualTo("prod");
        assertThat(access.dialect()).as("product").isEqualTo("postgresql");
        assertThat(access.url()).as("url").contains("jdbc:postgresql://${shop.host}:5432/shop");
        assertThat(access.serverId()).as("server id").contains("shop-prod");
        assertThat(access.user()).as("user").contains("olap_reader");
        assertThat(access.aliases()).as("aliases").containsExactly(Map.entry(sales, "shop_sales"));
        assertThat(access.packages()).as("packages").containsExactly(shop);
        assertThat(access.readOnly()).as("read only").isTrue();
        assertThat(access.dataManager()).as("data manager").isSameAs(pg.dataManager());
        assertThatThrownBy(() -> Deployments.readAs(pg.connection(), "other", PrivilegeStereotypes.create("guardRole")))
                .as("another marker").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anExistingPartyIsLinkedNotCopied() {
        Deployments.Deployment pg = added(Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://db1/shop"));
        ResponsibleParty privilegeParty = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        privilegeParty.setName("olap_reader");
        privilegeParty.setResponsibility("reads the sales schema");
        Deployments.readAs(pg.connection(), privilegeParty);
        Deployments.readAs(pg.connection(), privilegeParty);
        assertThat(privilegeParty.getModelElement()).as("linked once").containsExactly(pg.connection());
        assertThat(privilegeParty.getResponsibility()).as("responsibility kept").isEqualTo("reads the sales schema");
    }

    @Test
    void theUserMayLiveInAnotherPartOfTheModel() {
        Deployments.Deployment pg = added(Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://db1/shop"));
        Package privileges = Packages.create(file, "privileges");
        Stereotype databaseUser = PrivilegeStereotypes.create(PrivilegeStereotypes.DATABASE_USER);
        ResponsibleParty reader = Deployments.readAs(pg.connection(), "olap_reader", databaseUser);
        privileges.getOwnedElement().addAll(List.of(databaseUser, reader));
        assertThat(Deployments.connections(deployment)).as("connections of the part").singleElement()
                .satisfies(a -> assertThat(a.user()).as("user").contains("olap_reader"));
    }

    @Test
    void theServerChoosesByName() {
        added(Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://${prod.host}/shop"));
        added(Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}"));
        List<Deployments.Access> both = Deployments.served(deployment, sales);
        assertThat(both).as("connections, by name").extracting(Deployments.Access::name)
                .containsExactly("lokal", "prod");
        assertThat(Deployments.choose(both, "prod").dialect()).as("chosen product").isEqualTo("postgresql");
        assertThatThrownBy(() -> Deployments.choose(both, null)).as("no choice among two")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lokal, prod");
        assertThatThrownBy(() -> Deployments.choose(both, "test")).as("an unknown name")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("test")
                .hasMessageContaining("lokal, prod");
        assertThat(Deployments.choose(both.subList(0, 1), " ").name()).as("the only one").isEqualTo("lokal");
        assertThatThrownBy(() -> Deployments.choose(List.of(), null)).as("none")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theIdOfAProduct() {
        assertThat(Deployments.dialectId("postgresql")).as("an id").contains("postgresql");
        assertThat(Deployments.dialectId(" MSSQL ")).as("an alias").contains("sqlserver");
        assertThat(Deployments.dialectId("postgres")).as("the name the engine gives").contains("postgresql");
        assertThat(Deployments.dialectId("ansi")).as("no database").isEmpty();
        assertThat(Deployments.dialectId(null)).as("none").isEmpty();
        assertThat(Deployments.DIALECT_ALIASES.values()).as("ids of the aliases")
                .allSatisfy(id -> assertThat(Deployments.DIALECTS).as("id %s", id).contains(id));
    }
}
