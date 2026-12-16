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
package org.apache.fineract.portfolio.loanaccount.payroll.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.service.DateUtils;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollDueInstallmentData;
import org.apache.fineract.useradministration.domain.AppUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PayrollBatchRepaymentReadPlatformServiceImpl implements PayrollBatchRepaymentReadPlatformService {

    public static final long UNCLASSIFIED_CLIENT_TYPE_ID = -10L;

    private static final String RESOURCE_NAME = "LOAN";
    private static final String VALIDATION_RESOURCE = "payroll.batch.repayment";
    private static final String PORTFOLIO_ALL = "ALL";
    private static final String PORTFOLIO_OWN = "OWN";
    private static final String PORTFOLIO_REDISCOUNTED = "REDISCOUNTED";

    private final PlatformSecurityContext context;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public List<PayrollDueInstallmentData> retrieveDueInstallments(final Long officeId, final Long clientTypeId, final Long productId,
            final String portfolioType, final LocalDate fromDate, final LocalDate toDate) {
        final AppUser currentUser = context.authenticatedUser();
        currentUser.validateHasReadPermission(RESOURCE_NAME);

        validateFilters(portfolioType, fromDate, toDate);

        final String hierarchySearchString = currentUser.getOffice().getHierarchy() + "%";
        final String normalizedPortfolio = StringUtils.isNotBlank(portfolioType) ? portfolioType.trim().toUpperCase(Locale.ROOT)
                : PORTFOLIO_ALL;

        final StringBuilder sql = new StringBuilder(
                """
                        SELECT sub.installment_id,
                               sub.loan_id,
                               sub.loan_account_no,
                               sub.client_id,
                               sub.client_name,
                               sub.client_external_id,
                               sub.client_type_id,
                               sub.client_type_name,
                               sub.office_id,
                               sub.office_name,
                               sub.product_id,
                               sub.product_name,
                               sub.is_rediscounted,
                               sub.currency_code,
                               sub.installment_number,
                               sub.due_date,
                               sub.principal_outstanding,
                               sub.interest_outstanding,
                               sub.fees_outstanding,
                               sub.penalty_outstanding
                        FROM (
                            SELECT lrs.id AS installment_id,
                                   l.id AS loan_id,
                                   l.account_no AS loan_account_no,
                                   c.id AS client_id,
                                   c.display_name AS client_name,
                                   c.external_id AS client_external_id,
                                   c.client_type_cv_id AS client_type_id,
                                   cv.code_value AS client_type_name,
                                   o.id AS office_id,
                                   o.name AS office_name,
                                   lp.id AS product_id,
                                   lp.name AS product_name,
                                   l.is_rediscounted AS is_rediscounted,
                                   l.currency_code AS currency_code,
                                   lrs.installment AS installment_number,
                                   lrs.duedate AS due_date,
                                   ROUND(GREATEST(COALESCE(lrs.principal_amount, 0) - COALESCE(lrs.principal_completed_derived, 0)
                                       - COALESCE(lrs.principal_writtenoff_derived, 0), 0), 2) AS principal_outstanding,
                                   ROUND(GREATEST(COALESCE(lrs.interest_amount, 0) - COALESCE(lrs.interest_completed_derived, 0)
                                       - COALESCE(lrs.interest_waived_derived, 0) - COALESCE(lrs.interest_writtenoff_derived, 0), 0), 2) AS interest_outstanding,
                                   ROUND(GREATEST(COALESCE(lrs.fee_charges_amount, 0) - COALESCE(lrs.fee_charges_completed_derived, 0)
                                       - COALESCE(lrs.fee_charges_waived_derived, 0) - COALESCE(lrs.fee_charges_writtenoff_derived, 0), 0), 2) AS fees_outstanding,
                                   ROUND(GREATEST(COALESCE(lrs.penalty_charges_amount, 0) - COALESCE(lrs.penalty_charges_completed_derived, 0)
                                       - COALESCE(lrs.penalty_charges_waived_derived, 0) - COALESCE(lrs.penalty_charges_writtenoff_derived, 0), 0), 2) AS penalty_outstanding
                            FROM m_loan_repayment_schedule lrs
                            JOIN m_loan l ON l.id = lrs.loan_id
                            JOIN m_client c ON c.id = l.client_id
                            JOIN m_office o ON o.id = c.office_id
                            JOIN m_product_loan lp ON lp.id = l.product_id
                            LEFT JOIN m_code_value cv ON cv.id = c.client_type_cv_id
                            WHERE l.loan_status_id = 300
                              AND lrs.completed_derived = FALSE
                              AND o.hierarchy LIKE ?
                        """);

        final List<Object> params = new ArrayList<>();
        params.add(hierarchySearchString);

        if (officeId != null) {
            sql.append(" AND o.id = ?");
            params.add(officeId);
        }
        if (clientTypeId != null) {
            if (clientTypeId == UNCLASSIFIED_CLIENT_TYPE_ID) {
                sql.append(" AND c.client_type_cv_id IS NULL");
            } else {
                sql.append(" AND c.client_type_cv_id = ?");
                params.add(clientTypeId);
            }
        }
        if (productId != null) {
            sql.append(" AND l.product_id = ?");
            params.add(productId);
        }
        if (PORTFOLIO_OWN.equals(normalizedPortfolio)) {
            sql.append(" AND l.is_rediscounted = FALSE");
        } else if (PORTFOLIO_REDISCOUNTED.equals(normalizedPortfolio)) {
            sql.append(" AND l.is_rediscounted = TRUE");
        }
        if (fromDate != null) {
            sql.append(" AND lrs.duedate >= ?");
            params.add(Date.valueOf(fromDate));
        }
        if (toDate != null) {
            sql.append(" AND lrs.duedate <= ?");
            params.add(Date.valueOf(toDate));
        }

        sql.append("""
                ) sub
                WHERE (sub.principal_outstanding + sub.interest_outstanding + sub.fees_outstanding + sub.penalty_outstanding) > 0
                ORDER BY sub.client_name ASC, sub.loan_account_no ASC, sub.due_date ASC, sub.installment_number ASC
                """);

        final LocalDate businessDate = DateUtils.getBusinessLocalDate() != null ? DateUtils.getBusinessLocalDate() : LocalDate.now();

        return jdbcTemplate.query(sql.toString(), (rs, rowNum) -> {
            final LocalDate dueDate = rs.getDate("due_date").toLocalDate();
            final BigDecimal principalOutstanding = scaleTwo(rs.getBigDecimal("principal_outstanding"));
            final BigDecimal interestOutstanding = scaleTwo(rs.getBigDecimal("interest_outstanding"));
            final BigDecimal feesOutstanding = scaleTwo(rs.getBigDecimal("fees_outstanding"));
            final BigDecimal penaltyOutstanding = scaleTwo(rs.getBigDecimal("penalty_outstanding"));
            final BigDecimal totalOutstanding = principalOutstanding.add(interestOutstanding).add(feesOutstanding).add(penaltyOutstanding)
                    .setScale(2, RoundingMode.HALF_UP);
            final Long clientTypeIdObj = rs.getObject("client_type_id") != null ? rs.getLong("client_type_id") : null;
            return new PayrollDueInstallmentData(rs.getLong("installment_id"), rs.getLong("loan_id"), rs.getString("loan_account_no"),
                    rs.getLong("client_id"), rs.getString("client_name"), rs.getString("client_external_id"), clientTypeIdObj,
                    rs.getString("client_type_name"), rs.getLong("office_id"), rs.getString("office_name"), rs.getLong("product_id"),
                    rs.getString("product_name"), rs.getBoolean("is_rediscounted"), rs.getString("currency_code"),
                    rs.getInt("installment_number"), dueDate, principalOutstanding, interestOutstanding, feesOutstanding,
                    penaltyOutstanding, totalOutstanding, dueDate.isBefore(businessDate));
        }, params.toArray());
    }

    private void validateFilters(final String portfolioType, final LocalDate fromDate, final LocalDate toDate) {
        final List<ApiParameterError> errors = new ArrayList<>();
        final DataValidatorBuilder validator = new DataValidatorBuilder(errors).resource(VALIDATION_RESOURCE);

        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            validator.reset().parameter("fromDate").value(fromDate).failWithCode("must.not.be.after.toDate",
                    "fromDate cannot be after toDate");
        }

        if (StringUtils.isNotBlank(portfolioType)) {
            final String normalized = portfolioType.trim().toUpperCase(Locale.ROOT);
            if (!PORTFOLIO_ALL.equals(normalized) && !PORTFOLIO_OWN.equals(normalized) && !PORTFOLIO_REDISCOUNTED.equals(normalized)) {
                validator.reset().parameter("portfolioType").value(portfolioType).failWithCode("invalid.value",
                        "portfolioType must be one of ALL, OWN, REDISCOUNTED");
            }
        }

        if (!errors.isEmpty()) {
            throw new PlatformApiDataValidationException(errors);
        }
    }

    private BigDecimal scaleTwo(final BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return value.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
