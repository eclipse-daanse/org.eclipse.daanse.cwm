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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Columns;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.SQLSimpleTypes;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Tables;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.PrivilegeFactory;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.SchemaPrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilegeAction;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.GuardView.Permitted;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.util.GuardView.TableName;
import org.junit.jupiter.api.Test;

/**
 * The three ways to keep the rights of the guard, over the shop of {@link ShopWithGrants} (shop_reader: SELECT on
 * sales.customer, sales.orders, sales.order_log and stock.product; shop_writer: INSERT and UPDATE (qty) on orders,
 * member of shop_reader).
 */
class GuardViewTest {

    private static final PrivilegeFactory PF = PrivilegeFactory.eINSTANCE;

    private final ShopWithGrants m = new ShopWithGrants();
    private final Stereotype guardRole = marker(m.shop, PrivilegeStereotypes.GUARD_ROLE);

    @Test
    void sameOnePartyIsARoleOfTheDatabaseAndOfTheGuard() {
        guardRole.getExtendedElement().add(m.reader);
        assertThat(PrivilegeStereotypes.isDatabaseRole(m.reader)).isTrue();
        assertThat(PrivilegeStereotypes.isGuardRole(m.reader)).isTrue();

        Permitted reader = GuardView.of(m.reader);
        assertThat(reader.schemas()).isEmpty();
        assertThat(reader.tables()).containsExactlyInAnyOrder(new TableName("sales", "customer"),
                new TableName("sales", "orders"), new TableName("sales", "order_log"),
                new TableName("stock", "product"));
        assertThat(reader.columns()).isEmpty();
        assertThat(reader.table("sales", "customer")).isTrue();
        assertThat(reader.column("sales", "customer", "email")).isTrue();
        assertThat(reader.table("sales", "v_customer_orders")).isFalse();
        assertThat(PrivilegeModelValidator.check(m.shop)).isEmpty();
    }

    @Test
    void derivedARoleOfTheGuardIsAMemberOfARoleOfTheDatabaseAndHasRightsOfItsOwn() {
        ResponsibleParty analysts = party(m.shop, "analysts", guardRole);
        member(analysts, m.writer);
        SchemaPrivilege onStock = PF.createSchemaPrivilege();
        onStock.setAction(TablePrivilegeAction.SELECT);
        onStock.setSchema(m.stock);
        analysts.getOwnedElement().add(onStock);
        TablePrivilege someColumns = select(m.customer);
        someColumns.getColumn().add(m.customerName);
        analysts.getOwnedElement().add(someColumns);

        Permitted view = GuardView.of(analysts);
        assertThat(view.schemas()).containsExactly("stock");
        // stock.product is read with the schema; the customer whole through shop_reader, its name column granted too
        assertThat(view.tables()).containsExactlyInAnyOrder(new TableName("sales", "customer"),
                new TableName("sales", "orders"), new TableName("sales", "order_log"));
        assertThat(view.columns()).isEmpty();
        assertThat(view.table("stock", "a table added later")).isTrue();
        assertThat(GuardView.of(analysts, TablePrivilegeAction.UPDATE).columns())
                .containsExactly(Map.entry(new TableName("sales", "orders"), Set.of("qty")));
        assertThat(PrivilegeStereotypes.inDatabase(analysts)).isFalse();
        assertThat(PrivilegeModelValidator.check(m.shop)).isEmpty();
    }

    @Test
    void separateTheGuardHasARelationalModelOfItsOwn() {
        // the guard's model names the database's tables; it is neither the database nor a mapping
        Catalog guardModel = Catalogs.create("guard");
        Stereotype ownGuardRole = marker(guardModel, PrivilegeStereotypes.GUARD_ROLE);
        Schema sales = Schemas.create(guardModel, "sales");
        Table customer = Tables.create(sales, "customer");
        Columns.create(customer, "id", SQLSimpleTypes.ownedIn(guardModel, "INTEGER"));
        Column name = Columns.create(customer, "name",
                SQLSimpleTypes.ownedIn(guardModel, "VARCHAR"));
        ResponsibleParty clerks = party(guardModel, "clerks", ownGuardRole);
        TablePrivilege names = select(customer);
        names.getColumn().add(name);
        clerks.getOwnedElement().add(names);

        Permitted view = GuardView.of(clerks);
        assertThat(view.schemas()).isEmpty();
        assertThat(view.tables()).isEmpty();
        assertThat(view.columns()).containsExactly(Map.entry(new TableName("sales", "customer"), Set.of("name")));
        assertThat(view.column("sales", "customer", "name")).isTrue();
        assertThat(view.column("sales", "customer", "id")).isFalse();
        assertThat(PrivilegeModelValidator.check(guardModel)).isEmpty();
        assertThat(GuardView.of(clerks).equals(view)).isTrue();
    }

    @Test
    void onlyARoleOfTheGuardHasAView() {
        assertThatThrownBy(() -> GuardView.of(m.reader)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("no role of the guard: shop_reader");
    }

    private static Stereotype marker(Catalog catalog, String name) {
        Stereotype stereotype = PrivilegeStereotypes.create(name);
        catalog.getOwnedElement().add(stereotype);
        return stereotype;
    }

    private static ResponsibleParty party(Catalog catalog, String name, Stereotype marker) {
        ResponsibleParty party = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        party.setName(name);
        catalog.getOwnedElement().add(party);
        marker.getExtendedElement().add(party);
        return party;
    }

    private static TablePrivilege select(Table table) {
        TablePrivilege privilege = PF.createTablePrivilege();
        privilege.setAction(TablePrivilegeAction.SELECT);
        privilege.setTable(table);
        return privilege;
    }

    private static void member(ResponsibleParty member, ResponsibleParty role) {
        RolePrivilege membership = PF.createRolePrivilege();
        membership.setRole(role);
        member.getOwnedElement().add(membership);
    }
}
