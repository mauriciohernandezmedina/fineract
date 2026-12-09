/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.infrastructure.dataqueries.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

class MonthlyPayrollRediscountReportSqlTest {

    private static final String CHANGELOG_PATH = "db/custom-changelog/0004_fac_fundevi_monthly_payroll_rediscount_report.xml";
    private static final String TOTALS_CHANGELOG_PATH = "db/custom-changelog/0005_fac_fundevi_monthly_payroll_rediscount_report_totals.xml";
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{(\\w+)}");
    private static final Pattern DOLLAR_BLOCK_PATTERN = Pattern.compile("\\$\\$(.*?)\\$\\$", Pattern.DOTALL);

    @Test
    void totalsChangelogShouldBeValidXmlAndIncludeSummaryRow() throws Exception {
        final String rawXml;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(TOTALS_CHANGELOG_PATH)) {
            assertNotNull(is, "Totals changelog resource must exist on classpath: " + TOTALS_CHANGELOG_PATH);
            rawXml = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        final Document doc;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(TOTALS_CHANGELOG_PATH)) {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            doc = factory.newDocumentBuilder().parse(is);
        }
        final NodeList sqlNodes = doc.getElementsByTagNameNS("*", "sql");
        assertEquals(1, sqlNodes.getLength(), "Expected exactly one <sql> node in changeset 0005");

        final String sqlScript = sqlNodes.item(0).getTextContent();
        assertFalse(sqlScript.contains("`"), "PostgreSQL report SQL must not contain MySQL backticks");
        assertFalse(sqlScript.toUpperCase().contains("IFNULL("), "PostgreSQL report SQL must use COALESCE instead of IFNULL");

        final Matcher blockMatcher = DOLLAR_BLOCK_PATTERN.matcher(sqlScript);
        assertTrue(blockMatcher.find(), "Expected dollar-quoted report_sql block in 0005");
        final String reportSql = blockMatcher.group(1).trim();
        assertFalse(reportSql.endsWith(";"), "Embedded stretchy SQL block must not end with semicolon");
        assertTrue(reportSql.contains("TOTAL GENERAL"), "Summary row label TOTAL GENERAL must be present");
        assertTrue(reportSql.contains("HAVING COUNT(*) > 0"), "Summary row must be suppressed when result set is empty");

        final Set<String> placeholders = new HashSet<>();
        final Matcher phMatcher = PLACEHOLDER_PATTERN.matcher(reportSql);
        while (phMatcher.find()) {
            placeholders.add(phMatcher.group(1));
        }

        final Set<String> expectedPlaceholders = Set.of("currentUserHierarchy", "officeId", "startDate", "endDate", "clientTypeId",
                "portfolioType");
        assertEquals(expectedPlaceholders, placeholders, "Totals report SQL placeholders must match declared parameters");
        assertTrue(rawXml.contains("splitStatements=\"false\""), "Changeset 0005 SQL should disable statement splitting");
    }

    @Test
    void changelogShouldBeValidXmlAndContainCompatiblePostgresSql() throws Exception {
        final String rawXml;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(CHANGELOG_PATH)) {
            assertNotNull(is, "Changelog resource must exist on classpath: " + CHANGELOG_PATH);
            rawXml = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        final Document doc;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(CHANGELOG_PATH)) {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            doc = factory.newDocumentBuilder().parse(is);
        }
        final NodeList sqlNodes = doc.getElementsByTagNameNS("*", "sql");
        assertEquals(1, sqlNodes.getLength(), "Expected exactly one <sql> node in changeset 0004");

        final String sqlScript = sqlNodes.item(0).getTextContent();
        assertTrue(sqlScript.contains("Monthly Payroll and Rediscount Billing"), "Report name must be registered");
        assertTrue(sqlScript.contains("READ_Monthly Payroll and Rediscount Billing"), "READ permission must be registered");
        assertFalse(sqlScript.contains("`"), "PostgreSQL report SQL must not contain MySQL backticks");
        assertFalse(sqlScript.toUpperCase().contains("IFNULL("), "PostgreSQL report SQL must use COALESCE instead of IFNULL");

        final Matcher blockMatcher = DOLLAR_BLOCK_PATTERN.matcher(sqlScript);
        String reportSql = null;
        int blocks = 0;
        while (blockMatcher.find()) {
            blocks++;
            final String block = blockMatcher.group(1).trim();
            assertFalse(block.endsWith(";"), "Embedded stretchy SQL block must not end with semicolon");
            if (block.startsWith("WITH base_rows AS")) {
                reportSql = block;
            }
        }
        assertEquals(3, blocks, "Expected 3 dollar-quoted SQL blocks (2 parameters + 1 report)");
        assertNotNull(reportSql, "Main report SQL block must be present");

        final Set<String> placeholders = new HashSet<>();
        final Matcher phMatcher = PLACEHOLDER_PATTERN.matcher(reportSql);
        while (phMatcher.find()) {
            placeholders.add(phMatcher.group(1));
        }

        final Set<String> expectedPlaceholders = Set.of("currentUserHierarchy", "officeId", "startDate", "endDate", "clientTypeId",
                "portfolioType");
        assertEquals(expectedPlaceholders, placeholders, "Report SQL placeholders must match declared parameters and server variables");
        assertTrue(rawXml.contains("splitStatements=\"false\""), "Changeset SQL should disable statement splitting for dollar-quoted SQL");
    }
}
