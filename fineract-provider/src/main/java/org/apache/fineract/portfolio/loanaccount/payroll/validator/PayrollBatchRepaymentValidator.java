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
package org.apache.fineract.portfolio.loanaccount.payroll.validator;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.InvalidJsonException;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.serialization.JsonParserHelper;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PayrollBatchRepaymentValidator {

    private static final String RESOURCE_NAME = "payroll.batch.repayment";
    private static final Set<String> SUPPORTED_PARAMETERS = Set.of("transactionDate", "paymentTypeId", "receiptNumber", "note",
            "dateFormat", "locale", "items");
    private static final Set<String> SUPPORTED_ITEM_PARAMETERS = Set.of("installmentId", "loanId", "amount");

    private final FromJsonHelper fromApiJsonHelper;

    public record ValidatedPayrollBatchItem(Long installmentId, Long loanId, BigDecimal amount) {
    }

    public record ValidatedPayrollBatchRequest(LocalDate transactionDate, Long paymentTypeId, String receiptNumber, String note,
            String dateFormat, String locale, List<ValidatedPayrollBatchItem> items) {
    }

    public ValidatedPayrollBatchRequest validateAndParse(final String json) {
        if (StringUtils.isBlank(json)) {
            throw new InvalidJsonException();
        }

        final Type typeOfMap = new TypeToken<Map<String, Object>>() {}.getType();
        fromApiJsonHelper.checkForUnsupportedParameters(typeOfMap, json, SUPPORTED_PARAMETERS);

        final JsonElement element = fromApiJsonHelper.parse(json);
        if (element == null || !element.isJsonObject()) {
            throw new InvalidJsonException();
        }

        final List<ApiParameterError> dataValidationErrors = new ArrayList<>();
        final DataValidatorBuilder baseDataValidator = new DataValidatorBuilder(dataValidationErrors).resource(RESOURCE_NAME);

        final String dateFormat = fromApiJsonHelper.extractStringNamed("dateFormat", element);
        final String localeStr = fromApiJsonHelper.extractStringNamed("locale", element);
        final Locale locale = resolveLocale(localeStr, baseDataValidator);

        final LocalDate transactionDate = extractTransactionDate(element, dateFormat, locale, baseDataValidator);
        baseDataValidator.reset().parameter("transactionDate").value(transactionDate).notNull();

        final Long paymentTypeId = extractLongSafe("paymentTypeId", element, baseDataValidator);
        baseDataValidator.reset().parameter("paymentTypeId").value(paymentTypeId).notNull().longGreaterThanZero();

        final String receiptNumber = fromApiJsonHelper.extractStringNamed("receiptNumber", element);
        baseDataValidator.reset().parameter("receiptNumber").value(receiptNumber).ignoreIfNull().notExceedingLengthOf(100);

        final String note = fromApiJsonHelper.extractStringNamed("note", element);
        baseDataValidator.reset().parameter("note").value(note).ignoreIfNull().notExceedingLengthOf(1000);

        final JsonArray itemsArray = extractItemsArray(element, baseDataValidator);
        final List<ValidatedPayrollBatchItem> validatedItems = new ArrayList<>();

        if (itemsArray == null) {
            if (element.getAsJsonObject().has("items")) {
                // Already recorded type mismatch if non-array, or null value
                if (element.getAsJsonObject().get("items").isJsonNull()) {
                    baseDataValidator.reset().parameter("items").value(null).notNull();
                }
            } else {
                baseDataValidator.reset().parameter("items").value(null).notNull();
            }
        } else if (itemsArray.isEmpty()) {
            baseDataValidator.reset().parameter("items").failWithCode("cannot.be.empty", "items must not be empty");
        } else {
            for (int i = 0; i < itemsArray.size(); i++) {
                final JsonElement itemElement = itemsArray.get(i);
                final String prefix = "items[" + i + "]";
                if (itemElement == null || !itemElement.isJsonObject()) {
                    baseDataValidator.reset().parameter(prefix).failWithCode("must.be.json.object", "Each item must be a JSON object");
                    continue;
                }
                final JsonObject itemObj = itemElement.getAsJsonObject();
                fromApiJsonHelper.checkForUnsupportedParameters(itemObj, SUPPORTED_ITEM_PARAMETERS);

                final Long loanId = extractLongSafe("loanId", itemObj, prefix + ".loanId", baseDataValidator);
                baseDataValidator.reset().parameter(prefix + ".loanId").value(loanId).notNull().longGreaterThanZero();

                final Long installmentId = extractLongSafe("installmentId", itemObj, prefix + ".installmentId", baseDataValidator);
                baseDataValidator.reset().parameter(prefix + ".installmentId").value(installmentId).ignoreIfNull().longGreaterThanZero();

                final BigDecimal amount = extractAmountSafe(itemObj, locale, prefix + ".amount", baseDataValidator);
                baseDataValidator.reset().parameter(prefix + ".amount").value(amount).notNull().positiveAmount();
                if (amount != null && amount.scale() > 2) {
                    baseDataValidator.reset().parameter(prefix + ".amount").value(amount).failWithCode("scale.exceeds.maximum",
                            "Amount must have at most 2 decimal places");
                }

                if (loanId != null && loanId > 0 && amount != null && amount.compareTo(BigDecimal.ZERO) > 0 && amount.scale() <= 2) {
                    validatedItems.add(new ValidatedPayrollBatchItem(installmentId, loanId, amount.setScale(2, RoundingMode.UNNECESSARY)));
                }
            }
        }

        if (!dataValidationErrors.isEmpty()) {
            throw new PlatformApiDataValidationException(dataValidationErrors);
        }

        return new ValidatedPayrollBatchRequest(transactionDate, paymentTypeId, StringUtils.trimToNull(receiptNumber),
                StringUtils.trimToNull(note), StringUtils.trimToNull(dateFormat), StringUtils.trimToNull(localeStr),
                List.copyOf(validatedItems));
    }

    private Locale resolveLocale(final String localeStr, final DataValidatorBuilder validator) {
        if (StringUtils.isBlank(localeStr)) {
            return Locale.US;
        }
        try {
            return JsonParserHelper.localeFromString(localeStr.trim());
        } catch (final PlatformApiDataValidationException ex) {
            validator.reset().parameter("locale").value(localeStr).failWithCode("invalid.locale", "Invalid locale format");
            return Locale.US;
        }
    }

    private LocalDate extractTransactionDate(final JsonElement element, final String dateFormat, final Locale locale,
            final DataValidatorBuilder validator) {
        if (!fromApiJsonHelper.parameterExists("transactionDate", element)) {
            return null;
        }
        final String rawDate = fromApiJsonHelper.extractStringNamed("transactionDate", element);
        if (StringUtils.isBlank(rawDate)) {
            return null;
        }
        if (StringUtils.isNotBlank(dateFormat)) {
            try {
                return JsonParserHelper.convertFrom(rawDate.trim(), "transactionDate", dateFormat, locale);
            } catch (final PlatformApiDataValidationException ex) {
                validator.reset().parameter("transactionDate").value(rawDate).failWithCode("invalid.date.format",
                        "Invalid transactionDate for dateFormat " + dateFormat);
                return null;
            }
        }
        try {
            return LocalDate.parse(rawDate.trim());
        } catch (final DateTimeParseException ex) {
            validator.reset().parameter("transactionDate").value(rawDate).failWithCode("invalid.date.format",
                    "Invalid transactionDate format");
            return null;
        }
    }

    private JsonArray extractItemsArray(final JsonElement element, final DataValidatorBuilder validator) {
        final JsonObject obj = element.getAsJsonObject();
        if (!obj.has("items") || obj.get("items").isJsonNull()) {
            return null;
        }
        if (!obj.get("items").isJsonArray()) {
            validator.reset().parameter("items").failWithCode("must.be.array", "items must be a JSON array");
            return null;
        }
        return obj.getAsJsonArray("items");
    }

    private Long extractLongSafe(final String paramName, final JsonElement element, final DataValidatorBuilder validator) {
        return extractLongSafe(paramName, element, paramName, validator);
    }

    private Long extractLongSafe(final String paramName, final JsonElement element, final String errorParamName,
            final DataValidatorBuilder validator) {
        if (!fromApiJsonHelper.parameterExists(paramName, element)) {
            return null;
        }
        try {
            return fromApiJsonHelper.extractLongNamed(paramName, element);
        } catch (final RuntimeException ex) {
            validator.reset().parameter(errorParamName).failWithCode("invalid.number", "Parameter must be a valid integer");
            return null;
        }
    }

    private BigDecimal extractAmountSafe(final JsonObject itemObj, final Locale locale, final String errorParamName,
            final DataValidatorBuilder validator) {
        if (!itemObj.has("amount") || itemObj.get("amount").isJsonNull()) {
            return null;
        }
        try {
            return fromApiJsonHelper.extractBigDecimalNamed("amount", itemObj, locale);
        } catch (final RuntimeException ex) {
            validator.reset().parameter(errorParamName).failWithCode("invalid.decimal", "Amount must be a valid decimal number");
            return null;
        }
    }
}
