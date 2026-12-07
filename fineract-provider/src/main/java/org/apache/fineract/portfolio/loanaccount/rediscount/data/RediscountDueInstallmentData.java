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
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class RediscountDueInstallmentData {

    private final Long installmentId;
    private final Long obligationId;
    private final Long loanId;
    private final String loanAccountNo;
    private final Long productId;
    private final String productName;
    private final Long fundId;
    private final String fundName;
    private final Long clientId;
    private final String clientName;
    private final String currencyCode;
    private final Integer installmentNumber;
    private final LocalDate fromDate;
    private final LocalDate dueDate;
    private final BigDecimal principalAmount;
    private final BigDecimal principalCompleted;
    private final BigDecimal principalOutstanding;
    private final BigDecimal interestCharged;
    private final BigDecimal interestCompleted;
    private final BigDecimal interestOutstanding;
    private final BigDecimal totalOutstanding;
    private final BigDecimal fundingAnnualRate;
    private final boolean overdue;
}
