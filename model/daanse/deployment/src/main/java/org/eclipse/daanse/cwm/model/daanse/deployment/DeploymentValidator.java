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
package org.eclipse.daanse.cwm.model.daanse.deployment;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.DataManager;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.DataProvider;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.DeployedComponent;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.Machine;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.PackageUsage;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.ProviderConnection;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.SoftwaredeploymentPackage;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.CorePackage;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.daanse.validation.Finding;
import org.eclipse.daanse.cwm.model.daanse.validation.Findings;
import org.eclipse.daanse.cwm.model.daanse.validation.Rule;
import org.eclipse.daanse.cwm.model.daanse.validation.StandIns;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;

/**
 * Checks the way the OLAP server reaches its data, the form {@link Deployments} builds, beyond what the metamodel
 * enforces (the multiplicities and the OCL constraints C-8-1 and C-8-2 of CWM).
 * Only what a connection leads to is checked: a machine, component or data manager no connection reaches belongs to
 * an operations model and is left alone.
 *
 * <ul>
 * <li>{@code D1} a connection has its provider and its data manager.</li>
 * <li>{@code D2} the data manager a connection reaches holds at least one data package.</li>
 * <li>{@code D3} a data provider holds no data package of its own.</li>
 * <li>{@code D4} the component of the data manager a connection reaches is named by a database product, one of
 * {@link Deployments#DIALECTS}; for an alias the message names the id.</li>
 * <li>{@code D5} the names of the connections of a provider are given and differ.</li>
 * <li>{@code D6} a connection has at most one URL, the tag {@value Deployments#URL}.</li>
 * <li>{@code D7} a stand-in is well-formed.</li>
 * <li>{@code D8} stand-ins stand only where the server fills them: in the tag {@value Deployments#URL} of a
 * connection, a host name or IP address of a machine, the pathname of a deployed component, the name of a database
 * user.</li>
 * <li>{@code D9} given the values of the server, every stand-in has one.</li>
 * <li>{@code D10} a server id is a plain name of letters, digits, {@code .}, {@code _} and {@code -}.</li>
 * <li>{@code D11} at most one party marked {@value Deployments#DATABASE_USER} names a connection.</li>
 * <li>{@code D12} (warning) the subprotocol of a JDBC URL, where it names a product, names the product of the
 * data manager.</li>
 * <li>{@code D13} (warning) a connection has a URL: without one the server cannot open it.</li>
 * <li>{@code D14} (warning) a party that {@value Deployments#READS} over a connection carries the marker
 * {@value Deployments#DATABASE_USER}.</li>
 * <li>{@code D15} (warning) a connection with a URL carries the stereotype
 * {@value DeploymentStereotypes#JDBC_CONNECTION}.</li>
 * <li>{@code D16} (warning) the machine and the pathname of the data manager agree with the URL: a host name or IP
 * address of the machine is the host of the URL; without a host the machine is the provider's, and the pathname is the
 * file of the URL. What the model leaves out agrees; stand-ins that differ agree unless the values of the server are
 * given and differ too.</li>
 * </ul>
 *
 * <p>
 * Messages name the rule, the element and the feature or tag; never a value, so a credential put in the wrong place
 * is not repeated. Credentials themselves are the concern of {@code CredentialRules}.
 * </p>
 */
public final class DeploymentValidator {

    /** The module the rules of this validator belong to. */
    public static final String MODULE = "deployment";

    public static final Rule D1 = Rule.error(MODULE, "D1", "A connection has its provider and its data manager.");

    public static final Rule D2 = Rule.error(MODULE, "D2",
            "The data manager a connection reaches holds a data package.");

    public static final Rule D3 = Rule.error(MODULE, "D3", "A data provider holds no data package of its own.");

    public static final Rule D4 = Rule.error(MODULE, "D4",
            "The component of the data manager a connection reaches is named by a database product.");

    public static final Rule D5 = Rule.error(MODULE, "D5",
            "The names of the connections of a provider are given and differ.");

    public static final Rule D6 = Rule.error(MODULE, "D6",
            "A connection has at most one URL.");

    public static final Rule D7 = Rule.error(MODULE, "D7", "A stand-in is well-formed.");

    public static final Rule D8 = Rule.error(MODULE, "D8", "Stand-ins stand only where the server fills them.");

    public static final Rule D9 = Rule.error(MODULE, "D9", "Given the values of the server, every stand-in has one.");

    public static final Rule D10 = Rule.error(MODULE, "D10", "A server id is a plain name.");

    public static final Rule D11 = Rule.error(MODULE, "D11", "At most one database user names a connection.");

    public static final Rule D12 = Rule.warning(MODULE, "D12",
            "The subprotocol of a JDBC URL names the product of the data manager.");

    public static final Rule D13 = Rule.warning(MODULE, "D13",
            "A connection has a URL, or the server cannot open it.");

    public static final Rule D14 = Rule.warning(MODULE, "D14",
            "A party that reads over a connection carries the marker of a database user.");

    public static final Rule D15 = Rule.warning(MODULE, "D15",
            "A connection with a URL carries the stereotype of a JDBC connection.");

    public static final Rule D16 = Rule.warning(MODULE, "D16",
            "The machine and the pathname of the data manager agree with the URL.");

    /** Every rule of this validator, in the order of their codes. */
    public static final List<Rule> RULES = List.of(D1, D2, D3, D4, D5, D6, D7, D8, D9, D10, D11, D12, D13, D14,
            D15, D16);

    private static final Pattern SERVER_ID = Pattern.compile("[A-Za-z0-9._-]+");

    private DeploymentValidator() {
    }

    /** All findings for the connections in {@code root} and below, stand-ins checked for their form only. */
    public static List<Finding> check(EObject root) {
        return check(root, null);
    }

    /**
     * All findings for the connections in {@code root} and below; with {@code values}, the values the server has for
     * stand-ins, a stand-in without one is a finding too ({@code D9}).
     */
    public static List<Finding> check(EObject root, Function<String, Optional<String>> values) {
        Objects.requireNonNull(root, "root");
        return checkAll(List.of(root), values);
    }

    /**
     * All findings for the connections in {@code parts} and below, the parts read as one deployment: the user, the
     * stereotype and the connection may each be a part of its own that no resource holds.
     */
    public static List<Finding> checkAll(List<? extends EObject> parts) {
        return checkAll(parts, null);
    }

    private static List<Finding> checkAll(List<? extends EObject> parts, Function<String, Optional<String>> values) {
        List<Finding> findings = new ArrayList<>();
        Set<EObject> all = new LinkedHashSet<>();
        Set<EObject> together = new LinkedHashSet<>();
        for (EObject part : parts) {
            all.addAll(Deployments.tree(part));
            together.addAll(Deployments.scope(part));
        }
        List<EObject> scope = List.copyOf(together);
        Set<ModelElement> marked = new HashSet<>();
        scope.stream().filter(Stereotype.class::isInstance).map(Stereotype.class::cast)
                .filter(s -> DeploymentStereotypes.JDBC_CONNECTION.equals(s.getName()))
                .forEach(s -> marked.addAll(s.getExtendedElement()));
        List<ResponsibleParty> users = Deployments.users(scope);
        List<ResponsibleParty> parties = scope.stream().filter(ResponsibleParty.class::isInstance)
                .map(ResponsibleParty.class::cast).toList();
        Set<DataManager> managers = new LinkedHashSet<>();
        Set<EObject> path = new LinkedHashSet<>();
        Map<DataProvider, Map<String, Integer>> names = new LinkedHashMap<>();

        for (EObject o : all) {
            if (o instanceof DataProvider provider && !provider.getDataPackage().isEmpty()) {
                findings.add(D3.at(provider, describe(provider) + " holds a data package of its own; the data "
                        + "manager its connection reaches holds it"));
            }
            if (!(o instanceof ProviderConnection connection)) {
                continue;
            }
            path.add(connection);
            DataProvider provider = connection.getDataProvider();
            DataManager manager = connection.getDataManager();
            if (provider == null || manager == null) {
                findings.add(D1.at(connection, describe(connection) + " has no "
                        + (provider == null ? "provider" : "data manager")));
            }
            if (provider != null) {
                addPath(path, provider);
                String name = connection.getName() == null ? "" : connection.getName();
                names.computeIfAbsent(provider, p -> new LinkedHashMap<>()).merge(name, 1, Integer::sum);
            }
            if (manager != null) {
                managers.add(manager);
                addPath(path, manager);
            }
            url(connection, marked.contains(connection), values, findings);
            serverId(connection, findings);
            user(connection, users, parties, findings, path);
            connection.getClientDependency().stream().filter(PackageUsage.class::isInstance).forEach(path::add);
        }
        for (DataManager manager : managers) {
            if (manager.getDataPackage().isEmpty()) {
                findings.add(D2.at(manager, describe(manager) + " holds no data package"));
            }
            product(manager, findings);
        }
        names.forEach((provider, counts) -> counts.forEach((name, count) -> {
            if (name.isBlank()) {
                findings.add(D5.at(provider, describe(provider) + " has a connection without a name"));
            } else if (count > 1) {
                findings.add(D5.at(provider,
                        describe(provider) + " has " + count + " connections named " + name));
            }
        }));
        standIns(path, users, values, findings);
        return findings;
    }

    /** The errors of {@link #check(EObject)} as {@code "rule message"} lines. */
    public static List<String> validate(EObject root) {
        return Findings.errorLines(check(root));
    }

    private static void addPath(Set<EObject> path, DeployedComponent component) {
        path.add(component);
        if (component.getComponent() != null) {
            path.add(component.getComponent());
        }
        if (component.getMachine() != null) {
            path.add(component.getMachine());
        }
    }

    private static void product(DataManager manager, List<Finding> findings) {
        String name = manager.getComponent() == null ? null : manager.getComponent().getName();
        if (name == null) {
            findings.add(D4.at(manager, describe(manager) + " has no component named by its database product"));
        } else if (!Deployments.DIALECTS.contains(name)) {
            findings.add(D4.at(manager.getComponent(), describe(manager) + " has the component " + name
                    + Deployments.dialectId(name).map(id -> ", which is to be named by the id " + id)
                            .orElse(", which names no known database product; known: "
                                    + String.join(", ", Deployments.DIALECTS))));
        }
    }

    private static void url(ProviderConnection connection, boolean marked, Function<String, Optional<String>> values,
            List<Finding> findings) {
        List<String> urls = Deployments.urls(connection);
        if (urls.isEmpty()) {
            findings.add(D13.at(connection, describe(connection) + " has no tag " + Deployments.URL
                    + "; the server cannot open it"));
            return;
        }
        if (!marked) {
            findings.add(D15.at(connection, describe(connection) + " has the tag " + Deployments.URL
                    + " without the stereotype " + DeploymentStereotypes.JDBC_CONNECTION));
        }
        if (urls.size() > 1) {
            findings.add(D6.at(connection, describe(connection) + " has " + urls.size() + " tags " + Deployments.URL
                    + "; the server would have to guess"));
            return;
        }
        String url = urls.get(0);
        standIn(connection, describe(connection) + ", the tag " + Deployments.URL + ",", url, values, findings);
        fit(connection, url, values, findings);
    }

    private static void fit(ProviderConnection connection, String url, Function<String, Optional<String>> values,
            List<Finding> findings) {
        DataManager manager = connection.getDataManager();
        String product = manager == null || manager.getComponent() == null ? null : manager.getComponent().getName();
        Optional<String> productId = Deployments.dialectId(product);
        if (productId.isEmpty() || !url.regionMatches(true, 0, "jdbc:", 0, 5)) {
            return;
        }
        int end = url.indexOf(':', 5);
        String subprotocol = end < 0 ? "" : url.substring(5, end).toLowerCase(Locale.ROOT);
        Optional<String> named = Deployments.dialectId(subprotocol);
        if (named.isPresent() && !named.equals(productId)) {
            findings.add(D12.at(connection, describe(connection) + " has a URL of the subprotocol "
                    + subprotocol + " for the product " + product));
        }
        place(connection, Deployments.where(productId.get(), url), values, findings);
    }

    private static void place(ProviderConnection connection, Deployments.Where where,
            Function<String, Optional<String>> values, List<Finding> findings) {
        DataManager manager = connection.getDataManager();
        Machine machine = manager.getMachine();
        if (where.host() != null) {
            List<String> stated = machine == null ? List.of()
                    : Stream.concat(machine.getHostName().stream(), machine.getIpAddress().stream()).toList();
            if (!stated.isEmpty() && stated.stream().noneMatch(host -> agree(host, bare(where.host()), true, values))) {
                findings.add(D16.at(connection, describe(connection) + " has a URL to another host than "
                        + describe(machine) + " names"));
            }
            return;
        }
        Machine server = connection.getDataProvider() == null ? null : connection.getDataProvider().getMachine();
        if (machine != null && server != null && machine != server) {
            findings.add(D16.at(connection, describe(connection) + " has a URL without a host, while "
                    + describe(manager) + " is on another machine than the provider"));
        }
        String pathname = manager.getPathname();
        if (!where.pathname().isEmpty() && pathname != null && !pathname.isBlank()
                && !agree(pathname, where.pathname(), false, values)) {
            findings.add(D16.at(connection, describe(connection) + " has a URL to another file than the pathname of "
                    + describe(manager)));
        }
    }

    /** An IPv6 host of a URL without its brackets, as a machine states it. */
    private static String bare(String host) {
        return host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    }

    /** Whether two texts say the same, or may say it once the stand-ins without a value are filled. */
    private static boolean agree(String stated, String url, boolean ignoreCase,
            Function<String, Optional<String>> values) {
        String a = filled(stated, values);
        String b = filled(url, values);
        return StandIns.contains(a) || StandIns.contains(b) || (ignoreCase ? a.equalsIgnoreCase(b) : a.equals(b));
    }

    private static String filled(String text, Function<String, Optional<String>> values) {
        boolean known = values != null && !StandIns.malformed(text)
                && StandIns.names(text).stream().allMatch(name -> values.apply(name).isPresent());
        return known ? StandIns.resolve(text, values) : text;
    }

    private static void serverId(ProviderConnection connection, List<Finding> findings) {
        TaggedValues.value(connection, Deployments.SERVER_ID).ifPresent(id -> {
            if (!SERVER_ID.matcher(id).matches()) {
                findings.add(D10.at(connection, describe(connection) + " has a " + Deployments.SERVER_ID
                        + " that is no plain name of letters, digits, '.', '_' and '-'"));
            }
        });
    }

    private static void user(ProviderConnection connection, List<ResponsibleParty> users,
            List<ResponsibleParty> parties, List<Finding> findings, Set<EObject> path) {
        int marked = 0;
        for (ResponsibleParty party : parties) {
            if (!party.getModelElement().contains(connection)) {
                continue;
            }
            if (users.contains(party)) {
                marked++;
                path.add(party);
            } else if (Deployments.READS.equals(party.getResponsibility())) {
                findings.add(D14.at(party, describe(party) + " reads over " + describe(connection)
                        + " without the stereotype " + Deployments.DATABASE_USER
                        + "; the server does not log in as it"));
            }
        }
        if (marked > 1) {
            findings.add(D11.at(connection, describe(connection) + " has " + marked + " parties marked "
                    + Deployments.DATABASE_USER));
        }
    }

    /** The rules of a stand-in in {@code text}, which stands {@code where} in {@code element}. */
    private static void standIn(EObject element, String where, String text, Function<String, Optional<String>> values,
            List<Finding> findings) {
        if (StandIns.malformed(text)) {
            findings.add(D7.at(element, where + " holds a stand-in that is not closed or not well named"));
        } else if (values != null) {
            for (String name : StandIns.names(text)) {
                if (values.apply(name).isEmpty()) {
                    findings.add(D9.at(element, where + " holds the stand-in ${" + name
                            + "}, for which the server has no value"));
                }
            }
        }
    }

    private static void standIns(Set<EObject> path, List<ResponsibleParty> users,
            Function<String, Optional<String>> values, List<Finding> findings) {
        for (EObject o : path) {
            for (EAttribute attribute : o.eClass().getEAllAttributes()) {
                if (attribute.isDerived() || attribute.getEAttributeType().getInstanceClass() != String.class
                        || !o.eIsSet(attribute)) {
                    continue;
                }
                Object value = o.eGet(attribute);
                List<?> texts = value instanceof List<?> many ? many : List.of(value);
                boolean allowed = allowed(o, attribute, users);
                for (Object text : texts) {
                    if (!(text instanceof String string) || !StandIns.contains(string)) {
                        continue;
                    }
                    String where = describe(o) + ", " + attribute.getName() + ",";
                    if (!allowed) {
                        findings.add(D8.at(o, where + " holds a stand-in where the server does not fill one"));
                    } else {
                        standIn(o, where, string, values, findings);
                    }
                }
            }
        }
    }

    private static boolean allowed(EObject o, EAttribute attribute, List<ResponsibleParty> users) {
        return o instanceof Machine && (attribute == SoftwaredeploymentPackage.Literals.MACHINE__HOST_NAME
                        || attribute == SoftwaredeploymentPackage.Literals.MACHINE__IP_ADDRESS)
                || attribute == SoftwaredeploymentPackage.Literals.DEPLOYED_COMPONENT__PATHNAME
                || o instanceof ResponsibleParty party && users.contains(party)
                        && attribute == CorePackage.Literals.MODEL_ELEMENT__NAME;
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
