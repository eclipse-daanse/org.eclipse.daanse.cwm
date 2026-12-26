# org.eclipse.daanse.cwm.model.daanse.resource.relational.privilege

The common core of database grants, as a Daanse extension of CWM (CWM 1.1 has no security
package). The holder of a grant is a `businessinformation::ResponsibleParty` itself; it owns its
privileges as `ownedElement` (the grantee is the namespace). There is no role class and no root
container: a party stands in any namespace, usually the relational catalog. A privilege is one row
of a grant catalog (`information_schema.table_privileges`, `ALL_TAB_PRIVS`, `SYSCAT.TABAUTH`): its
target, perhaps its grantor and WITH GRANT OPTION (`grantable`, null where unknown). There is no
deny: what no privilege grants is not permitted.

| Class | Target | Action |
| --- | --- | --- |
| `TablePrivilege` | a `relational::NamedColumnSet` (table or view), perhaps some of its columns (none: the whole table) | `TablePrivilegeAction`: `SELECT`, `INSERT`, `UPDATE`, `DELETE`, `REFERENCES` |
| `SchemaPrivilege` | a `relational::Schema`: every table and view of it, also one added later | `TablePrivilegeAction` |
| `ProcedurePrivilege` | a `relational::Procedure` | EXECUTE, by the class |
| `RolePrivilege` | another party, whose privileges the grantee holds (GRANT role TO grantee) | the membership, by the class; `grantable` is WITH ADMIN OPTION |

A schema privilege and the privileges on its tables and columns meet by OR: a table is read whole
when its schema or the table is granted whole, a column when its table is read whole or the column
is named.

## Markers

What a party is, and where its privileges hold, is said by a `core::Stereotype` with base class
`ResponsibleParty` that names the parties it marks (`PrivilegeStereotypes`):

- `databaseRole` and `databaseUser`: the party is a principal of the database; its privileges hold
  there, and DDL, the comparison of catalogs and the loader deal with it.
- `guardRole`: the party is a role of the guard of the server in front of the database (its SQL
  guard and the schema rowsets it answers); it may stand beside a database marker.
- No marker of these (PUBLIC, or a principal of a database that does not tell users from roles):
  the privileges hold in the database.

A party and its marker must lie in one model when it is asked: the party does not refer to its
marker, the marker names the party.

## Three ways to keep the guard's rights

- **Same**: one party marked `databaseRole` and `guardRole`; its rights are kept once and hold in
  the database and in the guard.
- **Derived**: a party marked `guardRole` alone is a member of a role of the database and may hold
  rights of its own besides.
- **Separate**: a party marked `guardRole` alone over a relational model of its own, which is
  neither the database nor the mapping.

`GuardView.of(party)` gives what a role of the guard may read by name, its own privileges and those
of every role it is a member of: the schemas it reads whole, the tables it reads whole and per table
read in part the columns. It reads `SELECT` only. PUBLIC counts only where the party is a member of
it.

## Rules

`PrivilegeModelValidator` gives its findings in the one record of the models (`Finding`, module
`privilege`). Every rule is an OCL invariant of its class in the Ecore, named by its code, with its sentence
and level beside it; a client that loads the metamodel evaluates them without the validator.

| Rule | Severity | Says |
| --- | --- | --- |
| P1 | error | a privilege is owned by its grantee, a party |
| P2 | error | a table privilege names its table, and the columns it is restricted to belong to it |
| P3 | error | a membership names its role, which is not the member itself |
| P4 | error | a procedure privilege names its procedure |
| P5 | error | the memberships form no cycle |
| P6 | error | the grantee is a database user or a database role, not both; the guard marker goes with either |
| P7 | warning | a membership names a database role, not a database user |
| P8 | error | a schema privilege names its schema |
| P9 | error | a party of the database is no member of a role of the guard alone |
| P10 | warning | a party of the guard alone holds, of the privileges on the database (table, schema, procedure, membership), only `SELECT`, without the right to pass it on |

`validate` gives the errors as lines; `check` gives every finding. `PrivilegeRules` holds the
selection words (`is:privilege`, `is:role`, `is:user`, `is:guard`) and the consequences of a copy:
a privilege that loses its target is removed.

## Helpers

`Privileges` makes the elements and hangs them on their containment:

```java
ResponsibleParty readers = Privileges.party(catalog, "readers", PrivilegeStereotypes.DATABASE_ROLE,
        PrivilegeStereotypes.GUARD_ROLE);
Privileges.selectSchema(readers, schema);
ResponsibleParty clerks = Privileges.party(catalog, "clerks", PrivilegeStereotypes.GUARD_ROLE);
Privileges.select(clerks, rent, monthly);   // the column monthly of rent; no column: the whole table
Privileges.member(clerks, readers);
```

A marker is the owner's: the one of its name the owner holds, made there where there is none.

## The Ecore

`model/privilege.ecore` is kept by hand; the code is generated from it. After a change build the module with
`mvn clean install` (the code generator merges into files that exist).
