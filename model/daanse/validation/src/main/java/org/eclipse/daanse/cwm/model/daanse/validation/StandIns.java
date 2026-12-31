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
package org.eclipse.daanse.cwm.model.daanse.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stand-ins {@code ${name}} in a value of a model: a part of the value that the program reading the model fills in,
 * from its own settings, when it uses the value. A model with a stand-in stays the same for every place it is used
 * in; the filled value is never written back.
 *
 * <p>
 * A name starts with a letter or {@code _} and goes on with letters, digits, {@code _}, {@code .} and {@code -}; a
 * value may hold several stand-ins. A value without <code>${</code> is taken as written.
 * </p>
 */
public final class StandIns {

    /** One stand-in; group 1 is its name. */
    public static final Pattern PATTERN = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.-]*)\\}");

    private static final String OPEN = "${";

    private StandIns() {
    }

    /** The names of the stand-ins in {@code value}, in order, each once; empty for {@code null}. */
    public static List<String> names(String value) {
        List<String> names = new ArrayList<>();
        if (value == null) {
            return names;
        }
        Matcher matcher = PATTERN.matcher(value);
        while (matcher.find()) {
            if (!names.contains(matcher.group(1))) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    /** Whether {@code value} holds a <code>${</code>, well-formed or not. */
    public static boolean contains(String value) {
        return value != null && value.contains(OPEN);
    }

    /** Whether {@code value} holds a <code>${</code> that does not open a well-formed stand-in. */
    public static boolean malformed(String value) {
        if (value == null) {
            return false;
        }
        Matcher matcher = PATTERN.matcher(value);
        for (int at = value.indexOf(OPEN); at >= 0; at = value.indexOf(OPEN, at + 1)) {
            if (!matcher.region(at, value.length()).lookingAt()) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code value} with each stand-in replaced by what {@code values} gives for its name. A filled value is taken as
     * written, never filled again.
     *
     * @throws IllegalArgumentException naming the first stand-in {@code values} has nothing for, or a malformed one
     */
    public static String resolve(String value, Function<String, Optional<String>> values) {
        Objects.requireNonNull(values, "values");
        if (value == null) {
            return null;
        }
        if (malformed(value)) {
            throw new IllegalArgumentException("a stand-in is not closed or its name is not well-formed");
        }
        Matcher matcher = PATTERN.matcher(value);
        StringBuilder resolved = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String filled = values.apply(name)
                    .orElseThrow(() -> new IllegalArgumentException("no value for the stand-in ${" + name + "}"));
            matcher.appendReplacement(resolved, Matcher.quoteReplacement(filled));
        }
        matcher.appendTail(resolved);
        return resolved.toString();
    }
}
