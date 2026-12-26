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

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.NamedColumnSet;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.SchemaPrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilegeAction;

/**
 * What a role of the guard may read, by name: the schemas it may read whole (every table, also those added later), the
 * tables it may read whole and the columns of the tables it may read in part. The guard of the server reads its
 * allow list from it.
 *
 * <p>
 * The privileges are the role's own and those of every role it is a member of, through any number of memberships; a
 * role of the database counts as any other. So the three ways to keep the guard's rights all work: one party marked
 * as a role of the database and of the guard (its rights kept once), a role of the guard that is a member of a role of
 * the database and has rights of its own, and a role of the guard over a relational model of its own that is neither
 * the database nor the mapping, which is why the view speaks of names. There is no deny: what any privilege grants is
 * permitted. Privileges of PUBLIC count where the role is a member of it.
 * </p>
 */
public final class GuardView {

    /** A table by the name of its schema (null outside a schema) and its own name. */
    public record TableName(String schema, String table) {
    }

    /**
     * What a role may read: whole schemas, whole tables, and per table read in part the columns. A column of a table
     * the role may read whole, or of a schema it may read whole, is not listed.
     */
    public record Permitted(Set<String> schemas, Set<TableName> tables, Map<TableName, Set<String>> columns) {

        /** Whether the role may read the whole table: it may read its schema or the table whole. */
        public boolean table(String schema, String table) {
            return schemas.contains(schema) || tables.contains(new TableName(schema, table));
        }

        /** Whether the role may read the column: the table whole, or the column. */
        public boolean column(String schema, String table, String column) {
            return table(schema, table)
                    || columns.getOrDefault(new TableName(schema, table), Set.of()).contains(column);
        }
    }

    private GuardView() {
    }

    /** What {@code guardRole} may read: the {@code SELECT} its privileges grant. */
    public static Permitted of(ResponsibleParty guardRole) {
        return of(guardRole, TablePrivilegeAction.SELECT);
    }

    /**
     * What the privileges of {@code guardRole} for {@code action} grant, its own and those of the roles it is a member
     * of.
     *
     * @throws IllegalArgumentException for a party without the {@value PrivilegeStereotypes#GUARD_ROLE} marker
     */
    public static Permitted of(ResponsibleParty guardRole, TablePrivilegeAction action) {
        Objects.requireNonNull(action, "action");
        if (!PrivilegeStereotypes.isGuardRole(guardRole)) {
            throw new IllegalArgumentException("no role of the guard: " + (guardRole == null ? null
                    : guardRole.getName()));
        }
        Set<String> schemas = new LinkedHashSet<>();
        Set<TableName> tables = new LinkedHashSet<>();
        Map<TableName, Set<String>> columns = new LinkedHashMap<>();
        Set<ResponsibleParty> seen = new HashSet<>();
        Deque<ResponsibleParty> next = new ArrayDeque<>();
        next.add(guardRole);
        while (!next.isEmpty()) {
            ResponsibleParty party = next.poll();
            if (!seen.add(party)) {
                continue;
            }
            for (ModelElement element : party.getOwnedElement()) {
                if (element instanceof SchemaPrivilege on && on.getAction() == action && on.getSchema() != null) {
                    schemas.add(on.getSchema().getName());
                } else if (element instanceof TablePrivilege on && on.getAction() == action && on.getTable() != null) {
                    TableName table = name(on.getTable());
                    if (on.getColumn().isEmpty()) {
                        tables.add(table);
                    } else {
                        Set<String> names = columns.computeIfAbsent(table, t -> new LinkedHashSet<>());
                        for (Column column : on.getColumn()) {
                            names.add(column.getName());
                        }
                    }
                } else if (element instanceof RolePrivilege member && member.getRole() != null) {
                    next.add(member.getRole());
                }
            }
        }
        tables.removeIf(table -> schemas.contains(table.schema()));
        columns.keySet().removeIf(table -> schemas.contains(table.schema()) || tables.contains(table));
        Map<TableName, Set<String>> partly = new LinkedHashMap<>();
        columns.forEach((table, names) -> partly.put(table, Collections.unmodifiableSet(names)));
        return new Permitted(Collections.unmodifiableSet(schemas), Collections.unmodifiableSet(tables),
                Collections.unmodifiableMap(partly));
    }

    private static TableName name(NamedColumnSet table) {
        return new TableName(table.getNamespace() instanceof Schema schema ? schema.getName() : null,
                table.getName());
    }
}
