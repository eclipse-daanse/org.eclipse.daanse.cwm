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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Types;
import java.util.Map;
import java.util.Set;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.SQLSimpleType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Columns;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.SQLSimpleTypes;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Tables;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.RolePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.SchemaPrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilege;
import org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege.TablePrivilegeAction;
import org.junit.jupiter.api.Test;

/**
 * Each helper of {@link Privileges} makes one element and hangs it on its containment: a party with its markers in its
 * catalog, the right to read a schema or a table whole or in part, and a membership. The places are those of a shop
 * in Thuringia: a table of places and a table of rents.
 */
class PrivilegesTest {

    private final Catalog shop = Catalogs.create("shop");
    private final SQLSimpleType integer = SQLSimpleTypes.create(shop, "INTEGER", Types.INTEGER);
    private final SQLSimpleType varchar = SQLSimpleTypes.create(shop, "VARCHAR", Types.VARCHAR);
    private final Schema thuringia = Schemas.create(shop, "thuringia");
    private final Table geo = Tables.create(thuringia, "geo");
    private final Column city = Columns.create(geo, "city", varchar);
    private final Column postcode = Columns.create(geo, "postcode", varchar);
    private final Table rent = Tables.create(thuringia, "rent");
    private final Column monthly = Columns.create(rent, "monthly", integer);

    @Test
    void aPartyStandsInItsOwnerWithItsMarkers() {
        ResponsibleParty readers = Privileges.party(shop, "readers", PrivilegeStereotypes.DATABASE_ROLE,
                PrivilegeStereotypes.GUARD_ROLE);
        ResponsibleParty clerks = Privileges.party(shop, "clerks", PrivilegeStereotypes.GUARD_ROLE);

        assertThat(readers.getName()).as("the name of the party").isEqualTo("readers");
        assertThat(readers.getNamespace()).as("the owner of the party").isSameAs(shop);
        assertThat(PrivilegeStereotypes.isDatabaseRole(readers)).as("readers is a role of the database").isTrue();
        assertThat(PrivilegeStereotypes.isGuardRole(readers)).as("readers is a role of the guard").isTrue();
        assertThat(PrivilegeStereotypes.inDatabase(clerks)).as("clerks holds in the database").isFalse();
        assertThat(shop.getOwnedElement()).as("the markers the shop holds").filteredOn(Stereotype.class::isInstance)
                .extracting(e -> e.getName()).containsExactlyInAnyOrder(PrivilegeStereotypes.DATABASE_ROLE,
                        PrivilegeStereotypes.GUARD_ROLE);
        assertThat(PrivilegeModelValidator.check(shop)).as("the findings of the shop").isEmpty();
    }

    @Test
    void aMarkOfNoKindIsRefused() {
        assertThatThrownBy(() -> Privileges.party(shop, "readers", "steward")).as("a mark that is no marker")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("steward");
    }

    @Test
    void theRightToReadASchemaStandsInItsParty() {
        ResponsibleParty readers = Privileges.party(shop, "readers", PrivilegeStereotypes.GUARD_ROLE);

        SchemaPrivilege whole = Privileges.selectSchema(readers, thuringia);

        assertThat(whole.getNamespace()).as("the grantee of the right").isSameAs(readers);
        assertThat(whole.getAction()).as("the action of the right").isEqualTo(TablePrivilegeAction.SELECT);
        assertThat(whole.getSchema()).as("the schema of the right").isSameAs(thuringia);
        assertThat(GuardView.of(readers).schemas()).as("the schemas readers reads whole").containsExactly("thuringia");
    }

    @Test
    void theRightToReadATableIsWholeOrForItsColumns() {
        ResponsibleParty clerks = Privileges.party(shop, "clerks", PrivilegeStereotypes.GUARD_ROLE);

        TablePrivilege places = Privileges.select(clerks, geo);
        TablePrivilege rents = Privileges.select(clerks, rent, monthly);

        assertThat(places.getNamespace()).as("the grantee of the right on geo").isSameAs(clerks);
        assertThat(places.getAction()).as("the action of the right on geo").isEqualTo(TablePrivilegeAction.SELECT);
        assertThat(places.getColumn()).as("the columns of the right on geo, the whole table").isEmpty();
        assertThat(rents.getColumn()).as("the columns of the right on rent").containsExactly(monthly);
        GuardView.Permitted permitted = GuardView.of(clerks);
        assertThat(permitted.tables()).as("the tables clerks reads whole")
                .containsExactly(new GuardView.TableName("thuringia", "geo"));
        assertThat(permitted.columns()).as("the tables clerks reads in part")
                .isEqualTo(Map.of(new GuardView.TableName("thuringia", "rent"), Set.of("monthly")));
        assertThatThrownBy(() -> Privileges.select(clerks, rent, postcode)).as("a column of another table")
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("postcode");
    }

    @Test
    void aMemberHoldsWhatItsRoleHolds() {
        ResponsibleParty readers = Privileges.party(shop, "readers", PrivilegeStereotypes.DATABASE_ROLE);
        Privileges.select(readers, geo, city);
        ResponsibleParty analysts = Privileges.party(shop, "analysts", PrivilegeStereotypes.GUARD_ROLE);

        RolePrivilege membership = Privileges.member(analysts, readers);

        assertThat(membership.getNamespace()).as("the member").isSameAs(analysts);
        assertThat(membership.getRole()).as("the role it is a member of").isSameAs(readers);
        assertThat(GuardView.of(analysts).columns()).as("the columns analysts reads through readers")
                .isEqualTo(Map.of(new GuardView.TableName("thuringia", "geo"), Set.of("city")));
        assertThat(PrivilegeModelValidator.check(shop)).as("the findings of the shop").isEmpty();
    }
}
