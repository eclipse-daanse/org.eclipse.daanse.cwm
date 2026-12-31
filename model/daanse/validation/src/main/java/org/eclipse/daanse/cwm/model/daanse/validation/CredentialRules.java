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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.TaggedValue;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;

/**
 * Keeps credentials out of a model. A model says where its data lies and, by a name, which login is used there; the
 * password, token or key itself is held by the program that reads the model, never by the model. The rules work on any
 * tree of objects, by reflection, so they hold for metamodels that do not exist yet as well.
 *
 * <ul>
 * <li>{@code S1} no tagged value has a tag named like a credential.</li>
 * <li>{@code S2} no set attribute is named like a credential.</li>
 * <li>{@code S3} no text value holds a URL with user info (a user, or a user and a password), an Oracle
 * {@code user/password@}, or a parameter named like a credential ({@code password=}, {@code pwd=},
 * {@code sslpassword=}, {@code token=} ...).</li>
 * </ul>
 *
 * <p>
 * A name is named like a credential when one of its parts is {@code password}, {@code passwd}, {@code pwd},
 * {@code passphrase}, {@code secret}, {@code token}, {@code credential(s)}, {@code apikey}, {@code privatekey},
 * {@code accesskey} or {@code secretkey}, begins or ends with {@code password} or {@code passwd}, or when two parts
 * next to each other read {@code api key}, {@code private key}, {@code access key} or {@code secret key}. The parts are
 * found at every character that is no letter or digit and before an upper case letter that follows a lower case letter
 * or a digit, or that begins a word after an abbreviation ({@code SSLPassword}).
 * So {@code dbPassword}, {@code api_key} and {@code sslpassword} are named like a credential; {@code passThrough},
 * {@code tokenizer}, {@code secretary} and {@code serverId} are not.
 * </p>
 *
 * <p>
 * Text in prose (a description, a document) is read for URLs only: a rule cannot tell from prose whether a word names
 * a credential. Messages name the rule, the element and the tag, attribute or parameter, never a value.
 * </p>
 */
public final class CredentialRules {

    /** The module the rules of this class belong to. */
    public static final String MODULE = "credentials";

    public static final Rule S1 = Rule.error(MODULE, "S1", "No tagged value has a tag named like a credential.");

    public static final Rule S2 = Rule.error(MODULE, "S2", "No set attribute is named like a credential.");

    public static final Rule S3 = Rule.error(MODULE, "S3",
            "No text value holds a URL with user info, an Oracle user and password, or a parameter named like a "
                + "credential.");

    /** Every rule of this class, in the order of their codes. */
    public static final List<Rule> RULES = List.of(S1, S2, S3);

    private static final Set<String> WORDS = Set.of("password", "passwd", "pwd", "passphrase", "secret", "token",
            "credential", "credentials", "apikey", "privatekey", "accesskey", "secretkey");
    private static final Set<String> FIRST_OF_PAIR = Set.of("api", "private", "access", "secret");
    private static final Map<EClass, List<EAttribute>> CREDENTIAL_ATTRIBUTES = new ConcurrentHashMap<>();
    private static final Map<EClass, List<EAttribute>> TEXT_ATTRIBUTES = new ConcurrentHashMap<>();

    private CredentialRules() {
    }

    /** All findings for {@code root} and everything it contains. */
    public static List<Finding> check(EObject root) {
        List<Finding> findings = new ArrayList<>();
        List<EObject> all = new ArrayList<>(List.of(root));
        root.eAllContents().forEachRemaining(all::add);
        for (EObject o : all) {
            if (o.eIsProxy()) {
                continue;
            }
            if (o instanceof TaggedValue tagged && namedLikeACredential(tagged.getTag())) {
                findings.add(S1.at(subject(o), describe(subject(o)) + " has the tag " + tagged.getTag()
                        + ", which is named like a credential"));
            }
            for (EAttribute attribute : credentialAttributes(o.eClass())) {
                if (o.eIsSet(attribute)) {
                    findings.add(S2.at(o, describe(o) + " sets the attribute " + attribute.getName()
                            + ", which is named like a credential"));
                }
            }
            for (EAttribute attribute : textAttributes(o.eClass())) {
                for (String value : values(o, attribute)) {
                    for (String what : secretsInUrls(value)) {
                        findings.add(S3.at(subject(o), describe(subject(o)) + " holds in " + where(o, attribute)
                                + " a URL with " + what));
                    }
                }
            }
        }
        return findings;
    }

    /** The errors of {@link #check(EObject)} as {@code "rule message"} lines. */
    public static List<String> validate(EObject root) {
        return Findings.errorLines(check(root));
    }

    /** Whether {@code name} (of a tag, an attribute, a URL parameter) is named like a credential. */
    public static boolean namedLikeACredential(String name) {
        List<String> parts = parts(name);
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);
            if (WORDS.contains(part) || part.startsWith("password") || part.endsWith("password")
                    || part.startsWith("passwd") || part.endsWith("passwd")) {
                return true;
            }
            if (FIRST_OF_PAIR.contains(part) && i + 1 < parts.size() && "key".equals(parts.get(i + 1))) {
                return true;
            }
        }
        return false;
    }

    /** The parts of {@code name}, lower case, split as the class description says. */
    static List<String> parts(String name) {
        List<String> parts = new ArrayList<>();
        if (name == null) {
            return parts;
        }
        StringBuilder part = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean split = !Character.isLetterOrDigit(c) || i > 0 && Character.isUpperCase(c)
                    && (Character.isLowerCase(name.charAt(i - 1)) || Character.isDigit(name.charAt(i - 1))
                            || i + 1 < name.length() && Character.isUpperCase(name.charAt(i - 1))
                                    && Character.isLowerCase(name.charAt(i + 1)));
            if (split && !part.isEmpty()) {
                parts.add(part.toString().toLowerCase(Locale.ROOT));
                part.setLength(0);
            }
            if (Character.isLetterOrDigit(c)) {
                part.append(c);
            }
        }
        if (!part.isEmpty()) {
            parts.add(part.toString().toLowerCase(Locale.ROOT));
        }
        return parts;
    }

    /**
     * What the URLs in {@code value} carry that a model must not: {@code "user info"}, {@code "a password in its user
     * info"}, {@code "the parameter <name>"}; empty when none. A URL is a word that starts with {@code jdbc:} or holds
     * {@code ://}.
     */
    static List<String> secretsInUrls(String value) {
        List<String> found = new ArrayList<>();
        if (value == null) {
            return found;
        }
        for (String word : value.trim().split("\\s+")) {
            String url = strip(word);
            String lower = url.toLowerCase(Locale.ROOT);
            int scheme = url.indexOf("://");
            if (!lower.startsWith("jdbc:") && scheme < 0) {
                continue;
            }
            if (scheme >= 0) {
                int start = scheme + 3;
                int end = start;
                while (end < url.length() && "/?#;".indexOf(url.charAt(end)) < 0) {
                    end++;
                }
                int at = url.lastIndexOf('@', end - 1);
                if (at >= start) {
                    found.add(url.substring(start, at).contains(":") ? "a password in its user info" : "user info");
                }
            }
            if (lower.startsWith("jdbc:oracle:")) {
                int driverEnd = url.indexOf(':', "jdbc:oracle:".length());
                int at = url.indexOf('@');
                if (driverEnd > 0 && at > driverEnd + 1) {
                    found.add(url.substring(driverEnd + 1, at).contains("/") ? "a password in its user info"
                            : "user info");
                }
            }
            String[] pieces = url.split("[?;&]");
            for (int i = 1; i < pieces.length; i++) {
                int eq = pieces[i].indexOf('=');
                String parameter = eq < 0 ? pieces[i] : pieces[i].substring(0, eq);
                if (namedLikeACredential(parameter)) {
                    found.add("the parameter " + parameter);
                }
            }
        }
        return found;
    }

    private static String strip(String word) {
        int start = 0;
        int end = word.length();
        while (start < end && "\"'(<[".indexOf(word.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && "\"')>],".indexOf(word.charAt(end - 1)) >= 0) {
            end--;
        }
        return word.substring(start, end);
    }

    private static List<EAttribute> credentialAttributes(EClass eClass) {
        return CREDENTIAL_ATTRIBUTES.computeIfAbsent(eClass, c -> c.getEAllAttributes().stream()
                .filter(a -> !a.isDerived() && namedLikeACredential(a.getName())).toList());
    }

    private static List<EAttribute> textAttributes(EClass eClass) {
        return TEXT_ATTRIBUTES.computeIfAbsent(eClass, c -> c.getEAllAttributes().stream()
                .filter(a -> !a.isDerived() && a.getEAttributeType().getInstanceClass() == String.class).toList());
    }

    private static List<String> values(EObject o, EAttribute attribute) {
        if (!o.eIsSet(attribute)) {
            return List.of();
        }
        Object value = o.eGet(attribute);
        if (value instanceof List<?> many) {
            return many.stream().filter(String.class::isInstance).map(String.class::cast).toList();
        }
        return value instanceof String one ? List.of(one) : List.of();
    }

    /** The element a finding is about: for a tagged value the element it is tagged on. */
    private static EObject subject(EObject o) {
        return o instanceof TaggedValue tagged && tagged.getModelElement() != null ? tagged.getModelElement() : o;
    }

    private static String where(EObject o, EAttribute attribute) {
        return o instanceof TaggedValue tagged ? "the tagged value " + tagged.getTag()
                : "the attribute " + attribute.getName();
    }

    /** The class of {@code element} and the names from the root down to it, joined by dots. */
    static String describe(EObject element) {
        Deque<String> names = new ArrayDeque<>();
        for (EObject o = element; o != null; o = o.eContainer()) {
            if (o instanceof ModelElement me && me.getName() != null) {
                names.addFirst(me.getName());
            }
        }
        return element.eClass().getName() + " " + String.join(".", names);
    }
}
