# Deployment: where the data of a catalog lies

`Deployments` says where the relational catalog of a model is served, with CWM Foundation
SoftwareDeployment alone (specification 5.7). The OLAP server runs on the `Machine` `olap server`;
its JDBC driver is the `DataProvider` `jdbc` with the `Component` `jdbc`; each way to the data is a
`ProviderConnection` of that provider, and the server chooses one by its name. A connection reaches
a `DataManager` whose `dataPackage` is the relational `Catalog`. The name of the manager's
`Component` is the database product: `postgresql`, `mysql`, `mariadb`, `oracle`, `sqlserver`, `h2`,
`duckdb`, `clickhouse`, `derby`, `hive`, `impala`, `sqlite` (the ids of `Dialects` in `ddl.render`;
`postgres`, `mssql` and the other aliases name the same products). The manager sits on the machine
of the URL's host (`Machine.hostName`); a file or in-memory database sits on the server's machine
with the file as its `pathname`. The URL is one string, the tag `url` of the connection: a
`ProviderConnection` is a `core::ModelElement` that stands for the connection of a JDBC client to a
DBMS (5.7.1.8), so it holds tagged values and owns nothing. Stand-ins `${name}` (`StandIns` in
`validation`) stay in the model; the server fills them when it starts. The tag `serverId` of a
connection names the login the server holds outside every model; the user the connection reads as is
a `ResponsibleParty` with the responsibility `reads` that the stereotype `databaseUser` of the
privilege model extends; a `PackageUsage` from the connection to a package records the name the
connection knows the package by, where it differs from the package's own name.

The stereotype `jdbcConnection` (`DeploymentStereotypes`) states this form in the model itself. Its
`baseClass` is `ProviderConnection`, its `extendedElement` the connections with a URL, its
`requiredTag` is `url`, and a `stereotypeConstraint` named `serverId` says what the optional tag
holds. CWM has no optional tag of a stereotype, and `TaggedValue.stereotype` is the other end of
`requiredTag`, a containment: the tag of a connection belongs to the connection and meets the
stereotype by its name.

The host name of the machine and the pathname of the data manager say in the structure of the model
what the URL says to the driver; the driver opens the URL, and the two agree (rule D16).

`Deployments.of(name, catalog, product, url)` builds a connection in one line and reuses the
provider, the machine of a host, the component of a product and the stereotype the model already
has, so several calls over one catalog give several connections of one provider. `credentialsAt`,
`readAs` and `alias` add the server id, the user and an alias. `Deployments.connections(part)` and
`served(part, catalog)` read the connections back with name, product, URL, server id, user, aliases
and the packages they reach; `choose` picks one by name. `DeploymentValidator` checks the rules D1
to D16 and states them in `RULES`; `checkAll` takes the parts of a deployment that no model holds as
one. `CredentialRules` in `validation` checks the rules S1 to S3 for any model.

## Relations

- Builds on CWM `softwaredeployment`, `core` (tagged value, stereotype, constraint) and
  `businessinformation` (the user), and on `validation` (findings, stand-ins).
- Neither the OLAP model nor a mapping refers to it: a catalog without a deployment stays valid.
- The user may be the party of the privilege model that holds the grants; `readAs(connection,
  party)` links it.

## Example

A shop in Jena served by PostgreSQL at `${shop.host}`, read as `olap_reader` under the server id
`shop-prod`, and by a DuckDB file `${shop.duckdb}`:

```java
Catalog shop = Catalogs.create(database, "shop");
Schema sales = Schemas.create(shop, "sales");
Deployments.Deployment prod = Deployments.of("prod", shop, "postgresql",
        "jdbc:postgresql://${shop.host}:5432/shop");
deployment.getOwnedElement().addAll(prod.roots());
deployment.getOwnedElement().addAll(
        Deployments.of("lokal", shop, "duckdb", "jdbc:duckdb:${shop.duckdb}").roots());
Deployments.credentialsAt(prod.connection(), "shop-prod");
Stereotype databaseUser = PrivilegeStereotypes.create(PrivilegeStereotypes.DATABASE_USER);
deployment.getOwnedElement().addAll(
        List.of(databaseUser, Deployments.readAs(prod.connection(), "olap_reader", databaseUser)));
```

The deployment part it writes, ids left out (the catalog `shop` lives in the part `database`; the DuckDB
manager's `isCaseSensitive="false"` is the default, which XMI leaves out):

```xml
<ownedElement xsi:type="core:Model" name="deployment">
  <ownedElement xsi:type="softwaredeployment:Machine" name="olap server">
    <deployedComponent xsi:type="softwaredeployment:DataProvider" name="jdbc" pathname="" component="_jdbc" isCaseSensitive="true">
      <resourceConnection name="prod" isReadOnly="true" dataManager="_shop.host.shop">
        <taggedValue tag="url" value="jdbc:postgresql://${shop.host}:5432/shop"/>
        <taggedValue tag="serverId" value="shop-prod"/>
      </resourceConnection>
      <resourceConnection name="lokal" isReadOnly="true" dataManager="_olap_server.shop">
        <taggedValue tag="url" value="jdbc:duckdb:${shop.duckdb}"/>
      </resourceConnection>
    </deployedComponent>
    <deployedComponent xsi:type="softwaredeployment:DataManager" name="shop" pathname="${shop.duckdb}" component="_duckdb" dataPackage="_shop"/>
  </ownedElement>
  <ownedElement xsi:type="softwaredeployment:Component" name="jdbc"/>
  <ownedElement xsi:type="softwaredeployment:Machine" name="shop.host">
    <hostName>${shop.host}</hostName>
    <deployedComponent xsi:type="softwaredeployment:DataManager" name="shop" pathname="" component="_postgresql" isCaseSensitive="true" dataPackage="_shop"/>
  </ownedElement>
  <ownedElement xsi:type="softwaredeployment:Component" name="postgresql"/>
  <ownedElement xsi:type="core:Stereotype" name="jdbcConnection" baseClass="ProviderConnection" extendedElement="_olap_server.jdbc.prod _olap_server.jdbc.lokal">
    <stereotypeConstraint name="serverId">
      <body body="The tag serverId, where the connection has one, names the login the server holds outside the model: letters, digits, '.', '_' and '-'." language="English"/>
    </stereotypeConstraint>
    <requiredTag tag="url" value="the JDBC URL of the connection, one string"/>
  </ownedElement>
  <ownedElement xsi:type="softwaredeployment:Component" name="duckdb"/>
  <ownedElement xsi:type="core:Stereotype" name="databaseUser" baseClass="ResponsibleParty" extendedElement="_olap_reader"/>
  <ownedElement xsi:type="businessinformation:ResponsibleParty" name="olap_reader" responsibility="reads" modelElement="_olap_server.jdbc.prod"/>
</ownedElement>
```

## Rules

| Rule | Severity | Says |
| --- | --- | --- |
| D1 | error | A connection has its provider and its data manager (that it is not its own provider is CWM's C-8-2). |
| D2 | error | The data manager a connection reaches holds at least one data package. |
| D3 | error | A data provider holds no data package of its own. |
| D4 | error | The component of the data manager a connection reaches is named by a database product id; for an alias the message names the id. |
| D5 | error | The connections of a provider have names, each its own. |
| D6 | error | A connection has at most one URL, the tag `url`. |
| D7 | error | A stand-in is well-formed. |
| D8 | error | Stand-ins stand only where the server fills them: the tag `url` of a connection, a host name or IP address of a machine, the pathname of a deployed component, the name of a database user. |
| D9 | error | Given the server's values, every stand-in has one. |
| D10 | error | A server id is a plain name of letters, digits, `.`, `_` and `-`. |
| D11 | error | At most one party marked `databaseUser` names a connection. |
| D12 | warning | The subprotocol of a JDBC URL, where it names a product, names the product of the data manager. |
| D13 | warning | A connection has a URL: without one the server cannot open it. |
| D14 | warning | A party that `reads` over a connection carries the marker `databaseUser`. |
| D15 | warning | A connection with a URL carries the stereotype `jdbcConnection`. |
| D16 | warning | The machine and the pathname of the data manager agree with the URL: a host name or IP address of the machine is the host of the URL; without a host the machine is the provider's and the pathname is the file of the URL. What the model leaves out agrees; stand-ins that differ agree unless the server's values are given and differ too. |
| S1 | error | No tagged value has a tag named like a credential (`password`, `dbPassword`, `api_key`; not `passThrough`, `tokenizer`). |
| S2 | error | No set attribute is named like a credential. |
| S3 | error | No text value holds a URL with user info, an Oracle `user/password@` or a parameter named like a credential (`password=`, `sslpassword=`, `token=`). |

Messages name the rule, the element and the feature, tag or parameter, never a value.

## What is not here

- No `SoftwareSystem`, `DeployedSoftwareSystem` or `Site`: products as releases, installations and
  places belong to an operations model, which may attach them to the same machines and components
  (a deployed software system lists the deployed components, a site holds the machines) without
  changing this form.
- No `DataService` of DCAT for the URL: a data service publishes an interface to those who read a
  catalog of data; the URL a driver opens belongs to the connection.
- No class of its own and nothing of CWM OLAP: its `DeploymentGroup` deploys an OLAP schema, not a
  database.
- No credential, not even as a stand-in: the server reads the login for a `serverId` from outside
  the model.
- No order among the connections and no "first one reachable": the server chooses by name, and
  refuses to start when several connections reach the data and none is named.
