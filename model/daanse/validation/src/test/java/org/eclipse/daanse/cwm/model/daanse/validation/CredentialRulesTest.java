/*
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.daanse.cwm.model.daanse.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.CoreFactory;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Model;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.Package;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Models;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.Packages;
import org.eclipse.daanse.cwm.model.cwm.objectmodel.core.util.TaggedValues;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.junit.jupiter.api.Test;

/**
 * The model of a shop in Jena whose database is reached under the server id {@code shop-prod}. The values that look
 * like credentials are made up for the test and named so; none is real.
 */
class CredentialRulesTest {

    private static final String FAKE_SECRET = "not-a-real-secret-7f3a";

    private final Model root = Models.create("jena shop");
    private final Package database = Packages.create(root, "database");

    private List<String> rules(EObject model) {
        return CredentialRules.check(model).stream().map(Finding::rule).toList();
    }

    @Test
    void namesThatAreAndAreNotLikeACredential() {
        for (String name : List.of("password", "dbPassword", "DB_PASSWORD", "api_key", "APIKey", "apiKey", "PWD",
                "client-secret", "accessKey", "sslpassword", "SSLPassword", "authToken", "OAuth2Token", "privateKey",
                "passwordHash", "passwd", "secretKey", "credentials")) {
            assertThat(CredentialRules.namedLikeACredential(name)).as("named like a credential: %s", name).isTrue();
        }
        for (String name : List.of("serverId", "passThrough", "tokenizer", "secretary", "keyboard", "apiVersion",
                "privateNote", "user", "host", "keyColumn", "pass", "")) {
            assertThat(CredentialRules.namedLikeACredential(name)).as("not named like a credential: %s", name)
                    .isFalse();
        }
        assertThat(CredentialRules.namedLikeACredential(null)).as("no name").isFalse();
    }

    @Test
    void s1ATagNamedLikeACredentialIsRefused() {
        TaggedValues.set(database, "serverId", "shop-prod");
        TaggedValues.set(database, "passThrough", "true");
        assertThat(CredentialRules.check(root)).as("harmless tags").isEmpty();
        for (String tag : List.of("password", "dbPassword", "api_key", "PWD", "client-secret", "accessKey")) {
            TaggedValues.set(database, tag, FAKE_SECRET);
            assertThat(rules(root)).as("rules for the tag %s", tag).containsExactly("S1");
            database.getTaggedValue().removeIf(t -> tag.equals(t.getTag()));
        }
    }

    @Test
    void s1TheFindingNamesTheElementAndTheTagNeverTheValue() {
        TaggedValues.set(database, "password", FAKE_SECRET);
        List<Finding> findings = CredentialRules.check(root);
        assertThat(findings).as("findings").hasSize(1);
        Finding finding = findings.get(0);
        assertThat(finding.id()).as("id").isEqualTo("credentials/S1");
        assertThat(finding.severity()).as("severity").isEqualTo(Finding.Severity.ERROR);
        assertThat(finding.element()).as("element").isSameAs(database);
        assertThat(finding.message()).as("message").contains("jena shop.database").contains("password")
                .doesNotContain(FAKE_SECRET);
    }

    @Test
    void s2ASetAttributeNamedLikeACredentialIsRefused() {
        EClass login = dynamicClass("Login", "password", false);
        EObject entry = EcoreUtil.create(login);
        assertThat(CredentialRules.check(entry)).as("the attribute unset").isEmpty();
        entry.eSet(login.getEStructuralFeature("password"), FAKE_SECRET);
        List<Finding> findings = CredentialRules.check(entry);
        assertThat(findings).extracting(Finding::rule).as("rules").containsExactly("S2");
        assertThat(findings.get(0).message()).as("message").contains("password").doesNotContain(FAKE_SECRET);
    }

    @Test
    void s3AUrlWithASecretIsRefusedAndOneWithAStandInIsNot() {
        EClass service = dynamicClass("Service", "endpoint", true);
        EObject shop = EcoreUtil.create(service);
        @SuppressWarnings("unchecked")
        List<String> endpoints = (List<String>) shop.eGet(service.getEStructuralFeature("endpoint"));
        endpoints.addAll(List.of("jdbc:duckdb:${shop.duckdb}", "jdbc:postgresql://${shop.host}:5432/shop",
                "jdbc:postgresql://db1.jena.test/shop?user=olap_reader&ssl=true", "jdbc:oracle:thin:@//db1:1521/shop",
                "jdbc:oracle:thin:@db1:1521:shop", "jdbc:sqlserver://db1;databaseName=shop;encrypt=true"));
        assertThat(CredentialRules.check(shop)).as("URLs without a secret").isEmpty();
        for (String url : List.of("jdbc:postgresql://reader:" + FAKE_SECRET + "@db1/shop",
                "jdbc:postgresql://reader@db1/shop",
                "jdbc:postgresql://db1/shop?user=a&password=" + FAKE_SECRET,
                "jdbc:sqlserver://db1;password=" + FAKE_SECRET,
                "jdbc:oracle:thin:reader/" + FAKE_SECRET + "@db1:1521:x",
                "https://reader:" + FAKE_SECRET + "@api.jena.test/v1",
                "jdbc:postgresql://db1/shop?sslpassword=" + FAKE_SECRET,
                "jdbc:postgresql://db1/shop?password=${shop.password}")) {
            endpoints.add(url);
            List<Finding> findings = CredentialRules.check(shop);
            assertThat(findings).extracting(Finding::rule).as("rules for %s", url)
                    .containsExactly("S3");
            assertThat(findings.get(0).message()).as("message for %s", url).doesNotContain(url)
                    .doesNotContain(FAKE_SECRET).contains("endpoint");
            endpoints.remove(url);
        }
    }

    @Test
    void s3AUrlInATaggedValueOrInProseIsReadToo() {
        TaggedValues.set(database, "note", "the old address was https://reader:" + FAKE_SECRET + "@db0.jena.test/");
        List<Finding> findings = CredentialRules.check(root);
        assertThat(findings).extracting(Finding::rule).as("rules").containsExactly("S3");
        assertThat(findings.get(0).element()).as("element").isSameAs(database);
        assertThat(findings.get(0).message()).as("message").contains("tagged value note").doesNotContain(FAKE_SECRET);
        TaggedValues.set(database, "note", "the password is kept by the operator, see the wiki");
        assertThat(CredentialRules.check(root)).as("prose without a URL").isEmpty();
    }

    @Test
    void validateGivesTheRuleAndTheMessage() {
        TaggedValues.set(database, "secret", FAKE_SECRET);
        assertThat(CredentialRules.validate(root)).as("lines").singleElement()
                .satisfies(line -> assertThat(line).startsWith("S1 ").doesNotContain(FAKE_SECRET));
        Package other = CoreFactory.eINSTANCE.createPackage();
        other.setName("other");
        assertThat(CredentialRules.validate(other)).as("an empty package").isEmpty();
    }

    /** A class of a dynamic package with one text attribute, as a metamodel that does not exist yet would have. */
    private static EClass dynamicClass(String name, String attributeName, boolean many) {
        EPackage dynamic = EcoreFactory.eINSTANCE.createEPackage();
        dynamic.setName("later");
        dynamic.setNsURI("https://www.daanse.org/test/later/" + name);
        dynamic.setNsPrefix("later");
        EClass type = EcoreFactory.eINSTANCE.createEClass();
        type.setName(name);
        EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
        attribute.setName(attributeName);
        attribute.setEType(EcorePackage.Literals.ESTRING);
        attribute.setUpperBound(many ? -1 : 1);
        type.getEStructuralFeatures().add(attribute);
        dynamic.getEClassifiers().add(type);
        return type;
    }

    /** Each rule of the validator is stated once, of its module, an error or a warning: never both under one code. */
    @Test
    void everyRuleIsStatedOnceWithOneSeverity() {
        assertThat(CredentialRules.RULES).as("the rules").extracting(Rule::code).doesNotHaveDuplicates()
                .containsExactly("S1", "S2", "S3");
        assertThat(CredentialRules.RULES).as("the rules").allSatisfy(rule -> assertThat(rule.module())
                .isEqualTo(CredentialRules.MODULE));
        assertThat(CredentialRules.RULES.stream().filter(rule -> rule.severity() == Finding.Severity.WARNING)
                .map(Rule::code)).as("the warnings").isEmpty();
    }
}
