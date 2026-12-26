/*********************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 **********************************************************************/
package org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.InverseReferences;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.PrivilegeFactory;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.PrivilegePackage;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.ProcedurePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.SchemaPrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilegeAction;
import org.eclipse.daanse.cwm.model.daanse.validation.Finding;
import org.eclipse.daanse.cwm.model.daanse.validation.Findings;
import org.eclipse.daanse.cwm.model.daanse.validation.Rule;
import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

/**
 * The rules of the privilege model, OCL invariants of its classes, over the shop of {@link ShopWithGrants}, each kept
 * and broken.
 */
class PrivilegeModelValidatorTest {

    private static final PrivilegeFactory PF = PrivilegeFactory.eINSTANCE;

    private final ShopWithGrants m = new ShopWithGrants();
    private final Stereotype guardRole = marker(PrivilegeStereotypes.GUARD_ROLE);

    /**
     * The shop keeps every rule; in it the user alice holds a privilege of her own and is a member of a role, whose
     * privileges she holds besides.
     */
    @Test
    void theShopKeepsEveryRule() {
        assertThat(m.aliceSelectsCustomers.getNamespace()).as("the grantee of alice's own privilege").isSameAs(m.alice);
        assertThat(m.alice.getOwnedElement()).as("what alice holds").extracting(e -> e.eClass().getName())
                .containsExactly("TablePrivilege", "RolePrivilege");
        assertThat(PrivilegeModelValidator.check(m.shop)).isEmpty();
    }

    @Test
    void p1APrivilegeIsOwnedByItsGrantee() {
        TablePrivilege stray = select(m.customer);
        m.sales.getOwnedElement().add(stray);
        assertRules("P1");
    }

    @Test
    void p2ATablePrivilegeNamesItsTableAndColumnsOfIt() {
        m.updateQty.getColumn().add(m.email);
        assertRules("P2");
        m.updateQty.getColumn().remove(m.email);
        m.updateQty.setTable(null);
        assertRules("P2");
    }

    @Test
    void p3AMembershipNamesARoleOtherThanItsMember() {
        RolePrivilege self = PF.createRolePrivilege();
        self.setRole(m.reader);
        m.reader.getOwnedElement().add(self);
        assertRules("P3");
        self.setRole(null);
        assertRules("P3");
    }

    @Test
    void p4AProcedurePrivilegeNamesItsProcedure() {
        ProcedurePrivilege execute = PF.createProcedurePrivilege();
        m.writer.getOwnedElement().add(execute);
        assertRules("P4");
    }

    @Test
    void p5TheMembershipsFormNoCycle() {
        RolePrivilege back = PF.createRolePrivilege();
        back.setRole(m.writer);
        m.reader.getOwnedElement().add(back);
        assertRules("P5");
    }

    /** A user that is a role besides: each privilege it holds names it. */
    @Test
    void p6TheGranteeIsAUserOrARole() {
        m.databaseRole.getExtendedElement().add(m.alice);
        assertRules("P6");
        assertThat(PrivilegeModelValidator.check(m.shop)).as("the findings").extracting(Finding::element)
                .containsExactlyInAnyOrderElementsOf(m.alice.getOwnedElement());
        Finding finding = PrivilegeModelValidator.check(m.shop).get(0);
        assertThat(finding.id()).as("the rule of the finding").isEqualTo("privilege/P6");
        assertThat(finding.severity()).as("how much the finding weighs").isEqualTo(Finding.Severity.ERROR);
    }

    /**
     * A membership in a user is a warning, not an error: PostgreSQL and MySQL grant a user like a role, the other
     * databases do not.
     */
    @Test
    void p7AMembershipNamesARoleNotAUser() {
        ResponsibleParty bob = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        bob.setName("bob");
        m.shop.getOwnedElement().add(bob);
        m.databaseUser.getExtendedElement().add(bob);
        RolePrivilege inAlice = PF.createRolePrivilege();
        inAlice.setRole(m.alice);
        bob.getOwnedElement().add(inAlice);

        assertRules("P7");
        Finding finding = PrivilegeModelValidator.check(m.shop).get(0);
        assertThat(finding.element()).as("the element of the finding").isSameAs(inAlice);
        assertThat(finding.severity()).as("how much the finding weighs").isEqualTo(Finding.Severity.WARNING);
        assertThat(finding.message()).as("the message: the grant, and the sentence of the rule in the metamodel")
                .isEqualTo("GRANT alice TO bob: " + PrivilegeModelValidator.P7.says());
        assertThat(PrivilegeModelValidator.validate(m.shop)).as("the errors of the model").isEmpty();
    }

    @Test
    void p8ASchemaPrivilegeNamesItsSchema() {
        SchemaPrivilege onSales = PF.createSchemaPrivilege();
        onSales.setAction(TablePrivilegeAction.SELECT);
        onSales.setSchema(m.sales);
        m.reader.getOwnedElement().add(onSales);
        assertThat(PrivilegeModelValidator.check(m.shop)).isEmpty();
        onSales.setSchema(null);
        assertRules("P8");
    }

    /** The guard marker goes with either database marker: a party is still a user or a role, not both. */
    @Test
    void p6AUserOrARoleMayBeARoleOfTheGuardBeside() {
        guardRole.getExtendedElement().add(m.reader);
        guardRole.getExtendedElement().add(m.alice);
        assertThat(PrivilegeModelValidator.check(m.shop)).isEmpty();
        m.databaseRole.getExtendedElement().add(m.alice);
        assertRules("P6");
    }

    @Test
    void p9APartyOfTheDatabaseIsNoMemberOfARoleOfTheGuardAlone() {
        ResponsibleParty analysts = guard("analysts");
        RolePrivilege derived = PF.createRolePrivilege();
        derived.setRole(m.reader);
        analysts.getOwnedElement().add(derived);
        assertThat(PrivilegeModelValidator.check(m.shop)).as("a role of the guard may be a member of one of the "
                + "database").isEmpty();

        RolePrivilege intoTheGuard = PF.createRolePrivilege();
        intoTheGuard.setRole(analysts);
        m.alice.getOwnedElement().add(intoTheGuard);
        assertRules("P9");
        Finding finding = PrivilegeModelValidator.check(m.shop).get(0);
        assertThat(finding.id()).isEqualTo("privilege/P9");
        assertThat(finding.element()).isSameAs(intoTheGuard);
        assertThat(finding.severity()).isEqualTo(Finding.Severity.ERROR);
    }

    @Test
    void p10APartyOfTheGuardAloneOnlyReads() {
        ResponsibleParty analysts = guard("analysts");
        analysts.getOwnedElement().add(select(m.customer));
        assertThat(PrivilegeModelValidator.check(m.shop)).as("a role of the guard alone that reads").isEmpty();

        TablePrivilege insert = PF.createTablePrivilege();
        insert.setAction(TablePrivilegeAction.INSERT);
        insert.setTable(m.orders);
        analysts.getOwnedElement().add(insert);
        assertRules("P10");
        Finding finding = PrivilegeModelValidator.check(m.shop).get(0);
        assertThat(finding.id()).as("the rule of the finding").isEqualTo("privilege/P10");
        assertThat(finding.element()).as("the element of the finding").isSameAs(insert);
        assertThat(finding.severity()).as("how much the finding weighs").isEqualTo(Finding.Severity.WARNING);
        assertThat(PrivilegeModelValidator.validate(m.shop)).as("the errors of the model").isEmpty();

        insert.setAction(TablePrivilegeAction.SELECT);
        insert.setGrantable(Boolean.TRUE);
        assertRules("P10");
        insert.setGrantable(null);
        assertThat(PrivilegeModelValidator.check(m.shop)).as("the grant read again without its option").isEmpty();

        m.databaseRole.getExtendedElement().add(analysts);
        insert.setAction(TablePrivilegeAction.INSERT);
        assertThat(PrivilegeModelValidator.check(m.shop)).as("a role of the database and of the guard may write")
                .isEmpty();
    }

    /**
     * The invariants read a party's stereotype through an inverse index; a model without one gets it for the check
     * alone, a model with one keeps it.
     */
    @Test
    void theCheckLeavesTheIndexOfTheModelAsItWas() {
        m.databaseRole.getExtendedElement().add(m.alice);

        assertThat(PrivilegeModelValidator.check(m.shop)).as("the findings without an index").isNotEmpty();
        assertThat(InverseReferences.isIndexed(m.alice))
                .as("an index left behind").isFalse();

        InverseReferences.install(m.shop);
        assertThat(PrivilegeModelValidator.check(m.shop)).as("the findings with an index").isNotEmpty();
        assertThat(InverseReferences.isIndexed(m.alice))
                .as("the index of the model").isTrue();
    }

    @Test
    void everyRuleIsStatedOnceWithOneSeverity() {
        assertThat(PrivilegeModelValidator.RULES).as("the rules").extracting(Rule::code).doesNotHaveDuplicates()
                .containsExactly("P1", "P2", "P3", "P4", "P5", "P6", "P7", "P8", "P9", "P10");
        assertThat(PrivilegeModelValidator.RULES).as("the rules").allSatisfy(rule -> assertThat(rule.module())
                .isEqualTo(PrivilegeModelValidator.MODULE));
        assertThat(PrivilegeModelValidator.RULES.stream().filter(rule -> rule.severity() == Finding.Severity.WARNING)
                .map(Rule::code)).as("the warnings").containsExactly("P7", "P10");
    }

    @Test
    void everyRuleIsAnInvariantOfTheMetamodel() {
        for (Rule rule : PrivilegeModelValidator.RULES) {
            EClass declaring = PrivilegePackage.eINSTANCE.getEClassifiers().stream()
                    .filter(EClass.class::isInstance).map(EClass.class::cast)
                    .filter(c -> EcoreUtil.getConstraints(c).contains(rule.code())).findFirst().orElse(null);
            assertThat(declaring).as("the class that states %s", rule.code()).isNotNull();
            EAnnotation metadata = declaring.getEAnnotation(PrivilegePackage.eNS_URI + Findings.CONSTRAINTS);
            assertThat(metadata.getDetails().get(rule.code() + ".description")).as("the sentence of %s", rule.code())
                    .isEqualTo(rule.says());
            assertThat(metadata.getDetails().get(rule.code() + ".level")).as("the level of %s", rule.code())
                    .isEqualTo(rule.severity().name().toLowerCase(Locale.ROOT));
        }
    }

    /** The findings are of {@code rule} alone, at least one. */
    private void assertRules(String rule) {
        assertThat(PrivilegeModelValidator.check(m.shop)).extracting(Finding::rule).isNotEmpty().containsOnly(rule);
    }

    private ResponsibleParty guard(String name) {
        ResponsibleParty party = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        party.setName(name);
        m.shop.getOwnedElement().add(party);
        guardRole.getExtendedElement().add(party);
        return party;
    }

    private Stereotype marker(String name) {
        Stereotype stereotype = PrivilegeStereotypes.create(name);
        m.shop.getOwnedElement().add(stereotype);
        return stereotype;
    }

    private static TablePrivilege select(Table table) {
        TablePrivilege privilege = PF.createTablePrivilege();
        privilege.setAction(TablePrivilegeAction.SELECT);
        privilege.setTable(table);
        return privilege;
    }
}
