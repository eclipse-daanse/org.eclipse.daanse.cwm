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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.BusinessinformationFactory;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.ResponsibleParty;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.Component;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.DataManager;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.DataProvider;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.Machine;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.PackageUsage;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.ProviderConnection;
import org.eclipse.daanse.cwm.model.cwm.foundation.softwaredeployment.SoftwaredeploymentFactory;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Namespace;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Package;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Stereotype;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.TaggedValue;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.daanse.cwm.model.daanse.validation.StandIns;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;

/**
 * Where the data of a catalog lies, said with CWM Foundation SoftwareDeployment alone: the OLAP server reaches a
 * database over a connection of its JDBC driver.
 *
 * <pre>
 * Machine "olap server"
 *   DataProvider "jdbc"        component Component "jdbc"
 *     ProviderConnection "prod"   dataManager → DataManager "shop" on Machine "db-prod"
 *                                 [url jdbc:postgresql://db-prod:5432/shop, serverId shop-prod]
 *     ProviderConnection "lokal"  dataManager → DataManager "shop" on Machine "olap server"
 *                                 [url jdbc:duckdb:${shop.duckdb}]
 *   DataManager "shop"         component Component "duckdb", pathname ${shop.duckdb}, dataPackage → Catalog shop
 * Machine "db-prod"  hostName db-prod
 *   DataManager "shop"         component Component "postgresql", dataPackage → Catalog shop
 * Stereotype "jdbcConnection"  extendedElement → prod, lokal   [requiredTag url]
 * </pre>
 *
 * <ul>
 * <li>One {@code DataProvider} named {@value #JDBC} on the machine {@value #OLAP_SERVER} holds one
 * {@code ProviderConnection} per way to the data. The server chooses one by its name; the connections are
 * alternatives, in no order.</li>
 * <li>Each connection reaches a {@code DataManager} whose {@code dataPackage} is the relational catalog. The name of
 * the manager's {@code Component} is the database product, one of {@link #DIALECTS}. The manager is on the machine
 * the URL names ({@code Machine.hostName}, a stand-in kept as written); a file or in-memory database is on the
 * server's machine, its {@code pathname} the file ({@value #IN_MEMORY} in memory), a server's {@code pathname} is
 * empty.</li>
 * <li>The URL is one string, the tag {@value #URL} of the connection. The stereotype
 * {@value DeploymentStereotypes#JDBC_CONNECTION} extends the connection and requires the tag
 * ({@link DeploymentStereotypes}). The machine and the {@code pathname} of the data manager say the same place in the
 * structure of the model.</li>
 * <li>The tag {@value #SERVER_ID} of a connection names the login the server holds outside every model; the user
 * the connection reads as is a {@code ResponsibleParty} that the stereotype {@value #DATABASE_USER} extends and whose
 * {@code modelElement} holds the connection. A {@code PackageUsage} from the connection to a data package records the
 * name the connection knows the package by, where it differs from the package's own name.</li>
 * </ul>
 *
 * <p>
 * The provider, the data managers and the connections hold no data package of their own and no credential.
 * Installations, software systems and sites are not part of this form; an operations model may attach them to the
 * same machines and components.
 * </p>
 */
public final class Deployments {

    /** Name of the DataProvider of the OLAP server and of its Component. */
    public static final String JDBC = "jdbc";

    /** Name of the Machine the OLAP server runs on. */
    public static final String OLAP_SERVER = "olap server";

    /**
     * Tag of a connection: the id of the entry, outside every model, that holds its login (the meaning Maven gives a
     * server id). Never the login itself.
     */
    public static final String SERVER_ID = "serverId";

    /** Tag of a connection: its JDBC URL, stand-ins as written. */
    public static final String URL = "url";

    /** {@code ResponsibleParty.responsibility} of the user a connection reads as. */
    public static final String READS = "reads";

    /** Name of the stereotype that marks a database user, as the privilege model names it. */
    public static final String DATABASE_USER = "databaseUser";

    /** {@code pathname} of a database that lives in memory. */
    public static final String IN_MEMORY = ":memory:";

    /**
     * The database products a DataManager's Component may be named by: the ids of the dialects of the relational DDL
     * renderer without {@code ansi}, which is no database.
     */
    public static final List<String> DIALECTS = List.of("postgresql", "mysql", "mariadb", "oracle", "sqlserver", "h2",
            "duckdb", "clickhouse", "derby", "hive", "impala", "sqlite");

    /** Further names of the products of {@link #DIALECTS}, each to its id; a Component is named by the id. */
    public static final Map<String, String> DIALECT_ALIASES = Map.of("postgres", "postgresql", "pg", "postgresql",
            "mssql", "sqlserver", "mssqlserver", "sqlserver", "hive2", "hive", "ch", "clickhouse");

    /** Products that keep data in a file or in memory, inside the program that opens them. */
    private static final Set<String> FILE_DIALECTS = Set.of("duckdb", "h2", "sqlite", "derby");

    /** The host of an Oracle connect descriptor, {@code (HOST=db1)}. */
    private static final Pattern TNS_HOST = Pattern.compile("(?i)\\(HOST\\s*=\\s*([^)\\s]+)\\)");

    /** Products that do not tell names apart by case. */
    private static final Set<String> CASE_INSENSITIVE = Set.of("duckdb", "mysql", "mariadb", "sqlserver", "sqlite",
            "hive", "impala");

    private Deployments() {
    }

    /**
     * The elements one {@link Deployments#of} made.
     *
     * @param connection the new connection, inside the provider
     * @param dataManager the new data manager, on its machine
     * @param roots the new elements no namespace owns yet (machines, components, the stereotype of the connections),
     *              for the caller to add to a model part; empty when the provider was found, since the new ones are
     *              then added beside it
     */
    public record Deployment(ProviderConnection connection, DataManager dataManager, List<ModelElement> roots) {

        /** The provider the connection belongs to. */
        public DataProvider provider() {
            return connection.getDataProvider();
        }
    }

    /**
     * A connection {@code name} of the OLAP server's JDBC driver to a database of the product {@code dialectId} at
     * {@code url}, which serves {@code catalog}; read only. The provider {@value #JDBC} on {@value #OLAP_SERVER}, a
     * machine of the same host, a component of the same name and the stereotype of the connections are taken from the
     * model {@code catalog} belongs to (its resource set, else its resource, else its root) when it has them; so
     * several calls over one catalog give several connections of one provider, as long as the roots of each are added
     * to the model before the next call. Stand-ins in the URL stay as written.
     *
     * @param name      the name of the connection, by which the server chooses it
     * @param catalog   the data package the database holds, normally a relational {@code Catalog}
     * @param dialectId one of {@link #DIALECTS} or {@link #DIALECT_ALIASES}, case aside; the component is named by
     *                  the id
     * @param url       the JDBC URL; may hold stand-ins
     * @throws IllegalArgumentException for an unknown product, a URL that is no JDBC URL (a stand-in may stand for
     *                                  parts of the URL, not for all of it), or a second connection of the name
     */
    public static Deployment of(String name, Package catalog, String dialectId, String url) {
        Objects.requireNonNull(catalog, "catalog");
        return make(name, catalog, dialectId, url, scope(catalog));
    }

    /**
     * As {@link #of(String, Package, String, String)}, the provider, the machines, the components and the stereotype
     * taken from {@code deployment} and what its elements contain, not from the model {@code catalog} belongs
     * to: for a model whose parts no resource holds, where the caller keeps the roots of its deployment itself. The
     * roots of each call belong into {@code deployment} before the next call.
     *
     * @param deployment the roots of the deployment so far, as earlier calls returned them
     * @throws IllegalArgumentException as {@link #of(String, Package, String, String)}
     */
    public static Deployment of(String name, Package catalog, String dialectId, String url,
            List<? extends EObject> deployment) {
        Objects.requireNonNull(deployment, "deployment");
        List<EObject> model = new ArrayList<>();
        deployment.forEach(root -> model.addAll(tree(root)));
        return make(name, catalog, dialectId, url, model);
    }

    /**
     * Whether a driver of the product takes a login at {@code url}: a database reached over the network does, a
     * database the driver opens from a file or in memory on the server's machine does not. A product that keeps its
     * data in files ({@code duckdb}, {@code h2}, {@code sqlite}, {@code derby}) is reached over the network when the
     * URL names a host; every other product is a server, whose driver logs in.
     *
     * @throws IllegalArgumentException for an unknown product or a URL that is no JDBC URL
     */
    public static boolean takesLogin(String dialectId, String url) {
        Objects.requireNonNull(dialectId, "dialectId");
        Objects.requireNonNull(url, "url");
        String dialect = dialectId(dialectId).orElseThrow(() -> new IllegalArgumentException(
                "unknown database product '" + dialectId + "'; known: " + String.join(", ", DIALECTS)));
        return !FILE_DIALECTS.contains(dialect) || where(dialect, url).host() != null;
    }

    private static Deployment make(String name, Package catalog, String dialectId, String url, List<EObject> model) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(dialectId, "dialectId");
        Objects.requireNonNull(url, "url");
        String dialect = dialectId(dialectId).orElseThrow(() -> new IllegalArgumentException(
                "unknown database product '" + dialectId + "'; known: " + String.join(", ", DIALECTS)));
        Where where = where(dialect, url);
        List<ModelElement> roots = new ArrayList<>();
        SoftwaredeploymentFactory factory = SoftwaredeploymentFactory.eINSTANCE;

        DataProvider provider = model.stream().filter(DataProvider.class::isInstance).map(DataProvider.class::cast)
                .filter(Deployments::isTheServersProvider).findFirst().orElse(null);
        Namespace home = null;
        if (provider == null) {
            Machine server = factory.createMachine();
            server.setName(OLAP_SERVER);
            roots.add(server);
            provider = factory.createDataProvider();
            provider.setName(JDBC);
            provider.setPathname("");
            provider.setComponent(component(model, roots, JDBC));
            provider.setIsCaseSensitive(true);
            server.getDeployedComponent().add(provider);
        } else {
            if (provider.getResourceConnection().stream().anyMatch(c -> name.equals(c.getName()))) {
                throw new IllegalArgumentException("the provider " + JDBC + " has a connection named " + name);
            }
            home = provider.getMachine() == null ? null : provider.getMachine().getNamespace();
        }

        Machine machine = where.host() == null ? provider.getMachine() : machine(model, roots, where.host());
        DataManager manager = factory.createDataManager();
        manager.setName(catalog.getName());
        manager.setPathname(where.pathname());
        manager.setComponent(component(model, roots, dialect));
        manager.setIsCaseSensitive(!CASE_INSENSITIVE.contains(dialect));
        manager.getDataPackage().add(catalog);
        machine.getDeployedComponent().add(manager);

        ProviderConnection connection = factory.createProviderConnection();
        connection.setName(name);
        connection.setIsReadOnly(true);
        connection.setDataManager(manager);
        provider.getResourceConnection().add(connection);

        TaggedValues.set(connection, URL, url);
        jdbcConnection(model, roots).getExtendedElement().add(connection);

        if (home != null) {
            home.getOwnedElement().addAll(roots);
            roots.clear();
        }
        return new Deployment(connection, manager, List.copyOf(roots));
    }

    /** Tags {@code connection} with the server id of its login; the login itself stays outside the model. */
    public static void credentialsAt(ProviderConnection connection, String serverId) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(serverId, "serverId");
        TaggedValues.set(connection, SERVER_ID, serverId);
    }

    /**
     * A new party {@code user}, marked by {@code databaseUser}, that {@code connection} reads as; its responsibility is
     * {@value #READS}. Unowned: the caller adds it, with the stereotype, to the model.
     *
     * @throws IllegalArgumentException when the stereotype is not named {@value #DATABASE_USER}
     */
    public static ResponsibleParty readAs(ProviderConnection connection, String user, Stereotype databaseUser) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(databaseUser, "databaseUser");
        if (!DATABASE_USER.equals(databaseUser.getName())) {
            throw new IllegalArgumentException("the user is marked by the stereotype " + DATABASE_USER + ", not by "
                    + databaseUser.getName());
        }
        ResponsibleParty party = BusinessinformationFactory.eINSTANCE.createResponsibleParty();
        party.setName(user);
        party.setResponsibility(READS);
        databaseUser.getExtendedElement().add(party);
        readAs(connection, party);
        return party;
    }

    /** An existing party, as the privilege model has it, as the user {@code connection} reads as. */
    public static void readAs(ProviderConnection connection, ResponsibleParty user) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(user, "user");
        if (!user.getModelElement().contains(connection)) {
            user.getModelElement().add(connection);
        }
    }

    /**
     * Records that {@code connection} knows {@code dataPackage} by the name {@code alias}, where the package's own name
     * is its name in the database: a {@code PackageUsage} with the connection as client and the package as supplier,
     * owned by the connection's provider.
     */
    public static PackageUsage alias(ProviderConnection connection, Package dataPackage, String alias) {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(dataPackage, "dataPackage");
        Objects.requireNonNull(alias, "alias");
        Objects.requireNonNull(connection.getDataProvider(), "the provider of the connection");
        PackageUsage usage = SoftwaredeploymentFactory.eINSTANCE.createPackageUsage();
        usage.setName(connection.getName() + " uses " + dataPackage.getName());
        usage.setPackageAlias(alias);
        usage.getClient().add(connection);
        usage.getSupplier().add(dataPackage);
        connection.getDataProvider().getOwnedElement().add(usage);
        return usage;
    }

    /**
     * One connection as the server reads it, values as written (stand-ins unresolved).
     *
     * @param connection the connection
     * @param name       its name, by which the server chooses it
     * @param dialect    the name of its data manager's component, the database product; empty without one
     * @param url        its JDBC URL; empty when it has none or several
     * @param serverId   the server id of its login
     * @param user       the name of the party marked {@value #DATABASE_USER} it reads as
     * @param aliases    the names it knows data packages by, where a {@code PackageUsage} gives one
     * @param packages   the data packages of its data manager
     * @param readOnly   whether it only reads
     */
    public record Access(ProviderConnection connection, String name, String dialect, Optional<String> url,
            Optional<String> serverId, Optional<String> user, Map<Package, String> aliases, List<Package> packages,
            boolean readOnly) {

        /** The data manager the connection reaches. */
        public DataManager dataManager() {
            return connection.getDataManager();
        }
    }

    /**
     * Every connection in {@code part} and below, by name. The users are found in the whole model {@code part} belongs
     * to (its resource set, else its resource, else its root), since the privilege part of a model may hold them.
     */
    public static List<Access> connections(EObject part) {
        Objects.requireNonNull(part, "part");
        List<EObject> all = tree(part);
        List<ResponsibleParty> users = users(scope(part));
        return all.stream().filter(ProviderConnection.class::isInstance).map(ProviderConnection.class::cast)
                .sorted(Comparator.comparing(c -> c.getName() == null ? "" : c.getName()))
                .map(c -> access(c, users)).toList();
    }

    /** The connections in {@code part} and below whose data manager holds {@code dataPackage} or a package of it. */
    public static List<Access> served(EObject part, Package dataPackage) {
        Objects.requireNonNull(dataPackage, "dataPackage");
        return connections(part).stream()
                .filter(a -> a.packages().stream().anyMatch(p -> EcoreUtil.isAncestor(p, dataPackage))).toList();
    }

    /**
     * The connection the server uses: the one named {@code name}; without a name the only one.
     *
     * @throws IllegalArgumentException when no connection has the name, two have it, or no name is given and there is
     *                                  not exactly one; the message names the connections
     */
    public static Access choose(List<Access> candidates, String name) {
        Objects.requireNonNull(candidates, "candidates");
        String known = String.join(", ", candidates.stream().map(Access::name).toList());
        if (name == null || name.isBlank()) {
            if (candidates.size() == 1) {
                return candidates.get(0);
            }
            throw new IllegalArgumentException(candidates.isEmpty() ? "no connection reaches the data"
                    : "the data is reached by the connections " + known + "; name the one to use");
        }
        List<Access> named = candidates.stream().filter(a -> name.equals(a.name())).toList();
        if (named.size() == 1) {
            return named.get(0);
        }
        throw new IllegalArgumentException(named.isEmpty() ? "no connection is named " + name + "; known: " + known
                : named.size() + " connections are named " + name);
    }

    /** The id of the database product {@code nameOrAlias} names (case aside): one of {@link #DIALECTS}. */
    public static Optional<String> dialectId(String nameOrAlias) {
        if (nameOrAlias == null) {
            return Optional.empty();
        }
        String lower = nameOrAlias.trim().toLowerCase(Locale.ROOT);
        String id = DIALECT_ALIASES.getOrDefault(lower, lower);
        return DIALECTS.contains(id) ? Optional.of(id) : Optional.empty();
    }

    /** The values of the tags {@value #URL} of {@code connection} that say something; one in a valid model. */
    static List<String> urls(ProviderConnection connection) {
        return connection.getTaggedValue().stream().filter(tagged -> URL.equals(tagged.getTag()))
                .map(TaggedValue::getValue).filter(value -> value != null && !value.isBlank()).toList();
    }

    /** The parties in {@code all} that a stereotype named {@value #DATABASE_USER} extends. */
    static List<ResponsibleParty> users(List<EObject> all) {
        return all.stream().filter(Stereotype.class::isInstance).map(Stereotype.class::cast)
                .filter(s -> DATABASE_USER.equals(s.getName())).flatMap(s -> s.getExtendedElement().stream())
                .filter(ResponsibleParty.class::isInstance).map(ResponsibleParty.class::cast).distinct().toList();
    }

    /** Everything in the resource set of {@code element}, else its resource, else the tree of its root. */
    static List<EObject> scope(EObject element) {
        Resource resource = element.eResource();
        if (resource == null) {
            return tree(EcoreUtil.getRootContainer(element));
        }
        List<EObject> all = new ArrayList<>();
        List<Resource> resources = resource.getResourceSet() == null ? List.of(resource)
                : resource.getResourceSet().getResources();
        for (Resource r : resources) {
            r.getAllContents().forEachRemaining(all::add);
        }
        return all;
    }

    /** {@code root} and everything it contains. */
    static List<EObject> tree(EObject root) {
        List<EObject> all = new ArrayList<>(List.of(root));
        root.eAllContents().forEachRemaining(all::add);
        return all;
    }

    private static Access access(ProviderConnection connection, List<ResponsibleParty> users) {
        DataManager manager = connection.getDataManager();
        String dialect = manager == null || manager.getComponent() == null || manager.getComponent().getName() == null
                ? ""
                : manager.getComponent().getName();
        List<String> urls = urls(connection);
        Optional<String> user = users.stream().filter(p -> p.getModelElement().contains(connection))
                .map(ResponsibleParty::getName).sorted().findFirst();
        Map<Package, String> aliases = new LinkedHashMap<>();
        connection.getClientDependency().stream().filter(PackageUsage.class::isInstance).map(PackageUsage.class::cast)
                .filter(u -> u.getPackageAlias() != null).forEach(u -> u.getSupplier().stream()
                        .filter(Package.class::isInstance).forEach(p -> aliases.put((Package) p, u.getPackageAlias())));
        List<Package> packages = manager == null ? List.of() : List.copyOf(manager.getDataPackage());
        return new Access(connection, connection.getName(), dialect,
                urls.size() == 1 ? Optional.of(urls.get(0)) : Optional.empty(),
                TaggedValues.value(connection, SERVER_ID), user, aliases, packages, connection.isIsReadOnly());
    }

    private static boolean isTheServersProvider(DataProvider provider) {
        return JDBC.equals(provider.getName()) && provider.getComponent() != null
                && JDBC.equals(provider.getComponent().getName()) && provider.getMachine() != null
                && OLAP_SERVER.equals(provider.getMachine().getName());
    }

    private static Component component(List<EObject> model, List<ModelElement> roots, String name) {
        return Stream.concat(model.stream(), roots.stream()).filter(Component.class::isInstance)
                .map(Component.class::cast).filter(c -> name.equals(c.getName())).findFirst().orElseGet(() -> {
                    Component component = SoftwaredeploymentFactory.eINSTANCE.createComponent();
                    component.setName(name);
                    roots.add(component);
                    return component;
                });
    }

    private static Stereotype jdbcConnection(List<EObject> model, List<ModelElement> roots) {
        return model.stream().filter(Stereotype.class::isInstance).map(Stereotype.class::cast)
                .filter(s -> DeploymentStereotypes.JDBC_CONNECTION.equals(s.getName())).findFirst().orElseGet(() -> {
                    Stereotype stereotype = DeploymentStereotypes.jdbcConnection();
                    roots.add(stereotype);
                    return stereotype;
                });
    }

    private static Machine machine(List<EObject> model, List<ModelElement> roots, String host) {
        return Stream.concat(model.stream(), roots.stream()).filter(Machine.class::isInstance)
                .map(Machine.class::cast).filter(m -> m.getHostName().equals(List.of(host))).findFirst()
                .orElseGet(() -> {
                    Machine machine = SoftwaredeploymentFactory.eINSTANCE.createMachine();
                    machine.setName(bare(host));
                    machine.getHostName().add(host);
                    roots.add(machine);
                    return machine;
                });
    }

    /** {@code value} with each stand-in written as its name: {@code ${shop.host}} becomes {@code shop.host}. */
    private static String bare(String value) {
        Matcher matcher = StandIns.PATTERN.matcher(value);
        StringBuilder bare = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(bare, Matcher.quoteReplacement(matcher.group(1)));
        }
        matcher.appendTail(bare);
        return bare.toString();
    }

    /** Where a URL leads: a host (null for the server's own machine) and the pathname of the data manager. */
    record Where(String host, String pathname) {
    }

    /**
     * Where {@code url} leads. The host is the text after {@code //} (or Oracle's {@code @}) up to {@code :},
     * {@code /}, {@code ;}, {@code ?} or {@code ,}, stand-ins kept whole. Without a host the database is on the
     * server's machine: a file database's pathname is the rest of the URL without its settings, {@value #IN_MEMORY}
     * for one in memory; a server's pathname is empty.
     */
    static Where where(String dialect, String url) {
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("jdbc:")) {
            throw new IllegalArgumentException("the URL does not begin with jdbc:; a stand-in may stand for parts of "
                    + "the URL, not for all of it");
        }
        String host = host(url);
        if (host != null) {
            return new Where(host, "");
        }
        if (!FILE_DIALECTS.contains(dialect)) {
            return new Where(null, "");
        }
        int sub = url.indexOf(':', 5);
        String rest = sub < 0 ? "" : url.substring(sub + 1);
        if (rest.regionMatches(true, 0, "file:", 0, 5)) {
            rest = rest.substring(5);
        }
        String lowerRest = rest.toLowerCase(Locale.ROOT);
        if (rest.isEmpty() || lowerRest.startsWith(IN_MEMORY) || lowerRest.startsWith("mem:")
                || lowerRest.startsWith("memory:")) {
            return new Where(null, IN_MEMORY);
        }
        int settings = firstOf(rest, 0, ";?");
        return new Where(null, rest.substring(0, settings));
    }

    /** The host of a JDBC URL, null when it names none. */
    static String host(String url) {
        int slashes = url.indexOf("//", 5);
        int at = url.indexOf('@', 5);
        int start;
        if (slashes >= 0 && (at < 0 || at > slashes || at == slashes - 1)) {
            start = slashes + 2;
            int end = firstOf(url, start, "/?#;");
            int userInfo = url.lastIndexOf('@', end - 1);
            if (userInfo >= start) {
                start = userInfo + 1;
            }
        } else if (at >= 0 && url.regionMatches(true, 0, "jdbc:oracle:", 0, 12)) {
            start = at + 1;
            if (start < url.length() && url.charAt(start) == '(') {
                Matcher tns = TNS_HOST.matcher(url);
                return tns.find(start) ? tns.group(1) : null;
            }
        } else {
            return null;
        }
        int end;
        if (start < url.length() && url.charAt(start) == '[') {
            end = url.indexOf(']', start);
            end = end < 0 ? url.length() : end + 1;
        } else {
            end = start;
            while (end < url.length()) {
                if (url.startsWith("${", end)) {
                    int close = url.indexOf('}', end);
                    end = close < 0 ? url.length() : close + 1;
                    continue;
                }
                if (":/;?,".indexOf(url.charAt(end)) >= 0) {
                    break;
                }
                end++;
            }
        }
        String host = url.substring(start, end);
        return host.isEmpty() ? null : host;
    }

    private static int firstOf(String s, int from, String chars) {
        int end = from;
        while (end < s.length() && chars.indexOf(s.charAt(end)) < 0) {
            end++;
        }
        return end;
    }
}
