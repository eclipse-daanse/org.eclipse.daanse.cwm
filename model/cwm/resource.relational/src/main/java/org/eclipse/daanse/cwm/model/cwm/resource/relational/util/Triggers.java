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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.EventManipulationType;

/** Compound triggers, which CWM 1.1 has no timing for: see {@link RelationalRules#COMPOUND_TAG}. */
public final class Triggers {

    private Triggers() {
    }

    /** Whether {@code trigger} carries the tagged value {@link RelationalRules#COMPOUND_TAG}. */
    public static boolean isCompound(Trigger trigger) {
        return trigger != null && RelationalRules.COMPOUND_TRIGGERS.test(trigger);
    }

    /**
     * The events {@code trigger} fires on. For a compound trigger those its tagged value
     * {@link RelationalRules#COMPOUND_TAG} names, each once, in its order; a word that is no event, and the case of
     * the words, do not count. Its {@code eventManipulation} alone where the value names none, and for any other
     * trigger.
     */
    public static List<EventManipulationType> events(Trigger trigger) {
        Objects.requireNonNull(trigger, "trigger");
        List<EventManipulationType> events = new ArrayList<>();
        if (isCompound(trigger)) {
            String named = TaggedValues.value(trigger, RelationalRules.COMPOUND_TAG).orElse("");
            for (String word : named.strip().split("(?i)\\s+OR\\s+")) {
                EventManipulationType event = EventManipulationType.get(word.strip().toLowerCase(Locale.ROOT));
                if (event != null && !events.contains(event)) {
                    events.add(event);
                }
            }
        }
        if (events.isEmpty()) {
            events.add(trigger.getEventManipulation());
        }
        return List.copyOf(events);
    }

    /**
     * Marks {@code trigger} as a compound trigger that fires on {@code events}: the tagged value
     * {@link RelationalRules#COMPOUND_TAG} names them, and its {@code eventManipulation} is the first of them.
     */
    public static void markCompound(Trigger trigger, List<EventManipulationType> events) {
        Objects.requireNonNull(trigger, "trigger");
        if (events == null || events.isEmpty()) {
            throw new IllegalArgumentException("a compound trigger fires on at least one event");
        }
        trigger.setEventManipulation(events.get(0));
        TaggedValues.set(trigger, RelationalRules.COMPOUND_TAG, events.stream().distinct()
                .map(e -> e.getLiteral().toUpperCase(Locale.ROOT)).collect(Collectors.joining(" OR ")));
    }
}
