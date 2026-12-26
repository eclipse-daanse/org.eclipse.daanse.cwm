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

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.ElementRule;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.RuleVocabulary;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection.Verdict;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.RelationalPackage;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.View;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ModelOnlyKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalNames;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalRules;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Tables;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Views;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Each method of the builder selects what its rule text selects, in- and excluding, on a catalog
 * that holds something of every word: the shop with its grants, and a schema the database keeps for
 * itself with a system table, a temporary table, a materialized view and a tagged value. Every word
 * of the vocabulary has its methods.
 */
class CatalogSelectionTest {

    private static final RuleVocabulary VOCABULARY = PrivilegeRules.VOCABULARY;

    /** A word: a rule text, and the builder methods that include and exclude what it matches. */
    private record Word(String text, UnaryOperator<CatalogSelection.Builder> include,
            UnaryOperator<CatalogSelection.Builder> exclude) {
    }

    private static final Map<String, Word> SELECTORS = Map.ofEntries(
            entry("schema", new Word("schema:sales", b -> b.schema("sales"), b -> b.withoutSchema("sales"))),
            entry("table", new Word("table:orders", b -> b.table("orders"), b -> b.withoutTable("orders"))),
            entry("view", new Word("view:v_*", b -> b.view("v_*"), b -> b.withoutView("v_*"))),
            entry("name", new Word("name:*_log", b -> b.name("*_log"), b -> b.withoutName("*_log"))),
            entry("path", new Word("path:shop.sales.orders", b -> b.path("shop.sales.orders"),
                    b -> b.withoutPath("shop.sales.orders"))),
            entry("kind", new Word("kind:Table", b -> b.kind(RelationalPackage.Literals.TABLE),
                    b -> b.withoutKind(RelationalPackage.Literals.TABLE))),
            entry("tag", new Word("tag:audit=yes", b -> b.tag("audit", "yes"), b -> b.withoutTag("audit", "yes"))),
            entry("stereotype", new Word("stereotype:" + PrivilegeStereotypes.DATABASE_ROLE,
                    b -> b.stereotype(PrivilegeStereotypes.DATABASE_ROLE),
                    b -> b.withoutStereotype(PrivilegeStereotypes.DATABASE_ROLE))),
            entry("party", new Word("party:shop_*", b -> b.party("shop_*"), b -> b.withoutParty("shop_*"))));

    private static final Map<String, Word> NAMES = Map.ofEntries(
            named("table", CatalogSelection.Builder::tables, CatalogSelection.Builder::withoutTables),
            named("view", CatalogSelection.Builder::views, CatalogSelection.Builder::withoutViews),
            named("system", CatalogSelection.Builder::systemTables, CatalogSelection.Builder::withoutSystemTables),
            named("systemSchema", CatalogSelection.Builder::systemSchemas,
                    CatalogSelection.Builder::withoutSystemSchemas),
            named("temporary", CatalogSelection.Builder::temporaryTables,
                    CatalogSelection.Builder::withoutTemporaryTables),
            named("materialized", CatalogSelection.Builder::materializedViews,
                    CatalogSelection.Builder::withoutMaterializedViews),
            named("primaryKey", CatalogSelection.Builder::primaryKeys, CatalogSelection.Builder::withoutPrimaryKeys),
            named("unique", CatalogSelection.Builder::uniques, CatalogSelection.Builder::withoutUniques),
            named("check", CatalogSelection.Builder::checks, CatalogSelection.Builder::withoutChecks),
            named("foreignKey", CatalogSelection.Builder::foreignKeys, CatalogSelection.Builder::withoutForeignKeys),
            named("constraint", CatalogSelection.Builder::constraints, CatalogSelection.Builder::withoutConstraints),
            named("index", CatalogSelection.Builder::indexes, CatalogSelection.Builder::withoutIndexes),
            named("trigger", CatalogSelection.Builder::triggers, CatalogSelection.Builder::withoutTriggers),
            named("compound", CatalogSelection.Builder::compoundTriggers,
                    CatalogSelection.Builder::withoutCompoundTriggers),
            named("procedure", CatalogSelection.Builder::procedures, CatalogSelection.Builder::withoutProcedures),
            named("comment", CatalogSelection.Builder::comments, CatalogSelection.Builder::withoutComments),
            named("documentary", CatalogSelection.Builder::documentary, CatalogSelection.Builder::withoutDocumentary),
            named("modelOnly", CatalogSelection.Builder::modelOnly, CatalogSelection.Builder::withoutModelOnly),
            named("privilege", CatalogSelection.Builder::privileges, CatalogSelection.Builder::withoutPrivileges),
            named("role", CatalogSelection.Builder::roles, CatalogSelection.Builder::withoutRoles),
            named("user", CatalogSelection.Builder::users, CatalogSelection.Builder::withoutUsers),
            named("guard", CatalogSelection.Builder::guards, CatalogSelection.Builder::withoutGuards));

    private static Map.Entry<String, Word> named(String name, UnaryOperator<CatalogSelection.Builder> include,
            UnaryOperator<CatalogSelection.Builder> exclude) {
        return entry(name, new Word("is:" + name, include, exclude));
    }

    @Test
    void everySelectorOfTheVocabularyHasItsMethods() {
        Set<String> selectors = new TreeSet<>(VOCABULARY.selectors());
        selectors.remove("is");

        assertThat(SELECTORS.keySet()).containsExactlyInAnyOrderElementsOf(selectors);
    }

    @Test
    void everyNameOfTheVocabularyHasItsMethods() {
        assertThat(NAMES.keySet()).containsExactlyInAnyOrderElementsOf(VOCABULARY.rules());
    }

    @TestFactory
    Stream<DynamicTest> eachMethodSelectsWhatItsTextSelects() {
        return Stream.concat(SELECTORS.values().stream(), NAMES.values().stream())
                .flatMap(word -> Stream.of(
                        DynamicTest.dynamicTest(word.text(),
                                () -> assertSameSelection(word.include().apply(CatalogSelection.builder()).build(),
                                        Selection.parse(VOCABULARY, word.text()))),
                        DynamicTest.dynamicTest("!" + word.text(),
                                () -> assertSameSelection(word.exclude().apply(CatalogSelection.builder()).build(),
                                        Selection.parse(VOCABULARY, "!" + word.text())))));
    }

    @Test
    void aTagWithoutValueIsTheTextWithoutValue() {
        assertSameSelection(CatalogSelection.builder().tag("audit").build(), Selection.parse(VOCABULARY, "tag:audit"));
        assertSameSelection(CatalogSelection.builder().withoutTag("audit").build(),
                Selection.parse(VOCABULARY, "!tag:audit"));
    }

    @Test
    void eachGlobIsARule() {
        Selection byMethod = CatalogSelection.builder().withoutSchema("stock", "sys").build();

        assertThat(byMethod.excludes()).extracting(ElementRule::describe).containsExactly("schema:stock",
                "schema:sys");
        assertSameSelection(byMethod, Selection.parse(VOCABULARY, "!schema:stock", "!schema:sys"));
    }

    @Test
    void theExampleOfTheBuilderIsItsTexts() {
        Selection byMethod = CatalogSelection.builder().schema("sales", "stock").withoutSystemSchemas()
                .party("shop*").withoutTable("tmp_*").withoutPrivileges().build();

        assertSameSelection(byMethod, Selection.parse(VOCABULARY, "schema:sales", "schema:stock", "!is:systemSchema",
                "party:shop*", "!table:tmp_*", "!is:privilege"));
    }

    @Test
    void anEmptyBuilderSelectsEverything() {
        assertThat(CatalogSelection.builder().build()).isSameAs(Selection.all());
    }

    /**
     * The same rules, read the same in reports, and the same verdict on every element of the catalog;
     * the text's selection decides on something there, so that the comparison says something.
     */
    private static void assertSameSelection(Selection byMethod, Selection byText) {
        assertThat(byMethod.includes()).extracting(ElementRule::describe)
                .containsExactlyElementsOf(byText.includes().stream().map(ElementRule::describe).toList());
        assertThat(byMethod.excludes()).extracting(ElementRule::describe)
                .containsExactlyElementsOf(byText.excludes().stream().map(ElementRule::describe).toList());
        List<ModelElement> elements = elements();
        boolean decides = false;
        for (ModelElement element : elements) {
            Verdict text = byText.verdictOf(element);
            Verdict method = byMethod.verdictOf(element);
            assertThat(method.excluded()).as("excluded: %s", element).isEqualTo(text.excluded());
            assertThat(method.included()).as("included: %s", element).isEqualTo(text.included());
            decides |= text.excluded() || text.included();
        }
        assertThat(decides).as("%s decides on an element of the catalog", byText).isTrue();
        for (EClass kind : kinds(elements)) {
            assertThat(byMethod.mayInclude(kind)).as("may include %s", kind.getName())
                    .isEqualTo(byText.mayInclude(kind));
            assertThat(byMethod.excludesKind(kind)).as("excludes %s", kind.getName())
                    .isEqualTo(byText.excludesKind(kind));
        }
    }

    /**
     * The shop with its grants, a role of the guard, a system schema with a system table, a temporary table, a
     * materialized view, a compound trigger.
     */
    private static List<ModelElement> elements() {
        ShopWithGrants shop = new ShopWithGrants();
        Schema sys = Schemas.create(shop.shop, "sys");
        TaggedValues.set(sys, RelationalNames.SYSTEM_SCHEMA_TAG, "true");
        Table dictionary = Tables.create(sys, "dictionary");
        dictionary.setIsSystem(true);
        Table scratch = Tables.create(shop.sales, "tmp_scratch");
        scratch.setIsTemporary(true);
        View totals = Views.create(shop.sales, "mv_totals", "SELECT 1");
        TaggedValues.set(totals, RelationalRules.MATERIALIZED_TAG, "true");
        TaggedValues.set(shop.orders, "audit", "yes");
        TaggedValues.set(shop.trigger, RelationalRules.COMPOUND_TAG, "INSERT OR UPDATE");
        ModelOnlyKeys.mark(Tables.findPrimaryKey(shop.orders).orElseThrow());
        Stereotype guard = PrivilegeStereotypes.create(PrivilegeStereotypes.GUARD_ROLE);
        shop.shop.getOwnedElement().add(guard);
        ResponsibleParty analysts = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        analysts.setName("analysts");
        shop.shop.getOwnedElement().add(analysts);
        guard.getExtendedElement().add(analysts);
        List<ModelElement> elements = new ArrayList<>();
        elements.add(shop.shop);
        shop.shop.eAllContents().forEachRemaining(e -> {
            if (e instanceof ModelElement element) {
                elements.add(element);
            }
        });
        return elements;
    }

    private static Set<EClass> kinds(List<? extends EObject> elements) {
        Set<EClass> kinds = new LinkedHashSet<>();
        elements.forEach(e -> kinds.add(e.eClass()));
        return kinds;
    }
}
