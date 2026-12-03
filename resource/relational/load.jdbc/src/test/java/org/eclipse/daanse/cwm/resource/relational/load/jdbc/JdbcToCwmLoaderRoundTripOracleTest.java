/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.daanse.cwm.resource.relational.load.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.sql.Connection;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.Description;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.ModelElement;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Catalog;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.CheckConstraint;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Column;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.ForeignKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.PrimaryKey;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.SQLIndex;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.SQLSimpleType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Schema;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Table;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.UniqueConstraint;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.View;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.ConditionTimingType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.EventManipulationType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.NullableType;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.enumerations.ReferentialRuleType;
import org.eclipse.daanse.cwm.resource.relational.ddl.api.DdlGenerator;
import org.eclipse.daanse.cwm.resource.relational.ddl.api.DdlSettings;
import org.eclipse.daanse.cwm.resource.relational.ddl.internal.DdlGeneratorFactoryImpl;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Selection;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.RelationalRules;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.api.JdbcToCwmConfig;
import org.eclipse.daanse.cwm.resource.relational.load.jdbc.internal.CwmLoaderImpl;
import org.eclipse.daanse.cwm.model.cwm.foundation.businessinformation.util.Descriptions;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Catalogs;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ColumnSets;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.ForeignKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.PrimaryKeys;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Schemas;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Tables;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.Triggers;
import org.eclipse.daanse.cwm.model.cwm.resource.relational.util.UniqueConstraints;
import org.eclipse.daanse.jdbc.datasource.testkit.api.ActiveDatabase;
import org.eclipse.daanse.jdbc.datasource.testkit.oracle.OracleDatabaseProvider;
import org.eclipse.daanse.sql.dialect.api.Dialect;
import org.eclipse.daanse.sql.jdbc.api.DatabaseService;
import org.eclipse.daanse.sql.jdbc.api.meta.MetaInfo;
import org.eclipse.daanse.sql.jdbc.impl.DatabaseServiceImpl;
import org.eclipse.daanse.sql.dialect.db.oracle.metadata.OracleMetadataProvider;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;

/**
 * Oracle round-trip — same shape as the PG test. Also verifies that a
 * {@code BEFORE INSERT OR UPDATE} trigger is split into one CWM
 * {@link org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger} per
 * event: CWM 1.1 has a single-valued {@link EventManipulationType}, so the
 * loader emits suffixed triggers ({@code _INSERT}, {@code _UPDATE}) that share
 * the PL/SQL body in {@code actionStatement}.
 *
 * <p>
 * The comments of tables and columns come from the metadata provider, which
 * reads them from {@code ALL_TAB_COMMENTS} and {@code ALL_COL_COMMENTS}; the
 * connection need not ask the driver for {@code remarksReporting}.
 *
 * <p>
 * Image is ~3 GB and takes ~20–30 s on first run.
 */
@TestInstance(Lifecycle.PER_CLASS)
class JdbcToCwmLoaderRoundTripOracleTest {

    private static final DatabaseService DB_SERVICE = new DatabaseServiceImpl();

    private Connection connection;
    private Dialect dialect;

    @BeforeAll
    void setUp() throws Exception {
        ActiveDatabase dbInit = new OracleDatabaseProvider().activate();
        connection = dbInit.dataSource().getConnection();
        dialect = dbInit.dialect();
    }

    @AfterAll
    void tearDown() throws Exception {
        if (connection != null && !connection.isClosed())
            connection.close();
    }

    @Test
    void jdbc_to_cwm_round_trip_matches_original_fixture() throws Exception {
        // Oracle: schema == user. The container's user comes back as upper-case
        // in the metadata catalogs, so build the fixture under that name.
        // OracleDatabaseProvider creates the container with username "rt"; Oracle uppercases stored names.
        String schemaName = "RT";
        Schema fixture = RoundTripFixture.build(schemaName, RoundTripFixture.Options.oracle());

        // No CREATE SCHEMA — Oracle schemas are users, not CREATE SCHEMA targets.
        List<String> ddl = new DdlGeneratorFactoryImpl()
                .create(dialect, DdlSettings.defaults().withCreateSchema(false)).createSchema(fixture);
        RoundTripFixture.executeAll(connection, ddl);

        // Install a multi-event trigger out-of-band — the CWM serializer only
        // emits single-event triggers, but we want to test the loader side.
        // Also add table/column comments — the loader turns JDBC REMARKS into
        // CWM business-information Descriptions.
        try (Statement s = connection.createStatement()) {
            s.execute(
                    "CREATE OR REPLACE TRIGGER \"" + schemaName + "\".\"TRG_AUDIT\" " + "BEFORE INSERT OR UPDATE ON \""
                            + schemaName + "\".\"CUSTOMERS\" " + "FOR EACH ROW BEGIN NULL; END;");
            s.execute("COMMENT ON TABLE \"" + schemaName + "\".\"CUSTOMERS\" IS 'Customer master data'");
            s.execute("COMMENT ON COLUMN \"" + schemaName + "\".\"CUSTOMERS\".\"EMAIL\" IS 'Unique customer email'");
        }

        try {
            MetaInfo info = DB_SERVICE.createMetaInfo(connection, new OracleMetadataProvider());
            Catalog catalog = new CwmLoaderImpl().load(info,
                    JdbcToCwmConfig.defaults().withCatalogName("RT")
                            .withSelection(Selection.parse(RelationalRules.VOCABULARY, "schema:" + schemaName)));

            assertThat(catalog.getName()).isEqualTo("RT");
            List<Schema> schemas = Catalogs.schemas(catalog);
            assertThat(schemas).extracting(Schema::getName).contains(schemaName);
            Schema loaded = schemas.stream().filter(sc -> schemaName.equals(sc.getName())).findFirst().orElseThrow();

            List<Table> tables = Schemas.tables(loaded);
            assertThat(tables).extracting(Table::getName).contains("CUSTOMERS", "ORDERS");

            Table customers = tables.stream().filter(t -> t.getName().equals("CUSTOMERS")).findFirst().orElseThrow();
            Table orders = tables.stream().filter(t -> t.getName().equals("ORDERS")).findFirst().orElseThrow();

            List<Column> custCols = ColumnSets.columns(customers);
            assertThat(custCols).extracting(Column::getName).containsExactlyInAnyOrder("ID", "EMAIL", "NAME", "STATUS");
            Column custEmail = ColumnSets.findColumn(customers, "EMAIL").orElseThrow();
            assertThat(custEmail.getIsNullable()).isEqualTo(NullableType.COLUMN_NO_NULLS);
            assertThat(RoundTripFixture.jdbcType(custEmail)).isEqualTo(Types.VARCHAR);
            Column custId = ColumnSets.findColumn(customers, "ID").orElseThrow();
            assertThat(custId.getIsNullable()).isEqualTo(NullableType.COLUMN_NO_NULLS);
            // Oracle INTEGER is a synonym for NUMBER(38,0); accept any of the
            // numeric JDBC codes so the test survives across Oracle versions.
            assertThat(RoundTripFixture.jdbcType(custId)).isIn(Types.INTEGER, Types.NUMERIC, Types.DECIMAL);

            Column custStatus = ColumnSets.findColumn(customers, "STATUS").orElseThrow();
            assertThat(custStatus.getInitialValue()).isNotNull();
            assertThat(custStatus.getInitialValue().getBody()).contains("NEW");

            // JDBC REMARKS land as typed CWM Descriptions on the elements.
            assertThat(Descriptions.find(customers, Descriptions.JDBC_REMARKS)).get().extracting(Description::getBody).isEqualTo("Customer master data");
            assertThat(Descriptions.find(custEmail, Descriptions.JDBC_REMARKS)).get().extracting(Description::getBody).isEqualTo("Unique customer email");

            assertThat(PrimaryKeys.columns(Tables.findPrimaryKey(customers).orElseThrow())).extracting(Column::getName)
                    .containsExactly("ID");
            assertThat(PrimaryKeys.columns(Tables.findPrimaryKey(orders).orElseThrow())).extracting(Column::getName)
                    .containsExactly("ID");

            List<UniqueConstraint> custUcs = Tables.uniqueConstraints(customers).stream()
                    .filter(uc -> !(uc instanceof PrimaryKey)).toList();
            assertThat(custUcs).hasSize(1);
            UniqueConstraint custUc = custUcs.get(0);
            assertThat(custUc.getName()).isEqualTo("UC_CUSTOMERS_EMAIL");
            assertThat(UniqueConstraints.columns(custUc)).extracting(Column::getName).containsExactly("EMAIL");

            List<ForeignKey> ordFks = Tables.foreignKeys(orders);
            assertThat(ordFks).hasSize(1);
            ForeignKey ordFk = ordFks.get(0);
            assertThat(ordFk.getName()).isEqualTo("FK_ORDERS_CUSTOMERS");
            assertThat(ForeignKeys.columns(ordFk)).extracting(Column::getName).containsExactly("CUSTOMER_ID");
            Optional<Table> targetTable = ForeignKeys.targetTable(ordFk);
            assertThat(targetTable).isPresent();
            assertThat(targetTable.get().getName()).isEqualTo("CUSTOMERS");
            assertThat(ordFk.getDeleteRule()).isEqualTo(ReferentialRuleType.IMPORTED_KEY_CASCADE);

            SQLIndex idx = loaded.getOwnedElement().stream().filter(SQLIndex.class::isInstance)
                    .map(SQLIndex.class::cast).filter(i -> "IDX_CUSTOMERS_NAME".equals(i.getName())).findFirst()
                    .orElseThrow();
            assertThat(idx.getSpannedClass()).isEqualTo(customers);
            assertThat(idx.getIndexedFeature()).hasSize(1);
            assertThat(idx.getIndexedFeature().get(0).getFeature().getName()).isEqualTo("NAME");

            View view = Schemas.findView(loaded, "CUSTOMER_ORDERS").orElseThrow();
            assertThat(view.getQueryExpression()).isNotNull();
            assertThat(view.getQueryExpression().getBody()).isNotBlank();

            // BEFORE INSERT OR UPDATE → one CWM Trigger per event, suffixed.
            List<org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger> triggersForCustomers = customers
                    .getTrigger().stream().filter(t -> t.getName().toUpperCase().startsWith("TRG_AUDIT")).toList();
            assertThat(triggersForCustomers).as("multi-event Oracle trigger splits into one CWM Trigger per event")
                    .extracting(t -> t.getName()).containsExactlyInAnyOrder("TRG_AUDIT_INSERT", "TRG_AUDIT_UPDATE");
            org.eclipse.daanse.cwm.model.cwm.resource.relational.Trigger loadedTrg = triggersForCustomers.stream()
                    .filter(t -> "TRG_AUDIT_INSERT".equals(t.getName())).findFirst().orElseThrow();
            assertThat(loadedTrg.eContainer()).as("the schema owns the trigger").isSameAs(customers.getNamespace());
            assertThat(loadedTrg.getConditionTiming()).isEqualTo(ConditionTimingType.BEFORE);
            assertThat(loadedTrg.getEventManipulation()).isEqualTo(EventManipulationType.INSERT);
            assertThat(loadedTrg.getActionStatement()).isNotNull();
            assertThat(loadedTrg.getActionStatement().getBody()).contains("BEGIN").contains("END");
            assertThat(triggersForCustomers.stream().filter(t -> "TRG_AUDIT_UPDATE".equals(t.getName())).findFirst()
                    .orElseThrow().getEventManipulation()).isEqualTo(EventManipulationType.UPDATE);

            List<CheckConstraint> custChecks = customers.getOwnedElement().stream()
                    .filter(CheckConstraint.class::isInstance).map(CheckConstraint.class::cast).toList();
            assertThat(custChecks).extracting(CheckConstraint::getName).contains("CK_CUSTOMERS_ID_POS");
        } finally {
            RoundTripFixture.executeIgnoring(connection,
                    "DROP TRIGGER \"" + schemaName + "\".\"TRG_AUDIT\"",
                    "DROP VIEW \"CUSTOMER_ORDERS\"",
                    "DROP TABLE \"ORDERS\" CASCADE CONSTRAINTS",
                    "DROP TABLE \"CUSTOMERS\" CASCADE CONSTRAINTS");
        }
    }

    /**
     * The timestamps with time zone and the intervals, which have no JDBC type of their own in a
     * snapshot of Oracle's dictionary: each column gets a type of the catalog under the name the
     * dictionary gives it, precision included, with the JDBC code {@link Types#OTHER}; Oracle's DDL
     * writes the name as it is, and the table read back has the same types.
     */
    @Test
    void oraclesOwnTypesComeBackAsTheyAreWritten() throws Exception {
        List<String> columns = List.of("TSTZ", "TSLTZ", "IYM", "IDS");
        List<String> types = List.of("TIMESTAMP(6) WITH TIME ZONE", "TIMESTAMP(6) WITH LOCAL TIME ZONE",
                "INTERVAL YEAR(2) TO MONTH", "INTERVAL DAY(2) TO SECOND(6)");
        RoundTripFixture.executeAll(connection, List.of("""
                CREATE TABLE "RT"."MOMENTS" ("TSTZ" TIMESTAMP(6) WITH TIME ZONE,
                    "TSLTZ" TIMESTAMP(6) WITH LOCAL TIME ZONE, "IYM" INTERVAL YEAR(2) TO MONTH,
                    "IDS" INTERVAL DAY(2) TO SECOND(6))"""));
        try {
            Table moments = moments();
            assertThat(ColumnSets.columns(moments)).extracting(Column::getName).containsExactlyElementsOf(columns);
            assertThat(ColumnSets.columns(moments)).extracting(c -> ((SQLSimpleType) c.getType()).getName())
                    .containsExactlyElementsOf(types);
            assertThat(ColumnSets.columns(moments)).extracting(RoundTripFixture::jdbcType)
                    .containsOnly(Types.OTHER);

            List<String> ddl = new DdlGeneratorFactoryImpl()
                    .create(dialect, DdlSettings.defaults().withCreateSchema(false))
                    .createSchema((Schema) moments.getNamespace());
            String createTable = ddl.stream().filter(sql -> sql.contains("CREATE TABLE")).findFirst().orElseThrow();
            for (int i = 0; i < columns.size(); i++) {
                assertThat(createTable).contains("\"" + columns.get(i) + "\" " + types.get(i));
            }

            RoundTripFixture.executeAll(connection, List.of("DROP TABLE \"RT\".\"MOMENTS\""));
            RoundTripFixture.executeAll(connection, ddl);
            assertThat(ColumnSets.columns(moments())).extracting(c -> ((SQLSimpleType) c.getType()).getName())
                    .containsExactlyElementsOf(types);
        } finally {
            RoundTripFixture.executeIgnoring(connection, "DROP TABLE \"RT\".\"MOMENTS\"");
        }
    }

    /**
     * A compound trigger is one {@code Trigger} that names its events in the tagged value
     * {@link RelationalRules#COMPOUND_TAG}, also where it fires on several; XMI keeps the mark. Written
     * as DDL it is a compound trigger again, with its condition, and the catalog read back is the
     * catalog read.
     */
    @Test
    void aCompoundTriggerComesBackAsItWasRead() throws Exception {
        RoundTripFixture.executeAll(connection, List.of(
                "CREATE TABLE \"RT\".\"STOCK\" (\"ID\" NUMBER(10), \"QTY\" NUMBER(10))",
                """
                CREATE TRIGGER "RT"."TRG_STOCK" FOR INSERT OR UPDATE ON "RT"."STOCK" COMPOUND TRIGGER
                    BEFORE STATEMENT IS BEGIN NULL; END BEFORE STATEMENT;
                    AFTER EACH ROW IS BEGIN NULL; END AFTER EACH ROW;
                END TRG_STOCK;""",
                """
                CREATE TRIGGER "RT"."TRG_STOCK_QTY" FOR UPDATE ON "RT"."STOCK" WHEN (NEW.QTY > 0) COMPOUND TRIGGER
                    AFTER EACH ROW IS BEGIN NULL; END AFTER EACH ROW;
                END TRG_STOCK_QTY;"""));
        try {
            Catalog read = rt();
            Table stock = stock(read);
            assertThat(stock.getTrigger()).extracting(Trigger::getName).containsExactlyInAnyOrder("TRG_STOCK",
                    "TRG_STOCK_QTY");
            Trigger compound = trigger(stock, "TRG_STOCK");
            assertThat(Triggers.isCompound(compound)).isTrue();
            assertThat(Triggers.events(compound)).containsExactly(EventManipulationType.INSERT,
                    EventManipulationType.UPDATE);
            assertThat(compound.getActionStatement().getBody()).startsWith("COMPOUND TRIGGER")
                    .endsWith("END TRG_STOCK;");
            Trigger withCondition = trigger(stock, "TRG_STOCK_QTY");
            assertThat(Triggers.events(withCondition)).containsExactly(EventManipulationType.UPDATE);
            assertThat(withCondition.getActionCondition().getBody()).isEqualTo("NEW.QTY > 0");

            Resource out = new XMIResourceImpl(URI.createURI("mem:/rt.xmi"));
            out.getContents().add(EcoreUtil.copy(read));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            out.save(bytes, Map.of());
            Resource in = new XMIResourceImpl(URI.createURI("mem:/rt.xmi"));
            in.load(new ByteArrayInputStream(bytes.toByteArray()), Map.of());
            Trigger fromXmi = trigger(stock((Catalog) in.getContents().get(0)), "TRG_STOCK");
            assertThat(Triggers.isCompound(fromXmi)).as("XMI keeps the mark").isTrue();
            assertThat(Triggers.events(fromXmi)).containsExactly(EventManipulationType.INSERT,
                    EventManipulationType.UPDATE);

            DdlGenerator ddlGenerator = new DdlGeneratorFactoryImpl().create(dialect,
                    DdlSettings.defaults().withCreateSchema(false));
            List<String> ddl = new ArrayList<>();
            for (ModelElement element : List.of(stock, compound, withCondition)) {
                ddlGenerator.createElement(element).forEach(s -> ddl.add(s.sql()));
            }
            assertThat(ddl).filteredOn(s -> s.startsWith("CREATE TRIGGER")).containsExactly(
                    "CREATE TRIGGER \"TRG_STOCK\" FOR INSERT OR UPDATE ON \"RT\".\"STOCK\" "
                            + compound.getActionStatement().getBody(),
                    "CREATE TRIGGER \"TRG_STOCK_QTY\" FOR UPDATE ON \"RT\".\"STOCK\" WHEN (NEW.QTY > 0) "
                            + withCondition.getActionStatement().getBody());
            assertThat(ddl).as("no procedure keeps a compound body").noneMatch(s -> s.contains("PROCEDURE"));

            RoundTripFixture.executeAll(connection, List.of("DROP TABLE \"RT\".\"STOCK\""));
            RoundTripFixture.executeAll(connection, ddl);
            assertThat(EcoreUtil.equals(rt(), read)).as("the catalog read back").isTrue();
        } finally {
            RoundTripFixture.executeIgnoring(connection, "DROP TABLE \"RT\".\"STOCK\"");
        }
    }

    private Catalog rt() throws Exception {
        MetaInfo info = DB_SERVICE.createMetaInfo(connection, new OracleMetadataProvider());
        return new CwmLoaderImpl().load(info, JdbcToCwmConfig.defaults().withCatalogName("RT")
                .withSelection(Selection.parse(RelationalRules.VOCABULARY, "schema:RT")));
    }

    private static Table stock(Catalog catalog) {
        Schema schema = Catalogs.schemas(catalog).stream().filter(sc -> "RT".equals(sc.getName())).findFirst()
                .orElseThrow();
        return Schemas.tables(schema).stream().filter(t -> "STOCK".equals(t.getName())).findFirst().orElseThrow();
    }

    private static Trigger trigger(Table table, String name) {
        return table.getTrigger().stream().filter(t -> name.equals(t.getName())).findFirst().orElseThrow();
    }

    private Table moments() throws Exception {
        MetaInfo info = DB_SERVICE.createMetaInfo(connection, new OracleMetadataProvider());
        Catalog catalog = new CwmLoaderImpl().load(info, JdbcToCwmConfig.defaults().withCatalogName("RT")
                .withSelection(Selection.parse(RelationalRules.VOCABULARY, "table:RT.MOMENTS")));
        Schema schema = Catalogs.schemas(catalog).stream().filter(sc -> "RT".equals(sc.getName())).findFirst()
                .orElseThrow();
        return Schemas.tables(schema).stream().filter(t -> "MOMENTS".equals(t.getName())).findFirst().orElseThrow();
    }
}
