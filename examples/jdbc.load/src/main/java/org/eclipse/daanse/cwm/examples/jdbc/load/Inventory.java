/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
**********************************************************************/
package org.eclipse.daanse.cwm.examples.jdbc.load;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.behavioral.ParameterDirectionKind;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.CheckConstraint;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.ForeignKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.PrimaryKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Procedure;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.SQLIndex;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.UniqueConstraint;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.View;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.ProcedureType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ColumnSets;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ForeignKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.PrimaryKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalNames;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.SQLIndexes;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Tables;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.UniqueConstraints;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.Privilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.ProcedurePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.PrivilegeStereotypes;

/**
 * What a catalog holds, one line per element and a list per kind, each sorted: what a person reads
 * on the console and what a test compares. Every line names its element as the catalog has it, so
 * the inventory of one database differs from that of another only by the spelling of names. The
 * first line says from whose point of view the database was read, {@code DATABASE} or {@code USER},
 * and the scope asked for where it was read in another one.
 *
 * <pre>{@code
 * scope              USER (asked for DATABASE)
 * schemas            SHOP
 * tables             SHOP.CUSTOMER (ID, EMAIL, NAME)
 * views              SHOP.V_CUSTOMER_ORDERS (NAME, QTY, TOTAL)
 * primaryKeys        SHOP.CUSTOMER (ID)
 * uniqueConstraints  SHOP.CUSTOMER UC_CUSTOMER_EMAIL (EMAIL)
 * checks             SHOP.ORDERS CK_ORDERS_QTY
 * foreignKeys        SHOP.ORDERS FK_ORDERS_CUSTOMER (CUSTOMER_ID) -> SHOP.CUSTOMER
 * indexes            SHOP.ORDERS IDX_ORDERS_CUSTOMER (CUSTOMER_ID)
 * triggers           SHOP.ORDERS TRG_ORDERS_INSERTED after insert
 * functions          SHOP.ORDER_COUNT (P_CUSTOMER)
 * procedures         SHOP.PLACE_ORDER (P_ID, P_CUSTOMER, P_QTY)
 * roles              SHOP_READER
 * users              SHOP_CLERK
 * otherParties       a grantee whose kind the database does not tell
 * privileges         SHOP_READER: SELECT ON SHOP.CUSTOMER
 *                    SHOP_WRITER: UPDATE (QTY) ON SHOP.ORDERS
 *                    SHOP_READER: EXECUTE ON SHOP.ORDER_COUNT
 *                    SHOP_CLERK: MEMBER OF SHOP_WRITER
 *                    SHOP_CLERK: SELECT ON SHOP.V_CUSTOMER_ORDERS WITH GRANT OPTION
 * }</pre>
 *
 * <p>
 * The roles and the users are the parties ({@code businessinformation::ResponsibleParty}) the
 * catalog owns, told apart by the stereotypes {@code databaseRole} and {@code databaseUser}; a party
 * without either is one whose kind the database does not tell, as MySQL does not, or {@code PUBLIC}.
 * The privileges are those the parties own: on a table, view or some of their columns, the
 * {@code EXECUTE} on a function or procedure, and the membership in a role. The grantor of a
 * privilege is in the catalog as well; the inventory leaves it out, as it is the user that granted,
 * which differs from database to database.
 * </p>
 *
 * @param scope             the scope the catalog was read in, {@code DATABASE} or {@code USER}
 * @param requestedScope    the scope it was asked for, where it was read in another one; else {@code null}
 * @param schemas           the schemas
 * @param tables            the tables with their columns
 * @param views             the views with their columns
 * @param primaryKeys       the primary keys, by table, with their columns
 * @param uniqueConstraints the unique constraints that are no primary key, with their columns
 * @param checks            the check constraints
 * @param foreignKeys       the foreign keys with their columns and the table they refer to
 * @param indexes           the indexes with their columns, {@code unique} where they are
 * @param triggers          the triggers with their timing and event
 * @param functions         the functions with their parameters
 * @param procedures        the procedures with their parameters
 * @param roles             the parties marked as role
 * @param users             the parties marked as user
 * @param otherParties      the parties marked as neither
 * @param privileges        the privileges, each with its grantee
 */
public record Inventory(String scope, String requestedScope, List<String> schemas, List<String> tables,
        List<String> views, List<String> primaryKeys,
        List<String> uniqueConstraints, List<String> checks, List<String> foreignKeys, List<String> indexes,
        List<String> triggers, List<String> functions, List<String> procedures, List<String> roles,
        List<String> users, List<String> otherParties, List<String> privileges) {

    /**
     * Reads what {@code catalog} holds: its schemas with what they hold, the parties it owns with their
     * privileges, and the scope it was read in.
     *
     * @param catalog the catalog
     * @return what it holds
     */
    public static Inventory of(Catalog catalog) {
        Lists l = new Lists();
        l.scope = TaggedValues.value(catalog, RelationalNames.SCOPE_TAG).orElse(null);
        l.requestedScope = TaggedValues.value(catalog, RelationalNames.REQUESTED_SCOPE_TAG).orElse(null);
        for (Schema schema : Catalogs.schemas(catalog)) {
            l.schemas.add(schema.getName());
            for (Table table : Schemas.tables(schema)) {
                l.tables.add(qualified(table) + columns(ColumnSets.columns(table)));
                Tables.findPrimaryKey(table)
                        .ifPresent(pk -> l.primaryKeys.add(qualified(table) + columns(PrimaryKeys.columns(pk))));
                for (UniqueConstraint unique : Tables.uniqueConstraints(table)) {
                    if (!(unique instanceof PrimaryKey)) {
                        l.uniqueConstraints.add(qualified(table) + " " + unique.getName()
                                + columns(UniqueConstraints.columns(unique)));
                    }
                }
                for (CheckConstraint check : Tables.checkConstraints(table)) {
                    l.checks.add(qualified(table) + " " + check.getName());
                }
                for (ForeignKey key : Tables.foreignKeys(table)) {
                    l.foreignKeys.add(qualified(table) + " " + key.getName() + columns(ForeignKeys.columns(key))
                            + " -> " + ForeignKeys.targetTable(key).map(Inventory::qualified).orElse("?"));
                }
                for (SQLIndex index : SQLIndexes.spanning(table)) {
                    l.indexes.add(qualified(table) + " " + index.getName() + (index.isIsUnique() ? " unique" : "")
                            + columns(SQLIndexes.columns(index)));
                }
                for (Trigger trigger : table.getTrigger()) {
                    l.triggers.add(qualified(table) + " " + trigger.getName() + " " + trigger.getConditionTiming()
                            + " " + trigger.getEventManipulation());
                }
            }
            for (View view : Schemas.views(schema)) {
                l.views.add(qualified(view) + columns(ColumnSets.columns(view)));
            }
            for (ModelElement element : schema.getOwnedElement()) {
                if (element instanceof Procedure routine) {
                    (routine.getType() == ProcedureType.FUNCTION ? l.functions : l.procedures)
                            .add(qualified(routine) + parameters(routine));
                }
            }
        }
        for (ModelElement element : catalog.getOwnedElement()) {
            if (element instanceof ResponsibleParty party) {
                (PrivilegeStereotypes.isDatabaseRole(party) ? l.roles
                        : PrivilegeStereotypes.isDatabaseUser(party) ? l.users : l.otherParties).add(party.getName());
                for (ModelElement owned : party.getOwnedElement()) {
                    if (owned instanceof Privilege privilege) {
                        l.privileges.add(party.getName() + ": " + privilege(privilege));
                    }
                }
            }
        }
        return l.inventory();
    }

    /**
     * The lists by their names, in the order of the components.
     *
     * @return the lists of the kinds of elements, from {@code schemas} to {@code privileges}
     */
    public Map<String, List<String>> byKind() {
        Map<String, List<String>> kinds = new LinkedHashMap<>();
        kinds.put("schemas", schemas);
        kinds.put("tables", tables);
        kinds.put("views", views);
        kinds.put("primaryKeys", primaryKeys);
        kinds.put("uniqueConstraints", uniqueConstraints);
        kinds.put("checks", checks);
        kinds.put("foreignKeys", foreignKeys);
        kinds.put("indexes", indexes);
        kinds.put("triggers", triggers);
        kinds.put("functions", functions);
        kinds.put("procedures", procedures);
        kinds.put("roles", roles);
        kinds.put("users", users);
        kinds.put("otherParties", otherParties);
        kinds.put("privileges", privileges);
        return kinds;
    }

    /**
     * Prints the scope the catalog was read in, then each kind with the number of its elements and
     * one element per line.
     *
     * @param out where to print
     */
    public void print(PrintStream out) {
        out.println("scope " + scope + (requestedScope == null ? "" : " (asked for " + requestedScope + ")"));
        byKind().forEach((kind, lines) -> {
            out.println(kind + " (" + lines.size() + ")");
            lines.forEach(line -> out.println("  " + line));
        });
    }

    /**
     * How a privilege reads: its action, the columns it is restricted to, what it is on; a
     * membership as {@code MEMBER OF} the role. {@code WITH GRANT OPTION} and
     * {@code WITH ADMIN OPTION} where the grantee may pass it on.
     */
    static String privilege(Privilege privilege) {
        boolean grantable = Boolean.TRUE.equals(privilege.getGrantable());
        return switch (privilege) {
        case TablePrivilege on -> on.getAction().getLiteral()
                + (on.getColumn().isEmpty() ? "" : columns(on.getColumn())) + " ON " + qualified(on.getTable())
                + (grantable ? " WITH GRANT OPTION" : "");
        case ProcedurePrivilege on -> "EXECUTE ON " + qualified(on.getProcedure())
                + (grantable ? " WITH GRANT OPTION" : "");
        case RolePrivilege on -> "MEMBER OF " + on.getRole().getName() + (grantable ? " WITH ADMIN OPTION" : "");
        default -> privilege.getName();
        };
    }

    private static String qualified(ModelElement element) {
        if (element == null) {
            return "?";
        }
        return element.getNamespace() instanceof Schema schema ? schema.getName() + "." + element.getName()
                : element.getName();
    }

    private static String columns(List<Column> columns) {
        return columns.stream().map(Column::getName).collect(Collectors.joining(", ", " (", ")"));
    }

    /** The parameters of a routine, without the result of a function. */
    private static String parameters(Procedure routine) {
        return routine.getParameter().stream().filter(p -> p.getKind() != ParameterDirectionKind.PDK_RETURN)
                .map(ModelElement::getName).collect(Collectors.joining(", ", " (", ")"));
    }

    /** The lists while they are filled. */
    private static final class Lists {
        String scope;
        String requestedScope;
        final List<String> schemas = new ArrayList<>();
        final List<String> tables = new ArrayList<>();
        final List<String> views = new ArrayList<>();
        final List<String> primaryKeys = new ArrayList<>();
        final List<String> uniqueConstraints = new ArrayList<>();
        final List<String> checks = new ArrayList<>();
        final List<String> foreignKeys = new ArrayList<>();
        final List<String> indexes = new ArrayList<>();
        final List<String> triggers = new ArrayList<>();
        final List<String> functions = new ArrayList<>();
        final List<String> procedures = new ArrayList<>();
        final List<String> roles = new ArrayList<>();
        final List<String> users = new ArrayList<>();
        final List<String> otherParties = new ArrayList<>();
        final List<String> privileges = new ArrayList<>();

        Inventory inventory() {
            return new Inventory(scope, requestedScope, sorted(schemas), sorted(tables), sorted(views),
                    sorted(primaryKeys), sorted(uniqueConstraints), sorted(checks), sorted(foreignKeys),
                    sorted(indexes), sorted(triggers), sorted(functions), sorted(procedures), sorted(roles),
                    sorted(users), sorted(otherParties), sorted(privileges));
        }

        private static List<String> sorted(List<String> lines) {
            return lines.stream().sorted().toList();
        }
    }
}
