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
package org.apache.fineract.portfolio.loanaccount.payroll;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fineract.infrastructure.businessdate.domain.BusinessDateType;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.service.ThreadLocalContextUtil;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.organisation.office.domain.Office;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollDueInstallmentData;
import org.apache.fineract.portfolio.loanaccount.payroll.service.PayrollBatchRepaymentReadPlatformServiceImpl;
import org.apache.fineract.useradministration.domain.AppUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class PayrollBatchRepaymentReadPlatformServiceTest {

    private PlatformSecurityContext context;
    private JdbcTemplate jdbcTemplate;
    private PayrollBatchRepaymentReadPlatformServiceImpl readService;

    @BeforeEach
    void setUp() {
        ThreadLocalContextUtil.setBusinessDates(new HashMap<>(Map.of(BusinessDateType.BUSINESS_DATE, LocalDate.of(2026, 4, 15))));
        context = mock(PlatformSecurityContext.class);
        jdbcTemplate = mock(JdbcTemplate.class);
        readService = new PayrollBatchRepaymentReadPlatformServiceImpl(context, jdbcTemplate);

        final AppUser user = mock(AppUser.class);
        final Office office = mock(Office.class);
        when(office.getHierarchy()).thenReturn(".1.");
        when(user.getOffice()).thenReturn(office);
        when(context.authenticatedUser()).thenReturn(user);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        ThreadLocalContextUtil.reset();
    }

    @Test
    void shouldApplyBothFromDateAndToDateWhenBothProvided() {
        final LocalDate from = LocalDate.of(2026, 4, 1);
        final LocalDate to = LocalDate.of(2026, 4, 30);

        readService.retrieveDueInstallments(null, null, null, null, from, to);

        final ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());

        final String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("AND lrs.duedate >= ?"));
        assertTrue(sql.contains("AND lrs.duedate <= ?"));
        assertEquals(3, argsCaptor.getValue().length);
        assertEquals(".1.%", argsCaptor.getValue()[0]);
        assertEquals(Date.valueOf(from), argsCaptor.getValue()[1]);
        assertEquals(Date.valueOf(to), argsCaptor.getValue()[2]);
    }

    @Test
    void shouldApplyOnlyToDateWhenFromDateIsNull() {
        final LocalDate to = LocalDate.of(2026, 4, 30);

        readService.retrieveDueInstallments(null, null, null, null, null, to);

        final ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());

        final String sql = sqlCaptor.getValue();
        assertFalse(sql.contains("AND lrs.duedate >= ?"));
        assertTrue(sql.contains("AND lrs.duedate <= ?"));
        assertEquals(2, argsCaptor.getValue().length);
        assertEquals(Date.valueOf(to), argsCaptor.getValue()[1]);
    }

    @Test
    void shouldApplyOnlyFromDateWhenToDateIsNull() {
        final LocalDate from = LocalDate.of(2026, 4, 1);

        readService.retrieveDueInstallments(null, null, null, null, from, null);

        final ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());

        final String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("AND lrs.duedate >= ?"));
        assertFalse(sql.contains("AND lrs.duedate <= ?"));
        assertEquals(2, argsCaptor.getValue().length);
        assertEquals(Date.valueOf(from), argsCaptor.getValue()[1]);
    }

    @Test
    void shouldOmitDateBoundsWhenBothDatesAreNull() {
        readService.retrieveDueInstallments(null, null, null, null, null, null);

        final ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());

        final String sql = sqlCaptor.getValue();
        assertFalse(sql.contains("AND lrs.duedate >= ?"));
        assertFalse(sql.contains("AND lrs.duedate <= ?"));
        assertEquals(1, argsCaptor.getValue().length);
    }

    @Test
    void shouldRejectWhenFromDateIsAfterToDate() {
        final LocalDate from = LocalDate.of(2026, 5, 1);
        final LocalDate to = LocalDate.of(2026, 4, 30);

        assertThrows(PlatformApiDataValidationException.class, () -> readService.retrieveDueInstallments(null, null, null, null, from, to));
        verify(jdbcTemplate, never()).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    @Test
    void shouldFilterUnclassifiedClientTypeWhenClientTypeIdIsMinusTen() {
        readService.retrieveDueInstallments(2L, -10L, 5L, "OWN", null, null);

        final ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());

        final String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("AND o.id = ?"));
        assertTrue(sql.contains("AND c.client_type_cv_id IS NULL"));
        assertFalse(sql.contains("AND c.client_type_cv_id = ?"));
        assertTrue(sql.contains("AND l.product_id = ?"));
        assertTrue(sql.contains("AND l.is_rediscounted = FALSE"));
        assertEquals(3, argsCaptor.getValue().length);
        assertEquals(".1.%", argsCaptor.getValue()[0]);
        assertEquals(2L, argsCaptor.getValue()[1]);
        assertEquals(5L, argsCaptor.getValue()[2]);
    }

    @Test
    void shouldFilterRediscountedPortfolioType() {
        readService.retrieveDueInstallments(null, 15L, null, "REDISCOUNTED", null, null);

        final ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        final ArgumentCaptor<Object[]> argsCaptor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), argsCaptor.capture());

        final String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("AND c.client_type_cv_id = ?"));
        assertTrue(sql.contains("AND l.is_rediscounted = TRUE"));
        assertEquals(2, argsCaptor.getValue().length);
        assertEquals(15L, argsCaptor.getValue()[1]);
    }

    @Test
    void shouldRejectInvalidPortfolioType() {
        assertThrows(PlatformApiDataValidationException.class,
                () -> readService.retrieveDueInstallments(null, null, null, "INVALID", null, null));
        verify(jdbcTemplate, never()).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMapRowAndComputeOverdueAndTotalOutstanding() throws Exception {
        readService.retrieveDueInstallments(null, null, null, null, null, null);

        final ArgumentCaptor<RowMapper<PayrollDueInstallmentData>> mapperCaptor = ArgumentCaptor.forClass(RowMapper.class);
        verify(jdbcTemplate).query(anyString(), mapperCaptor.capture(), any(Object[].class));

        final ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("installment_id")).thenReturn(50L);
        when(rs.getLong("loan_id")).thenReturn(10L);
        when(rs.getString("loan_account_no")).thenReturn("LN-000010");
        when(rs.getLong("client_id")).thenReturn(7L);
        when(rs.getString("client_name")).thenReturn("Maria Perez");
        when(rs.getString("client_external_id")).thenReturn("EMP-007");
        when(rs.getObject("client_type_id")).thenReturn(3L);
        when(rs.getLong("client_type_id")).thenReturn(3L);
        when(rs.getString("client_type_name")).thenReturn("Empleado");
        when(rs.getLong("office_id")).thenReturn(1L);
        when(rs.getString("office_name")).thenReturn("Principal");
        when(rs.getLong("product_id")).thenReturn(2L);
        when(rs.getString("product_name")).thenReturn("Prestamo Personal");
        when(rs.getBoolean("is_rediscounted")).thenReturn(false);
        when(rs.getString("currency_code")).thenReturn("HNL");
        when(rs.getInt("installment_number")).thenReturn(4);
        when(rs.getDate("due_date")).thenReturn(Date.valueOf(LocalDate.of(2026, 4, 10)));
        when(rs.getBigDecimal("principal_outstanding")).thenReturn(new BigDecimal("300.11"));
        when(rs.getBigDecimal("interest_outstanding")).thenReturn(new BigDecimal("45.22"));
        when(rs.getBigDecimal("fees_outstanding")).thenReturn(new BigDecimal("10.00"));
        when(rs.getBigDecimal("penalty_outstanding")).thenReturn(new BigDecimal("5.34"));

        final PayrollDueInstallmentData mapped = mapperCaptor.getValue().mapRow(rs, 0);

        assertEquals(50L, mapped.getInstallmentId());
        assertEquals("LN-000010", mapped.getLoanAccountNo());
        assertEquals(new BigDecimal("360.67"), mapped.getTotalOutstanding());
        assertTrue(mapped.isOverdue());
    }
}
