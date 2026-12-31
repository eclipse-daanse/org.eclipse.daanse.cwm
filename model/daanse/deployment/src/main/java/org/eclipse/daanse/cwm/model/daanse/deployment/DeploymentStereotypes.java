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
package org.eclipse.daanse.cwm.model.daanse.deployment;

import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.ProviderConnection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.BooleanExpression;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Constraint;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.CoreFactory;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.TaggedValue;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Stereotypes;

/**
 * The {@code core::Stereotype} of a connection that a JDBC driver opens by a URL. It states the form in the model
 * itself: its {@code requiredTag} is {@value Deployments#URL}, a {@code stereotypeConstraint} says what the optional
 * tag {@value Deployments#SERVER_ID} holds. CWM has no optional tag, and a tag of the connection belongs to the
 * connection, so it meets the stereotype by its name, not by {@code TaggedValue.stereotype}.
 */
public final class DeploymentStereotypes {

    /** Name of the stereotype of a connection with a JDBC URL. */
    public static final String JDBC_CONNECTION = "jdbcConnection";

    /** {@code Stereotype.baseClass} of {@link #JDBC_CONNECTION}. */
    public static final String BASE_CLASS = "ProviderConnection";

    private DeploymentStereotypes() {
    }

    /** A new, unowned {@link #JDBC_CONNECTION} that extends no connection. */
    public static Stereotype jdbcConnection() {
        CoreFactory factory = CoreFactory.eINSTANCE;
        Stereotype stereotype = factory.createStereotype();
        stereotype.setName(JDBC_CONNECTION);
        stereotype.setBaseClass(BASE_CLASS);
        TaggedValue url = factory.createTaggedValue();
        url.setTag(Deployments.URL);
        url.setValue("the JDBC URL of the connection, one string");
        stereotype.getRequiredTag().add(url);
        BooleanExpression plainName = factory.createBooleanExpression();
        plainName.setLanguage("English");
        plainName.setBody("The tag " + Deployments.SERVER_ID + ", where the connection has one, names the login the "
                + "server holds outside the model: letters, digits, '.', '_' and '-'.");
        Constraint serverId = factory.createConstraint();
        serverId.setName(Deployments.SERVER_ID);
        serverId.setBody(plainName);
        stereotype.getStereotypeConstraint().add(serverId);
        return stereotype;
    }

    /** Whether {@code connection} carries {@link #JDBC_CONNECTION}; both are part of one model when asked. */
    public static boolean isJdbcConnection(ProviderConnection connection) {
        return Stereotypes.has(connection, JDBC_CONNECTION);
    }
}
