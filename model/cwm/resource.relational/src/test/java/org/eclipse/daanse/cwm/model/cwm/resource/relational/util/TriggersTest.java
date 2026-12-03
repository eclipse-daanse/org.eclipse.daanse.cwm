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
package org.eclipse.daanse.cwm.model.cwm.resource.relational.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.RelationalFactory;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.RelationalPackage;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.EventManipulationType;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.Test;

class TriggersTest {

    private final Catalog shop = Catalogs.create("shop");
    private final Schema sales = Schemas.create(shop, "sales");
    private final Table stock = Tables.create(sales, "stock");

    @Test
    void aCompoundTriggerNamesItsEventsInItsMark() {
        Trigger trigger = trigger("trg_stock");
        Triggers.markCompound(trigger, List.of(EventManipulationType.UPDATE, EventManipulationType.INSERT));

        assertThat(TaggedValues.value(trigger, RelationalRules.COMPOUND_TAG)).contains("UPDATE OR INSERT");
        assertThat(trigger.getEventManipulation()).as("CWM's one event").isEqualTo(EventManipulationType.UPDATE);
        assertThat(Triggers.isCompound(trigger)).isTrue();
        assertThat(RelationalRules.COMPOUND_TRIGGERS.test(trigger)).isTrue();
        assertThat(Triggers.events(trigger)).containsExactly(EventManipulationType.UPDATE,
                EventManipulationType.INSERT);
    }

    @Test
    void anyOtherTriggerFiresOnItsEvent() {
        Trigger trigger = trigger("trg_stock");
        trigger.setEventManipulation(EventManipulationType.DELETE);

        assertThat(Triggers.isCompound(trigger)).isFalse();
        assertThat(Triggers.events(trigger)).containsExactly(EventManipulationType.DELETE);
    }

    @Test
    void theMarkIsReadWordByWord() {
        Trigger trigger = trigger("trg_stock");
        trigger.setEventManipulation(EventManipulationType.DELETE);

        TaggedValues.set(trigger, RelationalRules.COMPOUND_TAG, " delete or Update OR TRUNCATE or delete ");
        assertThat(Triggers.events(trigger)).containsExactly(EventManipulationType.DELETE,
                EventManipulationType.UPDATE);

        TaggedValues.set(trigger, RelationalRules.COMPOUND_TAG, "true");
        assertThat(Triggers.isCompound(trigger)).as("compound, whatever the value").isTrue();
        assertThat(Triggers.events(trigger)).as("naming no event").containsExactly(EventManipulationType.DELETE);
    }

    @Test
    void aCompoundTriggerFiresOnAnEvent() {
        Trigger trigger = trigger("trg_stock");
        assertThatThrownBy(() -> Triggers.markCompound(trigger, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theMarkSurvivesXmi() throws IOException {
        Trigger trigger = trigger("trg_stock");
        Triggers.markCompound(trigger, List.of(EventManipulationType.INSERT, EventManipulationType.DELETE));

        RelationalPackage.eINSTANCE.eClass();
        Resource out = new XMIResourceImpl(URI.createURI("mem:/shop.xmi"));
        out.getContents().add(shop);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        out.save(bytes, Map.of());
        Resource in = new XMIResourceImpl(URI.createURI("mem:/shop.xmi"));
        in.load(new ByteArrayInputStream(bytes.toByteArray()), Map.of());

        Trigger loaded = Schemas.tables(Catalogs.schemas((Catalog) in.getContents().get(0)).get(0)).get(0)
                .getTrigger().get(0);
        assertThat(Triggers.isCompound(loaded)).isTrue();
        assertThat(Triggers.events(loaded)).containsExactly(EventManipulationType.INSERT,
                EventManipulationType.DELETE);
    }

    private Trigger trigger(String name) {
        Trigger trigger = RelationalFactory.eINSTANCE.createTrigger();
        trigger.setName(name);
        trigger.setTable(stock);
        sales.getOwnedElement().add(trigger);
        return trigger;
    }
}
