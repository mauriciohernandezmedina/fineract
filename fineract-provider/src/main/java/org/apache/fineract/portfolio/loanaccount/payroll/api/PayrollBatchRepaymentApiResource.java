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
package org.apache.fineract.portfolio.loanaccount.payroll.api;

import com.google.gson.JsonElement;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.ApiParameterError;
import org.apache.fineract.infrastructure.core.data.DataValidatorBuilder;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.serialization.JsonParserHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollBatchRepaymentResultData;
import org.apache.fineract.portfolio.loanaccount.payroll.data.PayrollDueInstallmentData;
import org.apache.fineract.portfolio.loanaccount.payroll.service.PayrollBatchRepaymentReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.payroll.service.PayrollBatchRepaymentWritePlatformService;
import org.springframework.stereotype.Component;

@Path("/v1/payroll-repayments")
@Component
@Tag(name = "Payroll Batch Repayments", description = "Batch loan repayment operations for payroll deductions")
@RequiredArgsConstructor
public class PayrollBatchRepaymentApiResource {

    private static final String RESOURCE_NAME = "LOAN";

    private final PlatformSecurityContext context;
    private final PayrollBatchRepaymentReadPlatformService readPlatformService;
    private final PayrollBatchRepaymentWritePlatformService writePlatformService;
    private final ApiRequestParameterHelper apiRequestParameterHelper;
    private final DefaultToApiJsonSerializer<PayrollDueInstallmentData> dueInstallmentSerializer;
    private final DefaultToApiJsonSerializer<PayrollBatchRepaymentResultData> batchRepaySerializer;
    private final FromJsonHelper fromApiJsonHelper;

    @GET
    @Path("/due-installments")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Retrieve unpaid loan installments eligible for payroll batch deduction")
    public String retrieveDueInstallments(@QueryParam("officeId") final Long officeId, @QueryParam("clientTypeId") final Long clientTypeId,
            @QueryParam("productId") final Long productId, @QueryParam("portfolioType") final String portfolioType,
            @QueryParam("fromDate") final String fromDateStr, @QueryParam("toDate") final String toDateStr,
            @QueryParam("dateFormat") final String dateFormat, @QueryParam("locale") final String locale, @Context final UriInfo uriInfo) {
        context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME);

        final LocalDate fromDate = parseQueryDate(fromDateStr, "fromDate", dateFormat, locale);
        final LocalDate toDate = parseQueryDate(toDateStr, "toDate", dateFormat, locale);
        final List<PayrollDueInstallmentData> result = readPlatformService.retrieveDueInstallments(officeId, clientTypeId, productId,
                portfolioType, fromDate, toDate);
        final ApiRequestJsonSerializationSettings settings = apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return dueInstallmentSerializer.serialize(settings, result);
    }

    @POST
    @Path("/batch-repay")
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Execute atomic batch loan repayments grouped by loan")
    public String batchRepay(final String apiRequestBodyAsJson) {
        context.authenticatedUser().validateHasPermissionTo("REPAYMENT_LOAN");

        final String body = StringUtils.defaultIfBlank(apiRequestBodyAsJson, "{}");
        final JsonElement parsed = fromApiJsonHelper.parse(body);
        final JsonCommand command = JsonCommand.from(body, parsed, fromApiJsonHelper, RESOURCE_NAME, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
        final PayrollBatchRepaymentResultData result = writePlatformService.batchRepay(command);
        return batchRepaySerializer.serialize(result);
    }

    private LocalDate parseQueryDate(final String rawDate, final String paramName, final String dateFormat, final String localeStr) {
        if (StringUtils.isBlank(rawDate)) {
            return null;
        }
        if (StringUtils.isNotBlank(dateFormat)) {
            final Locale loc = StringUtils.isNotBlank(localeStr) ? JsonParserHelper.localeFromString(localeStr) : Locale.US;
            return JsonParserHelper.convertFrom(rawDate.trim(), paramName, dateFormat, loc);
        }
        try {
            return LocalDate.parse(rawDate.trim());
        } catch (final DateTimeParseException ex) {
            final List<ApiParameterError> errors = new ArrayList<>();
            new DataValidatorBuilder(errors).resource("payroll.batch.repayment").parameter(paramName).value(rawDate)
                    .failWithCode("invalid.date.format", "Invalid date format for " + paramName);
            throw new PlatformApiDataValidationException(errors);
        }
    }
}
