/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.daanse.cwm.resource.relational.load.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationPackage;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.util.BusinessInformationRules;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.ElementRules;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalRules;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.internal.CwmLoaderImpl;
import org.eclipse.daanse.sql.jdbc.api.SchemaFilter;
import org.junit.jupiter.api.Test;

/**
 * The schemas the loader tells a snapshot to leave unread: those the selection leaves out as a
 * whole, decided as the load decides on a schema, in a catalog named as the load names it.
 */
class CwmLoaderSchemaFilterTest {

    private final CwmLoaderImpl loader = new CwmLoaderImpl();

    @Test
    void withoutRulesEverySchemaIsRead() {
        assertThat(filter(Selection.all())).isSameAs(SchemaFilter.EVERY_SCHEMA);
    }

    @Test
    void anExcludeRuleOnTheSchemaLeavesItUnread() {
        for (String rule : new String[] { "!schema:SYS", "!name:SYS", "!path:shop.SYS", "!schema:shop.SYS",
                "!schema:S?S" }) {
            SchemaFilter filter = filter(rules(rule));
            assertThat(filter.reads("SYS", false)).as(rule).isFalse();
            assertThat(filter.reads("SHOP", false)).as(rule).isTrue();
        }
    }

    @Test
    void anExcludeRuleThatNamesAnotherCatalogLeavesTheSchemaRead() {
        assertThat(filter(rules("!schema:other.SYS")).reads("SYS", false)).isTrue();
        assertThat(filter(rules("!path:other.SYS")).reads("SYS", false)).isTrue();
    }

    @Test
    void whereEveryIncludeRuleIsBoundToSchemasOnlyTheirSchemasAreRead() {
        SchemaFilter filter = filter(rules("schema:SHOP", "schema:shop.STOCK"));

        assertThat(filter.reads("SHOP", false)).isTrue();
        assertThat(filter.reads("STOCK", false)).isTrue();
        assertThat(filter.reads("SYS", false)).isFalse();
    }

    /** A party is no part of a schema: a rule on parties beside the schema rules reads no other schema. */
    @Test
    void aRuleOnPartiesBesideTheSchemaRulesReadsNoOtherSchema() {
        SchemaFilter filter = filter(Selection.builder().include(RelationalRules.inSchema("SHOP"),
                ElementRules.kind(BusinessinformationPackage.Literals.RESPONSIBLE_PARTY)).build());

        assertThat(filter.reads("SHOP", false)).isTrue();
        assertThat(filter.reads("SYS", false)).isFalse();
    }

    @Test
    void anIncludeRuleThatMayReachIntoAnySchemaReadsThemAll() {
        for (String rule : new String[] { "table:ORDERS", "view:V_*", "name:*", "kind:Table", "is:system",
                "is:procedure", "tag:x" }) {
            assertThat(filter(rules("schema:SHOP", rule)).reads("SYS", false)).as(rule).isTrue();
        }
    }

    @Test
    void theSchemasOfTheDatabaseAreToldByTheirMark() {
        SchemaFilter without = filter(rules("!is:systemSchema"));
        SchemaFilter only = filter(rules("is:systemSchema"));

        assertThat(without.reads("SYS", true)).isFalse();
        assertThat(without.reads("SHOP", false)).isTrue();
        assertThat(only.reads("SYS", true)).isTrue();
        assertThat(only.reads("SHOP", false)).isFalse();
    }

    @Test
    void anExcludedKindLeavesTheSchemasRead() {
        assertThat(filter(rules("!is:table")).reads("SHOP", false)).isTrue();
    }

    @Test
    void withoutACatalogNameTheCatalogIsNamedAfterTheProduct() {
        SchemaFilter filter = loader.schemaFilter(JdbcToCwmConfig.defaults().withSelection(rules("!path:H2.SYS")),
                "H2");

        assertThat(filter.reads("SYS", false)).isFalse();
        assertThat(filter.reads("SHOP", false)).isTrue();
    }

    private SchemaFilter filter(Selection selection) {
        return loader.schemaFilter(JdbcToCwmConfig.defaults().withCatalogName("shop").withSelection(selection), "H2");
    }

    private static Selection rules(String... rules) {
        return Selection.parse(RelationalRules.VOCABULARY.with(BusinessInformationRules.VOCABULARY), rules);
    }
}
