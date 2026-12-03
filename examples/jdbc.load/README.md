# A database → CWM, in one call

One call reads a database into one CWM catalog: its schemas with their tables, views, columns and
SQL types, keys, constraints, indexes, triggers, functions and procedures, and its roles and users
with their privileges. The same code reads Oracle, PostgreSQL, SQL Server, MySQL and MariaDB: the
URL picks the driver, the driver the metadata provider. The call names the scope it reads in, the
whole database as its administrator sees it, or what the connected user may see. Plain Java, no
OSGi, no Maven plugin, started from the IDE. From a build, the goal
[`cwm-jdbc:import`](../../maven/jdbc/README.md) reads a database the same way.

## The call

```java
try (Connection connection = DriverManager.getConnection(url, user, password)) {
    Catalog all = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults()
            .withCatalogName("shop").withScope(MetadataScope.DATABASE).withStrictScope(true));
    Catalog mine = CwmJdbcImport.load(connection, JdbcToCwmConfig.defaults()
            .withCatalogName("shop").withScope(MetadataScope.USER));
}
```

`CwmJdbcImport.load` takes a snapshot of the metadata in the scope of the configuration and maps it
onto CWM: `relational::Schema` with its tables and all they hold; the roles and users as
`businessinformation::ResponsibleParty`, owned by the catalog and marked by the stereotypes
`databaseRole` and `databaseUser`; their privileges, each owned by its grantee: on a table, a view
or some of their columns, the `EXECUTE` on a function or procedure, the membership in a role.
`JdbcToCwmConfig.defaults()` reads in `DATABASE` and falls back where the connection may not (see
[below](#a-connection-that-may-not-read-the-whole-database)); the first call above, strict, fails
there instead. The connection stays open.

## The classes

| Class | Does |
| --- | --- |
| `LoadDatabase` | `config(catalogName, rules, scope)` is the configuration of a catalog of what the rules select, read in a scope; `load(connection, catalogName, rules, scope)` reads with it, the call every test makes. `SHOP_RULES` are the rules of the shop in Oracle's spelling. `main` reads a database and saves the catalog. |
| `Inventory` | `of(catalog)` lists what a catalog holds, one sorted list per kind, and the scope it was read in; `print` writes it to the console. The tests compare inventories. |

Beside `jdbc.standalone` the POM names, for each of the five databases, its JDBC driver and its
module of the Daanse SQL library, `org.eclipse.daanse.sql.dialect.db.<x>`, which holds the metadata
provider. Without the module the import reads the JDBC metadata alone, in scope `USER`, and warns,
naming the module to add; see
[Databases](../../resource/relational/jdbc.standalone/README.md#databases) of `jdbc.standalone`.

## Two scopes

| Scope | The catalog holds |
| --- | --- |
| `MetadataScope.DATABASE` | the whole database: every schema with all it holds, every role and user, every membership and grant |
| `MetadataScope.USER` | what the connected user may see: the objects it holds a right on, through itself or a role, also in schemas of others; the roles it holds; its memberships and those of its roles; the grants that concern it. What it may not see is missing, without an error. |

The catalog says which it holds: the tagged value `daanse.jdbc.scope`
(`RelationalNames.SCOPE_TAG`) is `DATABASE` or `USER`, the scope it was read in, and
`daanse.jdbc.scope.requested` (`RelationalNames.REQUESTED_SCOPE_TAG`) the scope it was asked for,
where the two differ. `CatalogDiffer` does not compare them: two catalogs of the same database, read
in the two scopes, differ by what one of them holds beyond the other, nothing else.

### The right to read the whole database

| Database | `DATABASE` needs, as `MetadataScopeException.requirement()` names it | The tests read the whole database as |
| --- | --- | --- |
| Oracle | `SELECT_CATALOG_ROLE or SELECT ANY DICTIONARY` | `CATALOG_READER`, holding `CREATE SESSION` and `SELECT_CATALOG_ROLE` and no right on any object: no DBA |
| PostgreSQL | nothing: the system catalog shows every user everything | the user of the container; the clerk reads the whole database as well |
| SQL Server | `VIEW DEFINITION on the database` | `catalog_reader`, a login and user holding `VIEW DEFINITION` and no right on any object |
| MySQL | `SELECT, SHOW VIEW, TRIGGER ON *.*` | `catalog_reader`, holding `SELECT`, `SHOW VIEW` and `TRIGGER` on every object and no other right: no `root` |
| MariaDB | `SELECT, SHOW VIEW, TRIGGER, EXECUTE ON *.*` | `catalog_reader`, holding `SELECT`, `SHOW VIEW`, `TRIGGER` and `EXECUTE` on every object and no other right: no `root` |

The requirement of MySQL and MariaDB is written as a DBA grants it:
`GRANT SELECT, SHOW VIEW, TRIGGER ON *.* TO catalog_reader`. `information_schema` shows a reader
only the objects it holds a right on, and their definitions only with some: without `SELECT` it
shows no column, without `SHOW VIEW` no query of a view, without `TRIGGER` no trigger, and on
MariaDB without `EXECUTE` no column of a view that calls a function. `SELECT` on the grant tables
of the schema `mysql` alone is not enough: such a reader sees no schema it holds no other right on,
and is read in `USER`. Unlike the rights on Oracle and SQL Server, these let the reader read every
row of every table as well, and on MariaDB run every routine; neither database has a right that
shows the whole structure without them. Which right shows what, and on which versions, says the
README of the database modules in `dialect/db` of the Daanse SQL library.

### A connection that may not read the whole database

Asked for `DATABASE` without the right, the connection is read in `USER`, the whole snapshot, never
a mix of both: the catalog is the one `USER` gives, `daanse.jdbc.scope` is `USER` and
`daanse.jdbc.scope.requested` is `DATABASE`. The log says so:

```text
[WARN] The connection to Oracle may not read the metadata in scope DATABASE, which needs SELECT_CATALOG_ROLE or SELECT ANY DICTIONARY: read in scope USER
```

With `withStrictScope(true)` the call fails instead, with a `MetadataScopeException`, an
`SQLException`, before the snapshot is read: `product()`, `requested()` (`DATABASE`),
`available()` (`USER`) and `requirement()`, the right of the table above, which the message names
too.

## The shop

The tests create the same shop in each database, in the words of that database, and read it with
the rules `schema:shop`, `schema:stock` and `party:shop*`, spelled as the database keeps an unquoted
name (`SHOP` in Oracle):

```text
shop
  customer           id PK, email UNIQUE (uc_customer_email), name, CHECK ck_customer_email
  orders             id PK, customer_id → customer (fk_orders_customer), qty CHECK ck_orders_qty, total,
                     INDEX idx_orders_customer (customer_id), TRIGGER trg_orders_inserted AFTER INSERT
  v_customer_orders  name, qty, total
  order_count(p_customer)              a function
  place_order(p_id, p_customer, p_qty) a procedure
stock
  product            id PK, name
  secret             id PK, note
role shop_reader   SELECT on customer, orders, v_customer_orders and stock.product, EXECUTE on order_count
role shop_writer   INSERT and UPDATE (qty) on orders, EXECUTE on place_order, member of shop_reader
role shop_auditor  SELECT on stock.secret
user shop_clerk    member of shop_writer, SELECT on v_customer_orders WITH GRANT OPTION
user shop_boss     member of shop_auditor
```

`party:shop*` takes the roles, users and other grantees whose name starts with `shop`, with their
privileges, and no schema of that name: in Oracle every user is a schema too.

The catalog reader of the table above reads everything. `shop_clerk` reads in `USER` what its roles
let it see: all of `shop` and `stock.product`; not `stock.secret`, not `shop_auditor` and not
`shop_boss`. In Oracle the clerk's catalog, as `Inventory.print` writes it:

```text
scope USER
schemas (2)
  SHOP
  STOCK
tables (3)
  SHOP.CUSTOMER (ID, EMAIL, NAME)
  SHOP.ORDERS (ID, CUSTOMER_ID, QTY, TOTAL)
  STOCK.PRODUCT (ID, NAME)
views (1)
  SHOP.V_CUSTOMER_ORDERS (NAME, QTY, TOTAL)
primaryKeys (3)
  SHOP.CUSTOMER (ID)
  SHOP.ORDERS (ID)
  STOCK.PRODUCT (ID)
uniqueConstraints (1)
  SHOP.CUSTOMER UC_CUSTOMER_EMAIL (EMAIL)
checks (2)
  SHOP.CUSTOMER CK_CUSTOMER_EMAIL
  SHOP.ORDERS CK_ORDERS_QTY
foreignKeys (1)
  SHOP.ORDERS FK_ORDERS_CUSTOMER (CUSTOMER_ID) -> SHOP.CUSTOMER
indexes (1)
  SHOP.ORDERS IDX_ORDERS_CUSTOMER (CUSTOMER_ID)
triggers (1)
  SHOP.ORDERS TRG_ORDERS_INSERTED after insert
functions (1)
  SHOP.ORDER_COUNT (P_CUSTOMER)
procedures (1)
  SHOP.PLACE_ORDER (P_ID, P_CUSTOMER, P_QTY)
roles (2)
  SHOP_READER
  SHOP_WRITER
users (3)
  SHOP
  SHOP_BOSS
  SHOP_CLERK
otherParties (0)
privileges (11)
  SHOP_CLERK: MEMBER OF SHOP_WRITER
  SHOP_CLERK: SELECT ON SHOP.V_CUSTOMER_ORDERS WITH GRANT OPTION
  SHOP_READER: EXECUTE ON SHOP.ORDER_COUNT
  SHOP_READER: SELECT ON SHOP.CUSTOMER
  SHOP_READER: SELECT ON SHOP.ORDERS
  SHOP_READER: SELECT ON SHOP.V_CUSTOMER_ORDERS
  SHOP_READER: SELECT ON STOCK.PRODUCT
  SHOP_WRITER: EXECUTE ON SHOP.PLACE_ORDER
  SHOP_WRITER: INSERT ON SHOP.ORDERS
  SHOP_WRITER: MEMBER OF SHOP_READER
  SHOP_WRITER: UPDATE (QTY) ON SHOP.ORDERS
```

and what it does not see, `CatalogDiffer.create().diff(database, user).lines()`:

```text
membership of SHOP: member of SHOP_AUDITOR only left
membership of SHOP: member of SHOP_READER only left
membership of SHOP: member of SHOP_WRITER only left
membership of SHOP_BOSS: member of SHOP_AUDITOR only left
role SHOP_AUDITOR: only left
table shop.STOCK.SECRET: only left
```

## Where the databases differ

Each database shows the clerk what it may see by its own rules. The tests expect the shop above in
every database and state each difference in the test of the database, with its reason:

| Database | The clerk's catalog, and the whole one |
| --- | --- |
| Oracle | `ALL_USERS` names every user to every user: the clerk's catalog holds the users `SHOP` and `SHOP_BOSS`, without their memberships, which Oracle shows no one but the member. The owner `SHOP`, which creates the roles, is their member `WITH ADMIN OPTION`; the whole catalog holds these memberships. |
| PostgreSQL | as the shop above. Every user may read the whole database, so the clerk, asked for `DATABASE`, reads it, strictly or not; there is no fallback. |
| SQL Server | without `VIEW DEFINITION` a user sees no definition: the clerk's catalog holds the checks without their condition and the trigger without its body, each another one than in the whole catalog, the function and the procedure without their bodies, the view without its query. |
| MySQL | a role and a user are both accounts: the parties have no stereotype (`otherParties`). The clerk sees no trigger (`information_schema.TRIGGERS` needs the `TRIGGER` privilege), not the query of the view (`SHOW VIEW`), and neither routine nor their two grants: `information_schema.ROUTINES` leaves out a routine whose `EXECUTE` comes through a role granted on that routine alone. |
| MariaDB | the clerk sees no check (`information_schema` shows a check only to a holder of a right on the whole schema) and no definition: the trigger without its body, another one than in the whole catalog, the function and the procedure without their bodies, the view without its query. |

## Running it from the IDE

Run `LoadDatabase.main` with this module as working directory. It reads the database at the system
properties `load.url`, `load.user` and `load.password`, else at the environment variables
`LOAD_URL`, `LOAD_USER` and `LOAD_PASSWORD`, else at `jdbc:oracle:thin:@//localhost:1521/FREEPDB1`
as `shop` with password `shop`. `load.scope` (`LOAD_SCOPE`) is `database`, the default, or `user`;
`load.strict=true` (`LOAD_STRICT`) fails where the connection may not read in that scope instead of
falling back. The arguments are the rules, one each; without arguments `SHOP_RULES`, the shop above
in Oracle's spelling, whose include rules fail the call where the database holds no such schema or
party. It prints the rules and the inventory and saves the catalog below `target/cwm-load`; where
it was read in another scope than asked for, the first line of the inventory says so:
`scope USER (asked for DATABASE)`.

`src/main/resources/simplelogger.properties` lets warnings through, such as what the metadata
provider could not read. `-Dorg.slf4j.simpleLogger.defaultLogLevel=info` adds the steps of the
reading and the loading, `debug` a line per schema, per table read one by one and per grant left
out, `trace` a line per table and party. The bridge `slf4j-jdk-platform-logging` sends the lines of
the CWM loaders, which log through `System.Logger`, to `slf4j-simple` as well, so one setting covers
both:

```text
[INFO] DatabaseServiceImpl - Reading the metadata of Oracle 23.26 with OracleMetadataProvider in scope DATABASE, asked for DATABASE
[INFO] DatabaseServiceImpl - columns: 140114 in 31 schemas (provider)
[INFO] DatabaseServiceImpl - column privileges: 10000 of 10908 tables
[INFO] DatabaseServiceImpl - Read Oracle in 24 steps: 31 schemas, 10908 tables and views, 140114 columns, 472 routines
[INFO] CwmJdbcImport - snapshot read in scope DATABASE, asked for DATABASE
[INFO] CwmLoaderImpl - structure of shop: 1 schemas, 2 tables, 1 views, 12 columns, 2 primary keys, 1 unique constraints, 1 foreign keys, 1 check constraints, 1 indexes, 0 triggers, 0 routines, 0 descriptions
[INFO] PrivilegeLoaderImpl - privileges: 2 on tables, 1 on columns, 0 on routines, 193 memberships; 8512 left out
[INFO] CwmLoaderImpl - selection of 2 rules: kept 1 of 31 schemas, 3 of 10840 tables and views, 3 parties
```

## Tests

Each test needs Docker or Podman and is skipped without.

| Test | Image | Reads the whole database as |
| --- | --- | --- |
| `OracleLoadTest` | `gvenzl/oracle-free:23-slim-faststart` | `CATALOG_READER` |
| `PostgreSqlLoadTest` | `postgres:16-alpine` | the user of the container |
| `SqlServerLoadTest` | `mcr.microsoft.com/mssql/server:2022-latest` | `catalog_reader` |
| `MySqlLoadTest` | `mysql:lts` | `catalog_reader` |
| `MariaDbLoadTest` | `mariadb:lts` | `catalog_reader` |

All five run the same tests of `WholeDatabaseContract` on their database:

| Test | Checks |
| --- | --- |
| `everythingIsReadInDatabaseScope` | the catalog reader's catalog, read in `DATABASE`: the shop above, `daanse.jdbc.scope` = `DATABASE` and no requested scope, the rules of the privilege model hold |
| `theClerkSeesItsPartInUserScope` | the clerk's catalog, read in `USER`: its part, `daanse.jdbc.scope` = `USER`, the rules of the privilege model hold |
| `whatTheClerkDoesNotSee` | the differences of the two catalogs, as `CatalogDiffer` lists them, are exactly what the clerk may not see |
| `databaseScopeFallsBackOrFailsStrict` | the clerk asks for `DATABASE`: its catalog is the one of `USER`, tagged `USER`, asked for `DATABASE`; strictly, a `MetadataScopeException` that names the right of the table above, thrown before the snapshot asked the connection for a single catalog, schema, table, column, type or routine. PostgreSQL: the clerk reads the whole database, strictly or not. |
| `theSchemasOfTheDatabaseAreLeftOutUnread` | read by `!is:systemSchema` alone, the catalog holds `shop` and `stock` and none of the schemas the metadata provider names as the database's own, and no name of those is handed to the metadata of the connection or bound to a statement |
| `theCatalogIsSavedAsXmiAndReadBackTheSame` | both catalogs, saved as XMI and read back, hold the same |
