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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.InverseReferences;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.Privilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.PrivilegePackage;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.ProcedurePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.SchemaPrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.validation.Finding;
import org.eclipse.daanse.cwm.model.daanse.validation.Findings;
import org.eclipse.daanse.cwm.model.daanse.validation.Rule;
import org.eclipse.emf.common.notify.Notifier;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.ECrossReferenceAdapter;
import org.eclipse.emf.ecore.util.EcoreUtil;

/**
 * Checks the rules of the {@code privilege} model. Each rule stands in the metamodel itself, an OCL invariant of the
 * class it is about named by the code of its rule, with the sentence and the severity of the rule beside it
 * ({@code model/privilege.ecore}): a client that loads the metamodel evaluates them without this class. {@link #check}
 * runs the EMF check of the invariants on every element of the package and gives their findings, each naming the
 * element and saying the sentence of its rule.
 * <ol>
 * <li>P1 a privilege is owned by its grantee, a {@code ResponsibleParty};</li>
 * <li>P2 a table privilege names its table, and the columns it is restricted to belong to that table;</li>
 * <li>P3 a membership names its role, which is not the member itself;</li>
 * <li>P4 a procedure privilege names its procedure;</li>
 * <li>P5 the memberships form no cycle;</li>
 * <li>P6 the grantee of a privilege is a database user or a database role, not both;</li>
 * <li>P7 (a warning) a membership names a database role, not a database user: PostgreSQL, where users are roles,
 * and MySQL, where both are accounts, grant a user like a role; the other databases grant roles only;</li>
 * <li>P8 a schema privilege names its schema;</li>
 * <li>P9 a party of the database is no member of a role of the guard alone: the database has no such role to
 * grant;</li>
 * <li>P10 (a warning) a party of the guard alone holds, of the privileges on the database (table, schema, procedure,
 * membership), only {@code SELECT}, without the right to pass it on: the guard reads, it never writes.</li>
 * </ol>
 * P7 and P10 are warnings, the others errors. A user and a role hold privileges alike: each owns its own, and a party that is
 * a member of a role holds the role's privileges besides. Whether a party is a user or a role is said by its
 * stereotype ({@link PrivilegeStereotypes}), which the invariants reach over the hidden opposite {@code stereotype}:
 * a party and its stereotype must be part of one model when it is checked.
 */
public final class PrivilegeModelValidator {

    /** The module the rules of this validator belong to. */
    public static final String MODULE = "privilege";

    public static final Rule P1 = Rule.error(MODULE, "P1", "A privilege is owned by its grantee, a party.");

    public static final Rule P2 = Rule.error(MODULE, "P2",
            "A table privilege names its table, and its columns belong to that table.");

    public static final Rule P3 = Rule.error(MODULE, "P3",
            "A membership names its role, which is not the member itself.");

    public static final Rule P4 = Rule.error(MODULE, "P4", "A procedure privilege names its procedure.");

    public static final Rule P5 = Rule.error(MODULE, "P5",
            "The memberships form no cycle: no party is a member of itself through others.");

    public static final Rule P6 = Rule.error(MODULE, "P6",
            "The grantee of a privilege is a database user or a database role, not both.");

    public static final Rule P7 = Rule.warning(MODULE, "P7",
            "A membership names a database role, not a database user: only PostgreSQL, where users are roles, and"
                    + " MySQL, where both are accounts, grant a user like a role.");

    public static final Rule P8 = Rule.error(MODULE, "P8", "A schema privilege names its schema.");

    public static final Rule P9 = Rule.error(MODULE, "P9",
            "A party of the database is no member of a role of the guard alone: the database has no such role to"
                    + " grant.");

    public static final Rule P10 = Rule.warning(MODULE, "P10",
            "A party of the guard alone holds, of the privileges on the database, only SELECT, without the right to"
                    + " pass it on: the guard reads, it never writes.");

    /** Every rule of this validator, in the order of their codes; each is an invariant of the metamodel. */
    public static final List<Rule> RULES = List.of(P1, P2, P3, P4, P5, P6, P7, P8, P9, P10);

    private PrivilegeModelValidator() {
    }

    /** The errors for {@code root} and everything it contains, as lines of rule and message; empty when valid. */
    public static List<String> validate(EObject root) {
        return validateAll(List.of(root));
    }

    /** The errors for all {@code roots} and their contents (the parties of a loaded catalog), as lines. */
    public static List<String> validateAll(Iterable<? extends EObject> roots) {
        return Findings.errorLines(checkAll(roots));
    }

    /** The findings for {@code root} and everything it contains, errors and warnings; empty when valid. */
    public static List<Finding> check(EObject root) {
        return checkAll(List.of(root));
    }

    /**
     * The findings for all {@code roots} and their contents, errors and warnings. The invariants reach a party's
     * stereotype over a hidden opposite, which OCL navigates through the inverse index of the model
     * ({@link InverseReferences}); where the model has none, one is installed on the outermost element of each root
     * (its resource set, its resource or its root container) for the check, and removed afterwards.
     */
    public static List<Finding> checkAll(Iterable<? extends EObject> roots) {
        List<EObject> all = new ArrayList<>();
        Map<Notifier, ECrossReferenceAdapter> installed = new LinkedHashMap<>();
        for (EObject root : roots) {
            all.add(root);
            root.eAllContents().forEachRemaining(all::add);
            if (!InverseReferences.isIndexed(root)) {
                Notifier outermost = outermost(root);
                installed.computeIfAbsent(outermost, InverseReferences::install);
            }
        }
        try {
            return Findings.ofInvariants(MODULE, PrivilegePackage.eINSTANCE, all, PrivilegeModelValidator::label);
        } finally {
            installed.forEach((notifier, index) -> notifier.eAdapters().remove(index));
        }
    }

    private static Notifier outermost(EObject element) {
        EObject root = EcoreUtil.getRootContainer(element);
        Resource resource = root.eResource();
        if (resource == null) {
            return root;
        }
        return resource.getResourceSet() != null ? resource.getResourceSet() : resource;
    }

    /**
     * What a finding calls an element: a privilege as the statement that grants it ({@code GRANT SELECT ON customer
     * TO alice}, {@code GRANT shop_writer TO alice}), with {@code ?} for what it does not name.
     */
    static String label(EObject element) {
        if (element instanceof Privilege privilege) {
            String grantee = name(privilege.getNamespace());
            if (privilege instanceof TablePrivilege on) {
                return "GRANT " + (on.getAction() == null ? "?" : on.getAction().getLiteral()) + " ON "
                        + name(on.getTable()) + " TO " + grantee;
            }
            if (privilege instanceof SchemaPrivilege on) {
                return "GRANT " + (on.getAction() == null ? "?" : on.getAction().getLiteral()) + " ON SCHEMA "
                        + name(on.getSchema()) + " TO " + grantee;
            }
            if (privilege instanceof ProcedurePrivilege on) {
                return "GRANT EXECUTE ON " + name(on.getProcedure()) + " TO " + grantee;
            }
            if (privilege instanceof RolePrivilege member) {
                return "GRANT " + name(member.getRole()) + " TO " + grantee;
            }
        }
        return element instanceof ModelElement e ? name(e) : String.valueOf(element);
    }

    private static String name(ModelElement element) {
        return element == null || element.getName() == null ? "?" : element.getName();
    }
}
