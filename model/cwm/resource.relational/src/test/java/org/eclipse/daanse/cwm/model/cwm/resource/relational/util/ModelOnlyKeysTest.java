/*********************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 **********************************************************************/
package org.eclipse.daanse.cwm.model.cwm.resource.relational.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selections;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.UniqueConstraint;
import org.junit.jupiter.api.Test;

/**
 * Keys of the model only on the shop: a key marked so stays a key of the model, the database holds none of it, nor a
 * foreign key that references it.
 */
class ModelOnlyKeysTest {

    private final ShopCatalog m = new ShopCatalog();

    /** Unmarked, every key is one the database holds; a documentary key too, which a database may get. */
    @Test
    void anUnmarkedKeyIsHeldByTheDatabase() {
        assertThat(ModelOnlyKeys.isModelOnly(m.pkCustomer)).isFalse();
        assertThat(ModelOnlyKeys.inDatabase(m.pkCustomer)).isTrue();
        assertThat(ModelOnlyKeys.inDatabase(m.fkCustomer)).isTrue();
        assertThat(ModelOnlyKeys.inDatabase(m.pkOrderLog)).as("documentary").isTrue();
        assertThat(ModelOnlyKeys.primaryKeyInDatabase(m.orders)).containsSame(m.pkOrders);
        assertThat(ModelOnlyKeys.foreignKeysInDatabase(m.orders)).containsExactly(m.fkCustomer, m.fkProduct);
        assertThat(ModelOnlyKeys.inDatabase((UniqueConstraint) null)).as("no key").isFalse();
    }

    /** A marked primary key stays the table's key in the model; the database holds it not. */
    @Test
    void aMarkedPrimaryKeyIsAKeyOfTheModelOnly() {
        assertThat(ModelOnlyKeys.mark(m.pkOrders)).isSameAs(m.pkOrders);
        assertThat(TaggedValues.value(m.pkOrders, RelationalRules.MODEL_ONLY_TAG)).contains("true");
        assertThat(ModelOnlyKeys.isModelOnly(m.pkOrders)).isTrue();
        assertThat(Tables.findPrimaryKey(m.orders)).as("the model's key").containsSame(m.pkOrders);
        assertThat(ModelOnlyKeys.primaryKeyInDatabase(m.orders)).as("the database's").isEmpty();
        assertThat(ModelOnlyKeys.uniqueConstraintsInDatabase(m.orders)).isEmpty();
    }

    /** A foreign key that references a key of the model only is none of the database either, marked or not. */
    @Test
    void aForeignKeyToAKeyOfTheModelOnlyIsNoneOfTheDatabase() {
        ModelOnlyKeys.mark(m.pkCustomer);
        assertThat(ModelOnlyKeys.isModelOnly(m.fkCustomer)).as("not marked").isFalse();
        assertThat(ModelOnlyKeys.inDatabase(m.fkCustomer)).as("but references a key the database has not").isFalse();
        assertThat(ModelOnlyKeys.foreignKeysInDatabase(m.orders)).containsExactly(m.fkProduct);
        ModelOnlyKeys.mark(m.fkProduct);
        assertThat(ModelOnlyKeys.foreignKeysInDatabase(m.orders)).isEmpty();
        assertThat(Tables.foreignKeys(m.orders)).as("the model keeps both").containsExactly(m.fkCustomer,
                m.fkProduct);
    }

    /** A unique constraint marked: the customer's email is unique in the model only. */
    @Test
    void aMarkedUniqueConstraintIsLeftOutOfTheDatabase() {
        ModelOnlyKeys.mark(m.uqEmail);
        assertThat(ModelOnlyKeys.uniqueConstraintsInDatabase(m.customer)).containsExactly(m.pkCustomer);
    }

    /** {@code is:modelOnly} selects the marked keys; {@code !is:modelOnly} leaves them out of a part. */
    @Test
    void theRuleSelectsTheMarkedKeys() {
        ModelOnlyKeys.mark(m.pkOrders);
        ModelOnlyKeys.mark(m.fkProduct);
        assertThat(Selections.list(m.shop, Selection.parse(RelationalRules.VOCABULARY, "is:modelOnly"),
                ModelElement.class))
                .contains(m.pkOrders, m.fkProduct).doesNotContain(m.pkCustomer, m.fkCustomer, m.pkOrderLog);
    }
}
