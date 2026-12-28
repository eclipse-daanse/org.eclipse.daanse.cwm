# org.eclipse.daanse.cwm.resource.relational.jdbc.standalone

A live database and a CWM relational model, both ways, in plain Java without an OSGi runtime:
`CwmJdbcImport` reads a database into a `relational::Catalog`, `CwmJdbcExport` writes a model into
a database. Both choose their part by the same [selection rules](../../../maven/README.md#selection-rules).
The module wires by hand what OSGi wires as services: the `CwmLoader` with the `PrivilegeLoader` as
its part on the reading side, the DDL generator of [`ddl.render`](../ddl.render) on the writing
side. It is the core of the Maven goals [`cwm-jdbc:import`](../../../maven/jdbc/README.md) and
[`cwm-jdbc:export`](../../../maven/jdbc/README.md#writing-a-model-into-a-database-cwm-jdbcexport).

## Relations

- Reads with [`load.jdbc`](../load.jdbc) and [`load.privilege`](../load.privilege) on the metadata
  snapshot of the Daanse SQL library, through the metadata provider of the database product.
- Brings no database: the dialect and the metadata provider of each database come from its module
  of the Daanse SQL library, which the application names beside the driver, see
  [Databases](#databases).
- Writes with [`ddl.render`](../ddl.render): the statements are those `cwm-ddl:generate` writes
  into its script files for the same model, selection and settings.
- Brings [`emf/standalone.impl`](../../../emf/standalone.impl/README.md) for reading and writing the XMI.
- What a database spells its own way after a round trip is let pass by the tolerances of the
  [`diff`](../diff) module, `Tolerance.roundTrip(dialect)`.

## Databases

Each database the application reads or writes needs its module of the Daanse SQL library on the
class path, `org.eclipse.daanse.sql.dialect.db.<x>`, with its JDBC driver. The module holds the
dialect the DDL is written in and the metadata provider that reads the database whole; both are
found by the product name the driver reports. An application that reads and writes Oracle names:

```xml
<dependency>
  <groupId>org.eclipse.daanse</groupId>
  <artifactId>org.eclipse.daanse.cwm.resource.relational.jdbc.standalone</artifactId>
  <version>0.0.1-SNAPSHOT</version>
</dependency>
<dependency>
  <groupId>org.eclipse.daanse</groupId>
  <artifactId>org.eclipse.daanse.sql.dialect.db.oracle</artifactId>
  <version>0.0.1-SNAPSHOT</version>
  <scope>runtime</scope>
</dependency>
<dependency>
  <groupId>com.oracle.database.jdbc</groupId>
  <artifactId>ojdbc11</artifactId>
  <version>23.26.4.0.0</version>
  <scope>runtime</scope>
</dependency>
<dependency>
  <groupId>org.slf4j</groupId>
  <artifactId>slf4j-simple</artifactId>
  <version>2.0.20</version>
  <scope>runtime</scope>
</dependency>
```

| Database | Module | Driver |
| --- | --- | --- |
| PostgreSQL | `org.eclipse.daanse.sql.dialect.db.postgresql` | `org.postgresql:postgresql` |
| Oracle | `org.eclipse.daanse.sql.dialect.db.oracle` | `com.oracle.database.jdbc:ojdbc11` |
| SQL Server | `org.eclipse.daanse.sql.dialect.db.mssqlserver` | `com.microsoft.sqlserver:mssql-jdbc` |
| MySQL | `org.eclipse.daanse.sql.dialect.db.mysql` | `com.mysql:mysql-connector-j` |
| MariaDB | `org.eclipse.daanse.sql.dialect.db.mariadb` | `org.mariadb.jdbc:mariadb-java-client` |
| H2 | `org.eclipse.daanse.sql.dialect.db.h2` | `com.h2database:h2` |
| DuckDB | `org.eclipse.daanse.sql.dialect.db.duckdb` | `org.duckdb:duckdb_jdbc` |

Without the module of its database the import reads the JDBC metadata alone, which show what the
connected user sees, and warns, naming the module to add:

```text
WARNING: no metadata provider for Oracle: add org.eclipse.daanse.sql.dialect.db.oracle; reading the JDBC metadata alone, in scope USER
```

A database no module knows (Derby, SQLite, …) is read the same way, with a warning only where
`DATABASE` was asked for. The catalog of either says `daanse.jdbc.scope` = `USER` and, where `DATABASE` was asked
for, `daanse.jdbc.scope.requested` = `DATABASE`, as the catalog of a connection without the right
to read the whole database does. A strict read in scope `DATABASE` (`withStrictScope(true)`) fails
instead, before anything is read, with a `MetadataScopeException` that names the module, or, for a
database no module knows, says that there is no metadata provider for it. The export needs the
dialect and fails without it, with an `IllegalStateException`:
`no dialect for Oracle: add org.eclipse.daanse.sql.dialect.db.oracle`.

## Example

```java
Selection part = CwmJdbcExport.selection(List.of("schema:sales", "is:role", "!is:documentary"));

// write: cut a copy of the model, write its DDL in the database's dialect, run it
Exported done = CwmJdbcExport.write(connection, model, part, ExportSettings.defaults().withDropFirst(true));
done.selected().leftOut();       // what the selection left out, each with the rule or consequence
done.executed();                 // the statements that ran, in their order
done.skipped();                  // the statements of the drop script whose element was not there

// read back what the database holds of what was written, and compare
Catalog back = CwmJdbcImport.load(connection, done.readBack());
CatalogDiff diff = CatalogDiffer.create().diff(done.selected().model(), back,
        DiffSettings.defaults().withTolerances(Tolerance.roundTrip(done.dialect())));

// or read a database by rules of its own
Catalog sales = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults().withCatalogName("shop")
        .withSelection(CwmJdbcImport.selection(List.of("schema:sales", "is:role"))));
CwmPackages.save(Path.of("target", CwmJdbcImport.fileName(sales)), List.of(sales));

// or many schemas at once, each on a connection of its own the data source opens
Catalog fast = CwmJdbcImport.load(dataSource, JdbcToCwmConfig.defaults().withCatalogName("shop")
        .withParallelism(8));

// or with the rules written as methods: the same selection as the texts in the comment
Catalog own = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults().withCatalogName("shop")
        .withSelection(CatalogSelection.builder()
                .withoutSystemSchemas()     // !is:systemSchema
                .withoutSchema("audit")     // !schema:audit
                .withoutPrivileges()        // !is:privilege
                .build()));

// or read what the connected user may see, instead of the whole database
Catalog mine = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults().withCatalogName("shop")
        .withScope(MetadataScope.USER));
```

Each of `load` and `write` takes a `Connection` (left open), a `DataSource` or a URL with user,
password, driver class and class loader; `Connections.connect` opens a connection by URL the same
way for any other use: the driver class when given, otherwise the first driver of the class loader
that accepts the URL, finally `DriverManager`.

## Reading: the scope

`load` reads in the scope of the configuration, `JdbcToCwmConfig.scope()`: `MetadataScope.DATABASE`,
the default, the whole database as its administrator sees it, or `MetadataScope.USER`, what the
connected user may see, the objects it holds a right on, the roles it holds and the grants that
concern it. The metadata provider of the database chooses how
(`MetadataProviders.forConnection(connection, scope)`); without one the JDBC metadata are read, in
`USER` (see [Databases](#databases)). Some databases want a right for
`DATABASE`; a connection that lacks it is read in `USER`, the whole snapshot, and with
`withStrictScope(true)` the call fails instead, before anything is read, with a
`MetadataScopeException` (an `SQLException`) that names the right. The catalog says what it holds:
the tagged value `daanse.jdbc.scope` (`RelationalNames.SCOPE_TAG`) is the scope it was read in,
`daanse.jdbc.scope.requested` (`RelationalNames.REQUESTED_SCOPE_TAG`) the scope it was asked for,
where the two differ. The right each database wants, and what each shows a user, is shown by the
example [`jdbc.load`](../../../examples/jdbc.load/README.md).

## Reading: several schemas at once

With `JdbcToCwmConfig.withParallelism(n)`, `n` above 1, the columns, keys, indexes, routines and
grants of up to `n` schemas are read at once, each on a connection of its own; where a database
answers per table, as for the column grants, up to `n` tables. The first connection is the one
`load` is given or opens; the others come from the `DataSource`, or for a URL are opened the same
way, when they are first needed, and are closed before `load` returns. A pool serves, as long as
it gives that many connections at once; where it, or the database, gives fewer, the reading goes on
with those it has, and the log says so at WARNING. The catalog is the one reading on one connection
gives. Each connection reads at its own moment: what changes in the database while it is read may
be seen by one connection and not by another.

A `Connection` alone is read on it alone, as are the JDBC metadata without a metadata provider.
An in-memory database that each connection opens anew (`jdbc:h2:mem:` without a name,
`jdbc:duckdb:`, `jdbc:sqlite::memory:`) is read on one connection: a second one would see an empty
database. The default is 1.

## Reading: the schemas the selection leaves out

A schema the selection leaves out as a whole is not read: neither its tables, views and routines
nor the grants on them are asked for. That is a schema an exclude rule matches (`!schema:audit`,
`!is:systemSchema`), or one no include rule names where every include rule that can take a table
names schemas (`schema:sales`, beside `party:`, `is:role` or `is:privilege`). The catalog is the
one reading everything and cutting afterwards would give; the roles, users and memberships are read
as before. The schemas the database keeps for itself, as its metadata provider names them, carry
`daanse.jdbc.systemSchema=true` (`RelationalNames.SYSTEM_SCHEMA_TAG`), which `is:systemSchema`
tests; the DDL does not write the tagged value and a comparison does not compare it. The log names
at INFO how many schemas were not read, at DEBUG which.

## Writing

- **Dialect.** `Dialects.forConnection` maps the product name the database reports (the URL as
  fallback) to a dialect id: `postgresql`, `mysql`, `mariadb`, `oracle`, `sqlserver`, `h2`,
  `duckdb`; another database is an error that names the known ids. `ExportSettings.withDialect`
  names one instead. The dialect comes from the module of the database, see
  [Databases](#databases).
- **Drop first.** With `dropFirst` the drop script of the same model runs before the create script,
  written with `IF EXISTS`, so an export runs again and again. `IF EXISTS` alone does not do it:
  `REVOKE` and `DROP ROLE` have no such clause, nor have `DROP CONSTRAINT` and `DROP INDEX` in
  MySQL, an `ALTER TABLE` that drops a constraint fails without its table, and H2 fails a
  `DROP … IF EXISTS` without its schema. Before it runs, the database is asked what it holds of the
  model: the schemas the model is written into are read in one go as the import reads them, their
  tables and views with the keys, unique constraints, checks, foreign keys, indexes and triggers;
  the routines through the JDBC metadata; roles and users through the metadata provider of the
  database. A `DROP SCHEMA`, `DROP TABLE` or `DROP VIEW` runs where its element is there, a
  `DROP MATERIALIZED VIEW` where the view is there materialized, a `DROP VIEW` where it is there
  plain; what
  drops a unique constraint, check, foreign key, index or trigger runs where its table holds that
  element under the name the statement gives it, so a constraint the model gained since the last
  export is skipped; a `DROP FUNCTION` or `DROP PROCEDURE` runs where a routine of its name is
  there; a `DROP ROLE` or `DROP USER` runs where the role or the user is there; a
  `REVOKE` where the grantee and the table, routine or role it is on are there. Each statement is
  kept with the element it is written for, so this is decided by the element, not by the text, and
  no failure of a statement that runs is passed over. Where the metadata provider does not report
  roles and users (H2, DuckDB), the statements on them run as written.
- **Names in the drop script.** An element without a name is dropped under the name
  `RelationalNames` gives it, by which the import also names what a database reports without one.
  A primary key has no statement of its own, it goes with its table, so the name a database gives
  it (`PRIMARY` in MariaDB and MySQL, `<table>_<columns>_pkey` in DuckDB) does not count; nor do
  the names DuckDB gives the constraints it declares in `CREATE TABLE`. A constraint, index or
  trigger the database holds under another name than the model's (made by another tool, renamed,
  or named by an earlier model) is not dropped by a statement that names the model's name: that
  statement is skipped, and the element goes with the `DROP TABLE` of its table. A foreign key
  left this way refers to its table until then; where the script drops the referenced table
  first, that `DROP TABLE` fails, unless `cascade` is set and the dialect writes `CASCADE`.
- **Transaction.** Where the metadata say the database runs DDL in transactions
  (`supportsDataDefinitionAndDataManipulationTransactions`, and DDL neither commits nor is ignored),
  both scripts run in one transaction, which a failure rolls back; PostgreSQL and DuckDB do.
  Elsewhere, H2 for one, each statement is committed as it runs, and a failure leaves what ran
  before it. The auto-commit state of the connection is restored afterwards, a connection passed
  in stays open, and a transaction the caller has open on it is committed with the export.
- **What the dialect cannot write.** A model can hold more than the dialect writes, a
  materialized view where the database has none, a descending index column where it keeps every
  column ascending, a user where it has no users; the cases are listed in the README of
  [`cwm-ddl`](../../../maven/ddl/README.md#what-is-not-written). By default such an element is
  written plainer or left out, and the log names each case as a warning. With
  `ExportSettings.defaults().withDdl(DdlSettings.defaults().withStrict(true))` the export fails
  before anything runs, with an `UnwritableException` that names every case: the element, what the
  dialect cannot write, the dialect.
- **Failure.** A statement the database rejects ends the export with a `StatementFailedException`:
  the statement, its position in its script, the element it is written for by kind and qualified
  name, whether it was rolled back and what ran before it, with the database's `SQLException` as
  cause.
- **Reading back.** `Exported.readBack()` is the configuration that reads back what the export
  wrote, for `CwmJdbcImport.load`: the catalog under the name of the model, the comments as
  written, and the rules the model was cut by. A database holds more than any model written into
  it: the schemas it keeps for itself (`public`, `information_schema`, `main`), its login users and
  predefined roles, what other models put there; rules without an include rule, such as
  `Selection.all()`, reach all of it. So the read back also leaves out every schema and every role
  or user the written model does not hold, by name. Within the schemas and parties it holds, the
  database is read as the rules select, so a table there beyond the written ones shows as a
  difference.

## Logging

`load` logs each of its steps at INFO: the Daanse SQL library what it reads of the database, step by
step with its count and its source (the metadata provider or plain JDBC); this module and
the loaders the snapshot, the structure, the parties and privileges, and what the selection kept of
how many. The SQL library writes to SLF4J, the loaders and `CwmJdbcImport` to `System.Logger`. An
application that logs through SLF4J puts the bridge `org.slf4j:slf4j-jdk-platform-logging` (in the
version of its `slf4j-api`) on its runtime class path, and both come out in one log, at the levels of
its SLF4J back end. The module does not bring the bridge itself: it is a library, and the bridge
decides for the whole JVM where `System.Logger` writes. Without it, `System.Logger` writes to
`java.util.logging`, by default INFO and above to the console. The example
[`jdbc.load`](../../../examples/jdbc.load/README.md) has the bridge beside `slf4j-simple`:

```text
-Dorg.slf4j.simpleLogger.defaultLogLevel=info
-Dorg.slf4j.simpleLogger.log.org.eclipse.daanse.sql.jdbc=debug
-Dorg.slf4j.simpleLogger.log.org.eclipse.daanse.cwm.resource.relational=trace
```

DEBUG adds a line per schema, per table where JDBC is asked table by table, and per grant left out;
TRACE a line per table and view the selection keeps or leaves out, and per party with its kind.

## Tests

`CwmJdbcImportReadsWhatTheSelectionKeepsTest` loads H2 by a number of selections, among them
`!schema:SECRET`, `schema:SHOP`, `schema:SHOP` with `party:*`, `table:ORDERS`, `!is:systemSchema`
and none, and compares each catalog with the one of a snapshot of everything cut afterwards; a
connection that notes what it is asked shows that a schema left out is never named; on PostgreSQL
the same with roles, users and grants on a schema left out; an include rule that matches nothing
fails as before. `CwmJdbcImportTest` connects through a class loader, loads by URL and from a
`DataSource`, reads the roles and privileges as the rules select them (PostgreSQL in a
container), fails on an include rule that matches nothing, and reads H2 strictly in `DATABASE` and
in `USER`, each catalog tagged with its scope; H2 reporting Oracle, whose module is missing, or
Derby, which no module knows, is read in `USER`, asked for `DATABASE`, and a strict read in
`DATABASE` fails for both. `CwmJdbcExportTest` writes into H2 and DuckDB in the process, again and
again with `dropFirst`, reads back with `readBack()` and compares with `CatalogDiffer` under
`Tolerance.roundTrip`: no differences; read back by the rules alone, H2's own schemas come too,
while `readBack()` reads the written schemas and shows a table added there; DuckDB gets one schema
by a selection, which the result reports; a rejected statement on H2 is named, and what ran before
it remains; a model that gained a check without a name, a unique constraint, an index and a foreign
key since its last export goes in again with `dropFirst`, the statements that would drop them
skipped, and comes back as written. `CwmJdbcExportPgTest` does the round trip
of everything, roles and privileges included, on PostgreSQL, with `dropFirst` twice in a row and
once more after the schemas went and the roles stayed; the read back holds neither `public` nor
the login user. A failure there leaves nothing behind. A model that gained constraints, an index
and a trigger goes in again there too, its new drop statements skipped. `CwmJdbcExportMySqlTest`
does the same on MySQL, where `DROP CONSTRAINT` and `DROP INDEX` have no `IF EXISTS` and a
statement that names what the database does not hold would fail.
