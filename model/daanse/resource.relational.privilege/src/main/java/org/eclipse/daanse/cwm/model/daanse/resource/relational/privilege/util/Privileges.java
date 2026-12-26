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
package org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Namespace;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.NamedColumnSet;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.PrivilegeFactory;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.SchemaPrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilegeAction;

/**
 * Creates the parties of a model and what they may read: a party owned by a namespace (a catalog) with its markers,
 * its right to read a schema or a table (whole or some columns), and its memberships. Each element is hung on its
 * containment at once: a party in its owner's {@code ownedElement}, a privilege in its grantee's.
 *
 * <p>A marker ({@link PrivilegeStereotypes#DATABASE_ROLE}, {@link PrivilegeStereotypes#DATABASE_USER},
 * {@link PrivilegeStereotypes#GUARD_ROLE}) is the owner's: the one of that name the owner holds, made there where it
 * holds none. So a party and its markers lie in one model, as {@link PrivilegeStereotypes} needs to find them.</p>
 */
public final class Privileges {

    private static final Set<String> MARKERS = Set.of(PrivilegeStereotypes.DATABASE_ROLE,
            PrivilegeStereotypes.DATABASE_USER, PrivilegeStereotypes.GUARD_ROLE);

    private Privileges() {
    }

    /**
     * A party named {@code name}, owned by {@code owner}, carrying the markers {@code marks}.
     *
     * @throws IllegalArgumentException for a mark that is no marker of {@link PrivilegeStereotypes}
     */
    public static ResponsibleParty party(Namespace owner, String name, String... marks) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        for (String mark : marks) {
            if (!MARKERS.contains(mark)) {
                throw new IllegalArgumentException("no marker of a party: " + mark);
            }
        }
        ResponsibleParty party = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        party.setName(name);
        owner.getOwnedElement().add(party);
        for (String mark : marks) {
            marker(owner, mark).getExtendedElement().add(party);
        }
        return party;
    }

    /** The right of {@code party} to read every table and view of {@code schema}, also one added later. */
    public static SchemaPrivilege selectSchema(ResponsibleParty party, Schema schema) {
        Objects.requireNonNull(party, "party");
        Objects.requireNonNull(schema, "schema");
        SchemaPrivilege privilege = PrivilegeFactory.eINSTANCE.createSchemaPrivilege();
        privilege.setAction(TablePrivilegeAction.SELECT);
        privilege.setSchema(schema);
        party.getOwnedElement().add(privilege);
        return privilege;
    }

    /**
     * The right of {@code party} to read {@code table}: the whole table without {@code columns}, else those columns.
     *
     * @throws IllegalArgumentException for a column that is not one of the table's
     */
    public static TablePrivilege select(ResponsibleParty party, NamedColumnSet table, Column... columns) {
        Objects.requireNonNull(party, "party");
        Objects.requireNonNull(table, "table");
        for (Column column : columns) {
            if (!table.getFeature().contains(column)) {
                throw new IllegalArgumentException("the column " + (column == null ? null : column.getName())
                        + " is not one of the table " + table.getName());
            }
        }
        TablePrivilege privilege = PrivilegeFactory.eINSTANCE.createTablePrivilege();
        privilege.setAction(TablePrivilegeAction.SELECT);
        privilege.setTable(table);
        privilege.getColumn().addAll(List.of(columns));
        party.getOwnedElement().add(privilege);
        return privilege;
    }

    /** {@code party} becomes a member of {@code role} and holds what {@code role} holds. */
    public static RolePrivilege member(ResponsibleParty party, ResponsibleParty role) {
        Objects.requireNonNull(party, "party");
        Objects.requireNonNull(role, "role");
        RolePrivilege membership = PrivilegeFactory.eINSTANCE.createRolePrivilege();
        membership.setRole(role);
        party.getOwnedElement().add(membership);
        return membership;
    }

    /** The marker of {@code owner} named {@code name}, made there where it has none. */
    private static Stereotype marker(Namespace owner, String name) {
        for (ModelElement owned : owner.getOwnedElement()) {
            if (owned instanceof Stereotype stereotype && name.equals(stereotype.getName())) {
                return stereotype;
            }
        }
        Stereotype stereotype = PrivilegeStereotypes.create(name);
        owner.getOwnedElement().add(stereotype);
        return stereotype;
    }
}
