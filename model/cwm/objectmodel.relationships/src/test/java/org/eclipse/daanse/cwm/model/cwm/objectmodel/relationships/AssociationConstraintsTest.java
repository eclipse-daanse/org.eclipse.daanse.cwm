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
 *   Stefan Bischof (bipolis.org) - initial
 */
package org.eclipse.daanse.cwm.model.cwm.objectmodel.relationships;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Attribute;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.CoreFactory;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.relationships.util.RelationshipsValidator;
import org.eclipse.emf.common.util.BasicDiagnostic;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.ocl.common.OCLConstants;
import org.eclipse.ocl.ecore.delegate.DelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomain;
import org.eclipse.ocl.ecore.delegate.OCLDelegateDomainFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * C-5-1 to C-5-4 of Association through the OCL validation delegate. All four
 * call allConnections(), the AssociationEnds among the features of the
 * Association.
 */
class AssociationConstraintsTest {

    @BeforeAll
    static void oclDelegates() {
        OCLDelegateDomain.initialize(null);
        // outside Eclipse no plugin.xml registers the delegate domain; generated packages look it up globally
        DelegateDomain.Factory.Registry.INSTANCE.put(OCLConstants.OCL_DELEGATE_URI_LPG, new OCLDelegateDomainFactory());
    }

    @Test
    void allConnectionsAreTheEndsOnly() {
        Association association = association(end("a", AggregationKind.AK_NONE), end("b", AggregationKind.AK_NONE));
        Attribute attribute = CoreFactory.eINSTANCE.createAttribute();
        attribute.setName("since");
        association.getFeature().add(attribute);

        assertThat(association.allConnections()).extracting(AssociationEnd::getName).containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void binaryAssociationHolds() {
        Association association = association(end("a", AggregationKind.AK_NONE), end("b", AggregationKind.AK_COMPOSITE));

        assertThat(minimumAssociationEnds(association).getSeverity()).isEqualTo(Diagnostic.OK);
        assertThat(uniqueAssociationEndNames(association).getSeverity()).isEqualTo(Diagnostic.OK);
        assertThat(singleAggregation(association).getSeverity()).isEqualTo(Diagnostic.OK);
        assertThat(noAggregationForNAry(association).getSeverity()).isEqualTo(Diagnostic.OK);
    }

    @Test
    void oneEndBesideAnAttributeIsViolated() {
        Association association = association(end("a", AggregationKind.AK_NONE));
        Attribute attribute = CoreFactory.eINSTANCE.createAttribute();
        attribute.setName("b");
        association.getFeature().add(attribute);

        assertViolated(minimumAssociationEnds(association), "MinimumAssociationEnds");
    }

    @Test
    void twoEndsOfOneNameAreViolated() {
        Association association = association(end("a", AggregationKind.AK_NONE), end("a", AggregationKind.AK_NONE));

        assertViolated(uniqueAssociationEndNames(association), "UniqueAssociationEndNames");
    }

    @Test
    void twoAggregationsAreViolated() {
        Association association = association(end("a", AggregationKind.AK_AGGREGATE), end("b", AggregationKind.AK_COMPOSITE));

        assertViolated(singleAggregation(association), "SingleAggregation");
    }

    @Test
    void aggregationInATernaryAssociationIsViolated() {
        Association association = association(end("a", AggregationKind.AK_AGGREGATE), end("b", AggregationKind.AK_NONE),
                end("c", AggregationKind.AK_NONE));

        assertThat(singleAggregation(association).getSeverity()).isEqualTo(Diagnostic.OK);
        assertViolated(noAggregationForNAry(association), "NoAggregationForNAry");
    }

    private static Association association(AssociationEnd... ends) {
        Association association = RelationshipsFactory.eINSTANCE.createAssociation();
        association.setName("Link");
        for (AssociationEnd end : ends) {
            association.getFeature().add(end);
        }
        return association;
    }

    private static AssociationEnd end(String name, AggregationKind aggregation) {
        AssociationEnd end = RelationshipsFactory.eINSTANCE.createAssociationEnd();
        end.setName(name);
        end.setAggregation(aggregation);
        return end;
    }

    private static void assertViolated(BasicDiagnostic diagnostic, String constraint) {
        assertThat(diagnostic.getChildren()).singleElement().extracting(Diagnostic::getMessage).asString()
                .contains("'" + constraint + "' constraint is violated");
    }

    private static BasicDiagnostic minimumAssociationEnds(Association association) {
        BasicDiagnostic diagnostic = new BasicDiagnostic();
        RelationshipsValidator.INSTANCE.validateAssociation_MinimumAssociationEnds(association, diagnostic, new HashMap<>());
        return diagnostic;
    }

    private static BasicDiagnostic uniqueAssociationEndNames(Association association) {
        BasicDiagnostic diagnostic = new BasicDiagnostic();
        RelationshipsValidator.INSTANCE.validateAssociation_UniqueAssociationEndNames(association, diagnostic, new HashMap<>());
        return diagnostic;
    }

    private static BasicDiagnostic singleAggregation(Association association) {
        BasicDiagnostic diagnostic = new BasicDiagnostic();
        RelationshipsValidator.INSTANCE.validateAssociation_SingleAggregation(association, diagnostic, new HashMap<>());
        return diagnostic;
    }

    private static BasicDiagnostic noAggregationForNAry(Association association) {
        BasicDiagnostic diagnostic = new BasicDiagnostic();
        RelationshipsValidator.INSTANCE.validateAssociation_NoAggregationForNAry(association, diagnostic, new HashMap<>());
        return diagnostic;
    }
}
