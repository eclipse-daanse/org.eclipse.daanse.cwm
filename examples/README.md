# Examples

Programs that show how the libraries of this repository work together, in plain Java, without
OSGi and without the Maven plugins. Each example is a module that starts from the IDE and has
tests that run it.

| Module | Shows |
| --- | --- |
| [`jdbc.load`](jdbc.load/README.md) | a database read into one CWM catalog with one call: schemas, tables, views, keys, constraints, indexes, triggers, functions, procedures, roles, users and their privileges; in two scopes, the whole database as its administrator sees it and what a user may see, with the right each database wants for the whole and the fallback without it; the same code on Oracle, PostgreSQL, SQL Server, MySQL and MariaDB |
| [`jdbc.roundtrip`](jdbc.roundtrip/README.md) | a CWM relational model held in Java code → DDL → PostgreSQL (with roles, a user and privileges) and DuckDB (a part chosen by rules, in Java and as text) → read back into CWM → compared with what was written |
