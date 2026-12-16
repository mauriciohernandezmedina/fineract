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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.AbstractPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.AbstractPlatformResourceNotFoundException;
import org.apache.fineract.infrastructure.core.exception.GeneralPlatformDomainRuleException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.loanaccount.domain.Loan;
import org.apache.fineract.portfolio.loanaccount.domain.LoanRepositoryWrapper;
import org.apache.fineract.portfolio.loanaccount.domain.LoanTransactionType;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollBatchRepaymentItemResultData;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollBatchRepaymentResultData;
import org.apache.fineract.portfolio.loanaccount.payroll.validator.PayrollBatchRepaymentValidator;
import org.apache.fineract.portfolio.loanaccount.payroll.validator.PayrollBatchRepaymentValidator.ValidatedPayrollBatchItem;
import org.apache.fineract.portfolio.loanaccount.payroll.validator.PayrollBatchRepaymentValidator.ValidatedPayrollBatchRequest;
import org.apache.fineract.portfolio.loanaccount.service.LoanWritePlatformService;
import org.apache.fineract.useradministration.domain.AppUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PayrollBatchRepaymentWritePlatformServiceImpl implements PayrollBatchRepaymentWritePlatformService {

    private static final String PERM_REPAYMENT_LOAN = "REPAYMENT_LOAN";

    private final PlatformSecurityContext context;
    private final PayrollBatchRepaymentValidator validator;
    private final LoanRepositoryWrapper loanRepositoryWrapper;
    private final LoanWritePlatformService loanWritePlatformService;
    private final FromJsonHelper fromApiJsonHelper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PayrollBatchRepaymentResultData batchRepay(final JsonCommand command) {
        final AppUser currentUser = context.authenticatedUser();
        currentUser.validateHasPermissionTo(PERM_REPAYMENT_LOAN);

        final ValidatedPayrollBatchRequest request = validator.validateAndParse(command.json());
        final String userOfficeHierarchy = currentUser.getOffice() != null ? currentUser.getOffice().getHierarchy() : null;

        final Map<Long, BigDecimal> groupedAmountsByLoan = new LinkedHashMap<>();
        for (final ValidatedPayrollBatchItem item : request.items()) {
            groupedAmountsByLoan.merge(item.loanId(), item.amount().setScale(2, RoundingMode.UNNECESSARY), BigDecimal::add);
        }

        final List<PayrollBatchRepaymentItemResultData> transactions = new ArrayList<>(groupedAmountsByLoan.size());
        BigDecimal totalAmount = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);

        for (final Map.Entry<Long, BigDecimal> entry : groupedAmountsByLoan.entrySet()) {
            final Long loanId = entry.getKey();
            final BigDecimal groupedAmount = entry.getValue().setScale(2, RoundingMode.UNNECESSARY);

            final Loan loan = loanRepositoryWrapper.findOneWithNotFoundDetection(loanId);
            final String loanAccountNo = loan.getAccountNumber();
            final String clientName = resolveClientName(loan);

            final String loanOfficeHierarchy = loan.getOffice() != null ? loan.getOffice().getHierarchy() : null;
            if (StringUtils.isBlank(userOfficeHierarchy) || StringUtils.isBlank(loanOfficeHierarchy)
                    || !loanOfficeHierarchy.startsWith(userOfficeHierarchy)) {
                throw new GeneralPlatformDomainRuleException("error.msg.payroll.batch.repayment.office.access.denied",
                        "Loan " + loanAccountNo + " (" + clientName + ") belongs to an office outside the authenticated user's hierarchy",
                        loanId, loanAccountNo, clientName);
            }

            final JsonCommand childCommand = buildChildRepaymentCommand(loan, request, groupedAmount);
            try {
                final CommandProcessingResult result = loanWritePlatformService.makeLoanRepayment(LoanTransactionType.REPAYMENT, loanId,
                        childCommand, false);
                final Long transactionId = result != null ? result.getResourceId() : null;
                transactions.add(new PayrollBatchRepaymentItemResultData(loanId, loanAccountNo, clientName, transactionId, groupedAmount));
                totalAmount = totalAmount.add(groupedAmount);
            } catch (final RuntimeException ex) {
                final String detail = extractErrorMessage(ex);
                throw new GeneralPlatformDomainRuleException("error.msg.payroll.batch.repayment.failed",
                        "Batch repayment failed for loan " + loanAccountNo + " (" + clientName + "): " + detail, loanId, loanAccountNo,
                        clientName, detail);
            }
        }

        return new PayrollBatchRepaymentResultData(request.transactionDate(), request.paymentTypeId(), request.receiptNumber(),
                request.items().size(), transactions.size(), totalAmount, List.copyOf(transactions));
    }

    private JsonCommand buildChildRepaymentCommand(final Loan loan, final ValidatedPayrollBatchRequest request,
            final BigDecimal groupedAmount) {
        final JsonObject payload = new JsonObject();
        payload.addProperty("transactionDate", request.transactionDate().toString());
        payload.addProperty("transactionAmount", groupedAmount.toPlainString());
        payload.addProperty("paymentTypeId", request.paymentTypeId());
        if (StringUtils.isNotBlank(request.receiptNumber())) {
            payload.addProperty("receiptNumber", request.receiptNumber());
        }
        if (StringUtils.isNotBlank(request.note())) {
            payload.addProperty("note", request.note());
        }
        payload.addProperty("dateFormat", "yyyy-MM-dd");
        payload.addProperty("locale", "en");

        final String childJson = payload.toString();
        final JsonElement childParsed = fromApiJsonHelper.parse(childJson);
        return JsonCommand.from(childJson, childParsed, fromApiJsonHelper, "LOAN", loan.getId(), null,
                loan.getGroup() != null ? loan.getGroup().getId() : null, loan.getClient() != null ? loan.getClient().getId() : null,
                loan.getId(), null, null, null, loan.loanProduct() != null ? loan.loanProduct().getId() : null, null, null, null,
                loan.getExternalId());
    }

    private String resolveClientName(final Loan loan) {
        if (loan.getClient() != null && StringUtils.isNotBlank(loan.getClient().getDisplayName())) {
            return loan.getClient().getDisplayName();
        }
        if (loan.getGroup() != null && StringUtils.isNotBlank(loan.getGroup().getName())) {
            return loan.getGroup().getName();
        }
        return "";
    }

    private String extractErrorMessage(final RuntimeException ex) {
        if (ex instanceof AbstractPlatformDomainRuleException domainEx && StringUtils.isNotBlank(domainEx.getDefaultUserMessage())) {
            return domainEx.getDefaultUserMessage();
        }
        if (ex instanceof AbstractPlatformResourceNotFoundException notFoundEx
                && StringUtils.isNotBlank(notFoundEx.getDefaultUserMessage())) {
            return notFoundEx.getDefaultUserMessage();
        }
        if (ex instanceof PlatformApiDataValidationException validationEx && validationEx.getErrors() != null
                && !validationEx.getErrors().isEmpty()) {
            return validationEx.getErrors().stream().map(ApiParameterError::getDefaultUserMessage).filter(StringUtils::isNotBlank)
                    .collect(Collectors.joining("; "));
        }
        return StringUtils.defaultIfBlank(ex.getMessage(), ex.getClass().getSimpleName());
    }
}
