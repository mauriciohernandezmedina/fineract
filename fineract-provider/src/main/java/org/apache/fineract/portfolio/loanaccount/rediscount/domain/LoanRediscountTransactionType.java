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
package org.apache.fineract.portfolio.loanaccount.rediscount.domain;

import lombok.Getter;

@Getter
public enum LoanRediscountTransactionType {

    INVALID(0, "loanRediscountTransactionType.invalid"), //
    ACTIVATION(1, "loanRediscountTransactionType.activation"), //
    INSTALLMENT_PAYMENT(2, "loanRediscountTransactionType.installmentPayment"), //
    PREPAYMENT(3, "loanRediscountTransactionType.prepayment");

    private final Integer value;
    private final String code;

    LoanRediscountTransactionType(final Integer value, final String code) {
        this.value = value;
        this.code = code;
    }

    public static LoanRediscountTransactionType fromInt(final Integer value) {
        if (value == null) {
            return INVALID;
        }
        return switch (value) {
            case 1 -> ACTIVATION;
            case 2 -> INSTALLMENT_PAYMENT;
            case 3 -> PREPAYMENT;
            default -> INVALID;
        };
    }

    public boolean isActivation() {
        return this == ACTIVATION;
    }

    public boolean isInstallmentPayment() {
        return this == INSTALLMENT_PAYMENT;
    }

    public boolean isPrepayment() {
        return this == PREPAYMENT;
    }
}
