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

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.eclipse.daanse.cwm.model.cwm.foundation.keysindexes.UniqueKey;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.ForeignKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.PrimaryKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.UniqueConstraint;

/**
 * Keys that hold in the model only: a primary key, a unique constraint or a foreign key tagged
 * {@value RelationalRules#MODEL_ONLY_TAG} = {@code true}. The model reads it as a key, an OLAP mapping joins and
 * identifies members by it; the database has no such constraint and gets none, as where the rows are not unique for
 * it on purpose or the database keeps no constraints. The DDL generator writes none, a comparison of catalogs and the
 * plan of changes leave it out, an export does not create it. A foreign key that references a key the database does
 * not hold is not held by the database either, marked or not: no database takes such a reference.
 */
public final class ModelOnlyKeys {

    private ModelOnlyKeys() {
    }

    /** Marks {@code key}, a primary key or a unique constraint, as holding in the model only. */
    public static <K extends UniqueConstraint> K mark(K key) {
        TaggedValues.set(Objects.requireNonNull(key, "key"), RelationalRules.MODEL_ONLY_TAG, "true");
        return key;
    }

    /** Marks {@code key}, a foreign key, as holding in the model only. */
    public static ForeignKey mark(ForeignKey key) {
        TaggedValues.set(Objects.requireNonNull(key, "key"), RelationalRules.MODEL_ONLY_TAG, "true");
        return key;
    }

    /** Whether {@code key} is marked as holding in the model only. */
    public static boolean isModelOnly(ModelElement key) {
        return key != null && RelationalRules.MODEL_ONLY.test(key);
    }

    /**
     * Whether the database holds {@code key}: it is not marked as holding in the model only, and for a foreign key the
     * key it references is held as well.
     */
    public static boolean inDatabase(ModelElement key) {
        if (key == null || isModelOnly(key)) {
            return false;
        }
        if (key instanceof ForeignKey fk) {
            UniqueKey referenced = fk.getUniqueKey();
            return referenced == null || !isModelOnly(referenced);
        }
        return true;
    }

    /** The elements of {@code keys} the database holds, in their order. */
    public static <K extends ModelElement> List<K> inDatabase(List<K> keys) {
        return keys.stream().filter(ModelOnlyKeys::inDatabase).toList();
    }

    /** The primary key of {@code table} where the database holds it. */
    public static Optional<PrimaryKey> primaryKeyInDatabase(Table table) {
        return Tables.findPrimaryKey(table).filter(ModelOnlyKeys::inDatabase);
    }

    /** The unique constraints of {@code table}, its primary key among them, that the database holds. */
    public static List<UniqueConstraint> uniqueConstraintsInDatabase(Table table) {
        return inDatabase(Tables.uniqueConstraints(table));
    }

    /** The foreign keys of {@code table} the database holds. */
    public static List<ForeignKey> foreignKeysInDatabase(Table table) {
        return inDatabase(Tables.foreignKeys(table));
    }
}
