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
package org.apache.fineract.portfolio.loanaccount.rediscount.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.LoanRediscountData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountDueInstallmentData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountRateChangePreviewData;

public interface LoanRediscountReadPlatformService {

    LoanRediscountData retrieveOneByLoanId(Long loanId);

    List<RediscountDueInstallmentData> retrieveDueInstallments(Long fundId, Long productId, LocalDate fromDate, LocalDate toDate,
            boolean includeOverdue);

    List<RediscountRateChangePreviewData> previewRateChange(Long fundId, Long productId, LocalDate effectiveFromDate,
            BigDecimal newFundingAnnualRate, boolean passToClient);

    List<RediscountRateChangePreviewData> previewClientRateChange(Long fundId, Long productId, Long clientTypeId,
            LocalDate effectiveFromDate, BigDecimal newClientAnnualRate);
}
