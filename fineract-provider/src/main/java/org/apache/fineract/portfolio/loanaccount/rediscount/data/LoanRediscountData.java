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
package org.apache.fineract.portfolio.loanaccount.rediscount.data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.apache.fineract.portfolio.paymenttype.data.PaymentTypeData;

@Getter
@AllArgsConstructor
public class LoanRediscountData {

    private final Long loanId;
    private final String loanAccountNo;
    private final Long loanProductId;
    private final String loanProductName;
    private final String currencyCode;
    private final boolean isRediscounted;
    private final boolean obligationExists;
    private final Long obligationId;
    private final Long fundId;
    private final String fundName;
    private final Integer status;
    private final String statusCode;
    private final String activationMode;
    private final LocalDate activatedOnDate;
    private final BigDecimal principalAmount;
    private final BigDecimal principalPaid;
    private final BigDecimal principalOutstanding;
    private final BigDecimal interestCharged;
    private final BigDecimal interestPaid;
    private final BigDecimal interestOutstanding;
    private final BigDecimal currentFundingRate;
    private final BigDecimal currentClientRate;
    private final BigDecimal currentMargin;
    private final String activationJournalTxId;
    private final List<LoanRediscountInstallmentData> installments;
    private final List<LoanRediscountTransactionData> transactions;
    private final List<LoanRediscountRateHistoryData> rateHistory;
    private final List<PaymentTypeData> paymentTypeOptions;
}
