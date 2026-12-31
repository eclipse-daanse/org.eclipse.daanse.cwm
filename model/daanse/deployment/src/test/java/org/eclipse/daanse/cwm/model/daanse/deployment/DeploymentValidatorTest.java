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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.eclipse.daanse.cwm.model.daanse.validation.CredentialRules;
import org.eclipse.daanse.cwm.model.daanse.validation.Finding.Severity;
import org.eclipse.daanse.cwm.model.daanse.validation.Finding;
import org.eclipse.daanse.cwm.model.daanse.validation.Rule;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.DataManager;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.PackageUsage;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.ProviderConnection;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.SoftwaredeploymentFactory;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.CoreFactory;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Model;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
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
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.util.Diagnostician;
import org.eclipse.ocl.common.OCLConstants;
import org.eclipse.ocl.ecore.delegate.DelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomainFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A shop in Jena whose catalog is served by PostgreSQL at {@code ${shop.host}}, read as {@code olap_reader} under the
 * server id {@code shop-prod}, and by a DuckDB file {@code ${shop.duckdb}}. Each test breaks the model in one place.
 */
class DeploymentValidatorTest {

    private final Model file = Models.create("jena shop");
    private final Package database = Packages.create(file, "database");
    private final Catalog shop = Catalogs.create(database, "shop");
    private final Schema sales = Schemas.create(shop, "sales");
    private final Model deployment = Models.create(file, "deployment");
    private final Deployments.Deployment prod;
    private final Deployments.Deployment lokal;
    private final Stereotype databaseUser = PrivilegeStereotypes.create(PrivilegeStereotypes.DATABASE_USER);
    private final ResponsibleParty reader;
    private final PackageUsage alias;

    DeploymentValidatorTest() {
        prod = Deployments.of("prod", shop, "postgresql", "jdbc:postgresql://${shop.host}:5432/shop");
        deployment.getOwnedElement().addAll(prod.roots());
        lokal = Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}");
        deployment.getOwnedElement().addAll(lokal.roots());
        Deployments.credentialsAt(prod.connection(), "shop-prod");
        reader = Deployments.readAs(prod.connection(), "olap_reader", databaseUser);
        deployment.getOwnedElement().addAll(List.of(databaseUser, reader));
        alias = Deployments.alias(prod.connection(), sales, "shop_sales");
    }

    @BeforeAll
    static void oclDelegates() {
        OCLDelegateDomain.initialize(null);
        // outside Eclipse no plugin.xml registers the delegate domain; generated packages look it up globally
        DelegateDomain.Factory.Registry.INSTANCE.put(OCLConstants.OCL_DELEGATE_URI_LPG, new OCLDelegateDomainFactory());
    }

    private List<String> findings() {
        return DeploymentValidator.check(file).stream().map(f -> f.rule() + ":" + f.severity()).toList();
    }

    private Finding only(String rule) {
        List<Finding> findings = DeploymentValidator.check(file);
        assertThat(findings).as("findings").extracting(Finding::rule).containsExactly(rule);
        return findings.get(0);
    }

    @Test
    void theModelKeepsEveryRule() {
        assertThat(DeploymentValidator.check(file)).as("findings").isEmpty();
        assertThat(DeploymentValidator.validate(file)).as("errors").isEmpty();
        Map<String, String> values = Map.of("shop.host", "db1.jena.test", "shop.duckdb", "/srv/shop.duckdb");
        assertThat(DeploymentValidator.check(file, name -> Optional.ofNullable(values.get(name))))
                .as("findings with the values").isEmpty();
    }

    @Test
    void d1AConnectionHasItsProviderAndItsDataManager() {
        prod.connection().setDataManager(null);
        Finding finding = only("D1");
        assertThat(finding.element()).as("element").isSameAs(prod.connection());
        assertThat(finding.id()).as("id").isEqualTo("deployment/D1");
        assertThat(finding.severity()).as("severity").isEqualTo(Severity.ERROR);
        assertThat(finding.message()).as("message").contains("prod").contains("data manager");

        prod.connection().setDataManager(prod.dataManager());
        ProviderConnection stray = SoftwaredeploymentFactory.eINSTANCE.createProviderConnection();
        stray.setName("stray");
        stray.setIsReadOnly(true);
        stray.setDataManager(prod.dataManager());
        deployment.getOwnedElement().add(stray);
        assertThat(findings()).as("a connection outside a provider").containsExactlyInAnyOrder("D1:ERROR",
                "D13:WARNING");
    }

    @Test
    void aConnectionToItsOwnProviderIsTheMetamodelsC82() {
        assertThat(Diagnostician.INSTANCE.validate(prod.connection()).getSeverity()).as("C-8-2 kept")
                .isEqualTo(Diagnostic.OK);
        prod.connection().setDataManager(prod.provider());
        Diagnostic c82 = Diagnostician.INSTANCE.validate(prod.connection());
        assertThat(c82.getSeverity()).as("C-8-2 broken").isEqualTo(Diagnostic.ERROR);
        assertThat(c82.getChildren()).as("constraint").extracting(Diagnostic::getMessage)
                .anySatisfy(m -> assertThat(m).as("message").contains("ProviderConnectionSelfReference"));
        assertThat(findings()).as("the provider is no data manager of a product")
                .containsExactlyInAnyOrder("D2:ERROR", "D4:ERROR");
    }

    @Test
    void d2TheDataManagerHoldsADataPackage() {
        prod.dataManager().getDataPackage().clear();
        assertThat(only("D2").element()).as("element").isSameAs(prod.dataManager());
    }

    @Test
    void d3TheProviderHoldsNoDataPackage() {
        prod.provider().getDataPackage().add(shop);
        assertThat(only("D3").element()).as("element").isSameAs(prod.provider());
    }

    @Test
    void d4TheComponentNamesAKnownProduct() {
        prod.dataManager().getComponent().setName("postgres");
        Finding ofAnAlias = only("D4");
        assertThat(ofAnAlias.message()).as("message for an alias").contains("postgres").contains("id postgresql");
        prod.dataManager().getComponent().setName("informix");
        assertThat(only("D4").message()).as("message for an unknown product").contains("informix")
                .contains("sqlite");
        prod.dataManager().getComponent().setName("postgresql");
        prod.dataManager().setComponent(null);
        assertThat(only("D4").element()).as("element without a component").isSameAs(prod.dataManager());
    }

    @Test
    void d5TheConnectionsOfAProviderHaveTheirOwnNames() {
        lokal.connection().setName("prod");
        Finding twice = only("D5");
        assertThat(twice.element()).as("element").isSameAs(prod.provider());
        assertThat(twice.message()).as("message").contains("2 connections named prod");
        lokal.connection().setName(" ");
        assertThat(only("D5").message()).as("message for a blank name").contains("without a name");
    }

    @Test
    void d6AConnectionHasOneUrl() {
        TaggedValue second = CoreFactory.eINSTANCE.createTaggedValue();
        second.setTag(Deployments.URL);
        second.setValue("jdbc:duckdb:${shop.duckdb}");
        prod.connection().getTaggedValue().add(second);
        Finding two = only("D6");
        assertThat(two.severity()).as("severity of two").isEqualTo(Severity.ERROR);
        assertThat(two.element()).as("element").isSameAs(prod.connection());
        assertThat(two.message()).as("message").contains("2 tags url").doesNotContain("shop.duckdb");
        assertThat(Deployments.connections(deployment)).filteredOn(access -> "prod".equals(access.name()))
                .as("the connection as the server reads it").singleElement()
                .satisfies(access -> assertThat(access.url()).as("no URL among two").isEmpty());
    }

    /** A connection without a URL is a warning of its own rule: D6 holds its errors only. */
    @Test
    void d13AConnectionWithoutAUrlIsAWarningOfItsOwn() {
        prod.connection().getTaggedValue().removeIf(tagged -> Deployments.URL.equals(tagged.getTag()));
        Finding none = only("D13");
        assertThat(none.severity()).as("severity of none").isEqualTo(Severity.WARNING);
        assertThat(none.element()).as("element").isSameAs(prod.connection());
        assertThat(none.message()).as("message").contains("no tag url");
        assertThat(DeploymentValidator.validate(file)).as("errors without a URL").isEmpty();
        TaggedValues.set(prod.connection(), Deployments.URL, " ");
        only("D13");
    }

    @Test
    void d15AConnectionWithAUrlCarriesTheStereotype() {
        Stereotype jdbcConnection = prod.roots().stream().filter(Stereotype.class::isInstance)
                .map(Stereotype.class::cast).findFirst().orElseThrow();
        jdbcConnection.getExtendedElement().remove(lokal.connection());
        Finding unmarked = only("D15");
        assertThat(unmarked.severity()).as("severity").isEqualTo(Severity.WARNING);
        assertThat(unmarked.element()).as("element").isSameAs(lokal.connection());
        assertThat(unmarked.message()).as("message").contains("lokal").contains("jdbcConnection");
    }

    /** The parts of a deployment no model holds are checked as one: each alone does not know the others. */
    @Test
    void thePartsOfADeploymentAreCheckedTogether() {
        Catalog unheld = Catalogs.create("harbour");
        List<ModelElement> parts = Deployments.of("kiel", unheld, "duckdb", "jdbc:duckdb:/srv/kiel.duckdb").roots();
        assertThat(DeploymentValidator.checkAll(parts)).as("the parts together").isEmpty();
        assertThat(parts.stream().flatMap(part -> DeploymentValidator.check(part).stream()).map(Finding::rule))
                .as("each part alone").containsExactly("D15");
    }

    @Test
    void d16TheMachineAndThePathnameAgreeWithTheUrl() {
        TaggedValues.set(prod.connection(), Deployments.URL, "jdbc:postgresql://db1.jena.test:5432/shop");
        prod.dataManager().getMachine().getHostName().set(0, "db2.jena.test");
        Finding host = only("D16");
        assertThat(host.severity()).as("severity").isEqualTo(Severity.WARNING);
        assertThat(host.element()).as("element").isSameAs(prod.connection());
        assertThat(host.message()).as("message").contains("another host").doesNotContain("db1").doesNotContain("db2");
        prod.dataManager().getMachine().getHostName().add("DB1.jena.test");
        assertThat(DeploymentValidator.check(file)).as("one of several host names, in other case").isEmpty();
        prod.dataManager().getMachine().getHostName().clear();
        assertThat(DeploymentValidator.check(file)).as("a machine that states no host").isEmpty();
        TaggedValues.set(prod.connection(), Deployments.URL, "jdbc:postgresql://[fd00::5]:5432/shop");
        prod.dataManager().getMachine().getIpAddress().add("fd00::5");
        assertThat(DeploymentValidator.check(file)).as("an address of the machine").isEmpty();

        TaggedValues.set(lokal.connection(), Deployments.URL, "jdbc:duckdb:/srv/other.duckdb");
        lokal.dataManager().setPathname("/srv/shop.duckdb");
        assertThat(only("D16").message()).as("message of a file").contains("another file")
                .doesNotContain("other.duckdb");
        lokal.dataManager().setPathname("/srv/other.duckdb");
        assertThat(DeploymentValidator.check(file)).as("the same file").isEmpty();
        prod.dataManager().getMachine().getDeployedComponent().add(lokal.dataManager());
        assertThat(only("D16").message()).as("message of a file elsewhere").contains("another machine");
    }

    /** What stand-ins stand for is known with the values of the server alone. */
    @Test
    void d16StandInsThatDifferAreComparedByTheirValues() {
        prod.dataManager().getMachine().getHostName().set(0, "${db.host}");
        assertThat(DeploymentValidator.check(file)).as("two stand-ins, no values").isEmpty();
        Map<String, String> same = Map.of("shop.host", "db1.jena.test", "db.host", "db1.jena.test", "shop.duckdb",
                "/srv/shop.duckdb");
        assertThat(DeploymentValidator.check(file, name -> Optional.ofNullable(same.get(name))))
                .as("two stand-ins of one value").isEmpty();
        Map<String, String> other = Map.of("shop.host", "db1.jena.test", "db.host", "db2.jena.test", "shop.duckdb",
                "/srv/shop.duckdb");
        assertThat(DeploymentValidator.check(file, name -> Optional.ofNullable(other.get(name))))
                .as("two stand-ins of two values").extracting(Finding::rule).containsExactly("D16");
    }

    @Test
    void aCredentialInTheUrlIsFoundAndNotRepeated() {
        TaggedValues.set(prod.connection(), Deployments.URL,
                "jdbc:postgresql://${shop.host}:5432/shop?password=ebb-and-flow-7");
        assertThat(CredentialRules.check(file)).as("credential rules").singleElement().satisfies(finding -> {
            assertThat(finding.id()).as("rule").isEqualTo("credentials/S3");
            assertThat(finding.element()).as("element").isSameAs(prod.connection());
            assertThat(finding.message()).as("message").contains("url").doesNotContain("ebb-and-flow-7");
        });
    }

    @Test
    void d7AStandInIsWellFormed() {
        String broken = "jdbc:postgresql://${shop.host:5432/shop";
        TaggedValues.set(prod.connection(), Deployments.URL, broken);
        Finding finding = only("D7");
        assertThat(finding.element()).as("element").isSameAs(prod.connection());
        assertThat(finding.message()).as("message").contains("the tag url").doesNotContain(broken);
        TaggedValues.set(prod.connection(), Deployments.URL, "jdbc:postgresql://${shop.host}:5432/shop");
        prod.dataManager().getMachine().getHostName().set(0, "${shop.host");
        assertThat(only("D7").element()).as("element of a host name").isSameAs(prod.dataManager().getMachine());
    }

    @Test
    void d8AStandInStandsOnlyWhereTheServerFillsIt() {
        reader.setName("${shop.user}");
        assertThat(DeploymentValidator.check(file)).as("a stand-in for the user").isEmpty();
        prod.connection().setName("${connection}");
        assertThat(only("D8").element()).as("in the name of a connection").isSameAs(prod.connection());
        prod.connection().setName("prod");
        alias.setPackageAlias("${schema}");
        assertThat(only("D8").element()).as("in an alias").isSameAs(alias);
        alias.setPackageAlias("shop_sales");
        reader.setResponsibility("${duty}");
        assertThat(only("D8").element()).as("in the responsibility of the user").isSameAs(reader);
        reader.setResponsibility(Deployments.READS);
        prod.dataManager().getComponent().setName("${product}");
        assertThat(findings()).as("in the name of a component").containsExactlyInAnyOrder("D4:ERROR", "D8:ERROR");
    }

    @Test
    void d9GivenTheServersValuesEveryStandInHasOne() {
        reader.setName("${shop.user}");
        Map<String, String> values = Map.of("shop.duckdb", "/srv/shop.duckdb");
        List<Finding> findings = DeploymentValidator.check(file,
                name -> Optional.ofNullable(values.get(name)));
        assertThat(findings).as("rules").extracting(Finding::rule).containsOnly("D9");
        assertThat(findings).as("elements").extracting(Finding::element)
                .containsExactlyInAnyOrder(prod.connection(), prod.dataManager().getMachine(), reader);
        assertThat(findings).as("messages").allSatisfy(f -> assertThat(f.message()).as("message")
                .containsAnyOf("${shop.host}", "${shop.user}"));
        assertThat(DeploymentValidator.check(file, name -> Optional.of("x"))).as("every value given").isEmpty();
    }

    @Test
    void d10AServerIdIsAPlainName() {
        TaggedValues.set(prod.connection(), Deployments.SERVER_ID, "shop prod");
        Finding blank = only("D10");
        assertThat(blank.message()).as("message").doesNotContain("shop prod");
        TaggedValues.set(prod.connection(), Deployments.SERVER_ID, "${shop.id}");
        only("D10");
        TaggedValues.set(prod.connection(), Deployments.SERVER_ID, "shop-prod_2.jena");
        assertThat(DeploymentValidator.check(file)).as("a plain name").isEmpty();
    }

    @Test
    void d11OneMarkedUserAndD14AReaderIsMarked() {
        ResponsibleParty second = Deployments.readAs(prod.connection(), "olap_other", databaseUser);
        deployment.getOwnedElement().add(second);
        assertThat(only("D11").severity()).as("severity of two users").isEqualTo(Severity.ERROR);
        databaseUser.getExtendedElement().remove(second);
        Finding unmarked = only("D14");
        assertThat(unmarked.severity()).as("severity of an unmarked reader")
                .isEqualTo(Severity.WARNING);
        assertThat(unmarked.element()).as("element").isSameAs(second);
        second.setResponsibility("operates the database");
        assertThat(DeploymentValidator.check(file)).as("an operator of the connection").isEmpty();
    }

    @Test
    void d12TheSubprotocolFitsTheProduct() {
        TaggedValues.set(prod.connection(), Deployments.URL, "jdbc:mysql://${shop.host}:3306/shop");
        Finding finding = only("D12");
        assertThat(finding.severity()).as("severity").isEqualTo(Severity.WARNING);
        assertThat(finding.message()).as("message").contains("mysql").contains("postgresql");
        TaggedValues.set(prod.connection(), Deployments.URL, "jdbc:pgsql-ng://${shop.host}:5432/shop");
        assertThat(DeploymentValidator.check(file)).as("a subprotocol of no known product").isEmpty();
    }

    @Test
    void anOperationsModelBesideTheConnectionsIsLeftAlone() {
        DataManager archive = SoftwaredeploymentFactory.eINSTANCE.createDataManager();
        archive.setName("archive");
        archive.setPathname("/srv/archive");
        archive.setComponent(prod.dataManager().getComponent());
        prod.dataManager().getMachine().getDeployedComponent().add(archive);
        assertThat(DeploymentValidator.check(file)).as("a data manager no connection reaches").isEmpty();
    }

    /** Each rule of the deployment is stated once, an error or a warning, never both under one code. */
    @Test
    void everyRuleIsStatedOnceWithOneSeverity() {
        assertThat(DeploymentValidator.RULES).as("the rules").extracting(Rule::code).doesNotHaveDuplicates()
                .containsExactly("D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9", "D10", "D11", "D12", "D13",
                        "D14", "D15", "D16");
        assertThat(DeploymentValidator.RULES).as("the rules").allSatisfy(rule -> assertThat(rule.module())
                .isEqualTo(DeploymentValidator.MODULE));
        assertThat(DeploymentValidator.RULES.stream().filter(rule -> rule.severity() == Severity.WARNING)
                .map(Rule::code)).as("the warnings").containsExactly("D12", "D13", "D14", "D15", "D16");
    }
}
