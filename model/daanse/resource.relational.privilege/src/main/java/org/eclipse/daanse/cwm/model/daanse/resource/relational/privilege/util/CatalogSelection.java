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

import java.util.Objects;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.ElementRule;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.RuleVocabulary;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.emf.ecore.EClass;

/**
 * A {@link Selection} of a catalog read from a database, written with methods instead of rule texts.
 * For each selector and each {@code is:} name of {@link PrivilegeRules#VOCABULARY} there is a method
 * that includes and one, {@code without…}, that excludes; each adds the rule its text parses to, so
 *
 * <pre>{@code
 * Selection selection = CatalogSelection.builder().schema("SHOP", "STOCK").withoutSystemSchemas()
 *         .party("SHOP*").withoutTable("tmp_*").withoutPrivileges().build();
 * }</pre>
 *
 * <p>
 * is the selection of the texts {@code schema:SHOP}, {@code schema:STOCK}, {@code !is:systemSchema},
 * {@code party:SHOP*}, {@code !table:tmp_*} and {@code !is:privilege}. A method that takes globs adds
 * one rule for each.
 * </p>
 */
public final class CatalogSelection {

    private static final RuleVocabulary VOCABULARY = PrivilegeRules.VOCABULARY;

    private CatalogSelection() {
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Collects the rules; {@link #build()} gives the selection. */
    public static final class Builder {

        private final Selection.Builder rules = Selection.builder();

        private Builder() {
        }

        /** Includes what {@code rules} match, rules of one's own among them. */
        public Builder include(ElementRule... rules) {
            this.rules.include(rules);
            return this;
        }

        /** Excludes what {@code rules} match, with everything below it. */
        public Builder exclude(ElementRule... rules) {
            this.rules.exclude(rules);
            return this;
        }

        public Selection build() {
            return rules.build();
        }

        // --- selectors ------------------------------------------------------------------------

        /** {@code schema:<glob>}: the schemas named so, {@code catalog.schema} also naming the catalog. */
        public Builder schema(String... globs) {
            return add(false, "schema", globs);
        }

        /** {@code !schema:<glob>}. */
        public Builder withoutSchema(String... globs) {
            return add(true, "schema", globs);
        }

        /** {@code table:<glob>}: the tables named so, with the indexes and triggers on them. */
        public Builder table(String... globs) {
            return add(false, "table", globs);
        }

        /** {@code !table:<glob>}. */
        public Builder withoutTable(String... globs) {
            return add(true, "table", globs);
        }

        /** {@code view:<glob>}: the views named so, with the indexes on them. */
        public Builder view(String... globs) {
            return add(false, "view", globs);
        }

        /** {@code !view:<glob>}. */
        public Builder withoutView(String... globs) {
            return add(true, "view", globs);
        }

        /** {@code name:<glob>}: whatever is named so. */
        public Builder name(String... globs) {
            return add(false, "name", globs);
        }

        /** {@code !name:<glob>}. */
        public Builder withoutName(String... globs) {
            return add(true, "name", globs);
        }

        /** {@code path:<glob>}: what lies at the path, names joined by {@code .}. */
        public Builder path(String... globs) {
            return add(false, "path", globs);
        }

        /** {@code !path:<glob>}. */
        public Builder withoutPath(String... globs) {
            return add(true, "path", globs);
        }

        /** {@code kind:<name>}: the instances of each class, by its name. */
        public Builder kind(EClass... kinds) {
            return add(false, "kind", names(kinds));
        }

        /** {@code !kind:<name>}. */
        public Builder withoutKind(EClass... kinds) {
            return add(true, "kind", names(kinds));
        }

        /** {@code tag:<tag>}: what carries the tagged value, whatever its value. */
        public Builder tag(String tag) {
            return add(false, "tag", tag);
        }

        /** {@code !tag:<tag>}. */
        public Builder withoutTag(String tag) {
            return add(true, "tag", tag);
        }

        /** {@code tag:<tag>=<value>}. */
        public Builder tag(String tag, String value) {
            return add(false, "tag", tagged(tag, value));
        }

        /** {@code !tag:<tag>=<value>}. */
        public Builder withoutTag(String tag, String value) {
            return add(true, "tag", tagged(tag, value));
        }

        /** {@code stereotype:<name>}: what a stereotype of that name extends. */
        public Builder stereotype(String... names) {
            return add(false, "stereotype", names);
        }

        /** {@code !stereotype:<name>}. */
        public Builder withoutStereotype(String... names) {
            return add(true, "stereotype", names);
        }

        /** {@code party:<glob>}: the roles, users and other grantees named so. */
        public Builder party(String... globs) {
            return add(false, "party", globs);
        }

        /** {@code !party:<glob>}. */
        public Builder withoutParty(String... globs) {
            return add(true, "party", globs);
        }

        // --- is: ------------------------------------------------------------------------------

        /** {@code is:table}. */
        public Builder tables() {
            return add(false, "is", "table");
        }

        /** {@code !is:table}. */
        public Builder withoutTables() {
            return add(true, "is", "table");
        }

        /** {@code is:view}, materialized views included. */
        public Builder views() {
            return add(false, "is", "view");
        }

        /** {@code !is:view}. */
        public Builder withoutViews() {
            return add(true, "is", "view");
        }

        /** {@code is:system}: the tables the database keeps for itself. */
        public Builder systemTables() {
            return add(false, "is", "system");
        }

        /** {@code !is:system}. */
        public Builder withoutSystemTables() {
            return add(true, "is", "system");
        }

        /** {@code is:systemSchema}: the schemas the database keeps for itself, with all they hold. */
        public Builder systemSchemas() {
            return add(false, "is", "systemSchema");
        }

        /** {@code !is:systemSchema}. */
        public Builder withoutSystemSchemas() {
            return add(true, "is", "systemSchema");
        }

        /** {@code is:temporary}: temporary tables. */
        public Builder temporaryTables() {
            return add(false, "is", "temporary");
        }

        /** {@code !is:temporary}. */
        public Builder withoutTemporaryTables() {
            return add(true, "is", "temporary");
        }

        /** {@code is:materialized}: the views whose rows the database stores. */
        public Builder materializedViews() {
            return add(false, "is", "materialized");
        }

        /** {@code !is:materialized}. */
        public Builder withoutMaterializedViews() {
            return add(true, "is", "materialized");
        }

        /** {@code is:primaryKey}. */
        public Builder primaryKeys() {
            return add(false, "is", "primaryKey");
        }

        /** {@code !is:primaryKey}. */
        public Builder withoutPrimaryKeys() {
            return add(true, "is", "primaryKey");
        }

        /** {@code is:unique}: unique constraints that are no primary key. */
        public Builder uniques() {
            return add(false, "is", "unique");
        }

        /** {@code !is:unique}. */
        public Builder withoutUniques() {
            return add(true, "is", "unique");
        }

        /** {@code is:check}. */
        public Builder checks() {
            return add(false, "is", "check");
        }

        /** {@code !is:check}. */
        public Builder withoutChecks() {
            return add(true, "is", "check");
        }

        /** {@code is:foreignKey}. */
        public Builder foreignKeys() {
            return add(false, "is", "foreignKey");
        }

        /** {@code !is:foreignKey}. */
        public Builder withoutForeignKeys() {
            return add(true, "is", "foreignKey");
        }

        /** {@code is:constraint}: unique constraints, checks and foreign keys; not primary keys. */
        public Builder constraints() {
            return add(false, "is", "constraint");
        }

        /** {@code !is:constraint}. */
        public Builder withoutConstraints() {
            return add(true, "is", "constraint");
        }

        /** {@code is:index}. */
        public Builder indexes() {
            return add(false, "is", "index");
        }

        /** {@code !is:index}. */
        public Builder withoutIndexes() {
            return add(true, "is", "index");
        }

        /** {@code is:trigger}. */
        public Builder triggers() {
            return add(false, "is", "trigger");
        }

        /** {@code !is:trigger}. */
        public Builder withoutTriggers() {
            return add(true, "is", "trigger");
        }

        /** {@code is:compound}: Oracle's compound triggers, tagged {@code compound}. */
        public Builder compoundTriggers() {
            return add(false, "is", "compound");
        }

        /** {@code !is:compound}: as for a database that has no compound triggers. */
        public Builder withoutCompoundTriggers() {
            return add(true, "is", "compound");
        }

        /** {@code is:procedure}: procedures and functions. */
        public Builder procedures() {
            return add(false, "is", "procedure");
        }

        /** {@code !is:procedure}. */
        public Builder withoutProcedures() {
            return add(true, "is", "procedure");
        }

        /** {@code is:comment}: the descriptions that hold the comments. */
        public Builder comments() {
            return add(false, "is", "comment");
        }

        /** {@code !is:comment}. */
        public Builder withoutComments() {
            return add(true, "is", "comment");
        }

        /** {@code is:documentary}: what is documentation only. */
        public Builder documentary() {
            return add(false, "is", "documentary");
        }

        /** {@code !is:documentary}. */
        public Builder withoutDocumentary() {
            return add(true, "is", "documentary");
        }

        /** {@code is:modelOnly}: the keys that hold in the model only, which the database has not. */
        public Builder modelOnly() {
            return add(false, "is", "modelOnly");
        }

        /** {@code !is:modelOnly}. */
        public Builder withoutModelOnly() {
            return add(true, "is", "modelOnly");
        }

        /** {@code is:privilege}: table, procedure and role privileges. */
        public Builder privileges() {
            return add(false, "is", "privilege");
        }

        /** {@code !is:privilege}. */
        public Builder withoutPrivileges() {
            return add(true, "is", "privilege");
        }

        /** {@code is:role}. */
        public Builder roles() {
            return add(false, "is", "role");
        }

        /** {@code !is:role}. */
        public Builder withoutRoles() {
            return add(true, "is", "role");
        }

        /** {@code is:user}. */
        public Builder users() {
            return add(false, "is", "user");
        }

        /** {@code !is:user}. */
        public Builder withoutUsers() {
            return add(true, "is", "user");
        }

        /** {@code is:guard}: the roles of the guard of the server. */
        public Builder guards() {
            return add(false, "is", "guard");
        }

        /** {@code !is:guard}. */
        public Builder withoutGuards() {
            return add(true, "is", "guard");
        }

        // --- the rules of the vocabulary ------------------------------------------------------

        /** The rule of each text {@code selector:pattern}, included or excluded. */
        private Builder add(boolean exclude, String selector, String... patterns) {
            Objects.requireNonNull(patterns, "patterns");
            for (String pattern : patterns) {
                ElementRule rule = VOCABULARY.parse(selector + ":" + Objects.requireNonNull(pattern, selector));
                if (exclude) {
                    rules.exclude(rule);
                } else {
                    rules.include(rule);
                }
            }
            return this;
        }

        private static String[] names(EClass... kinds) {
            Objects.requireNonNull(kinds, "kinds");
            String[] names = new String[kinds.length];
            for (int i = 0; i < kinds.length; i++) {
                names[i] = Objects.requireNonNull(kinds[i], "kind").getName();
            }
            return names;
        }

        private static String tagged(String tag, String value) {
            return Objects.requireNonNull(tag, "tag") + "=" + Objects.requireNonNull(value, "value");
        }
    }
}
