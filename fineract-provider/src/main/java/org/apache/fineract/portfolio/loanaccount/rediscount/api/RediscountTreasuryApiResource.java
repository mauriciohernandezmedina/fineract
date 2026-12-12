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
package org.apache.fineract.portfolio.loanaccount.rediscount.api;

import com.google.gson.JsonElement;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.core.serialization.JsonParserHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchPayResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountBatchRateChangeResultData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountDueInstallmentData;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.RediscountRateChangePreviewData;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountWritePlatformService;
import org.springframework.stereotype.Component;

@Path("/v1/rediscount-obligations")
@Component
@Tag(name = "Rediscount Treasury", description = "Treasury operations for consolidated rediscount obligations")
@RequiredArgsConstructor
public class RediscountTreasuryApiResource {

    private static final String RESOURCE_NAME = "LOANREDISCOUNT";

    private final PlatformSecurityContext context;
    private final LoanRediscountReadPlatformService readPlatformService;
    private final LoanRediscountWritePlatformService writePlatformService;
    private final ApiRequestParameterHelper apiRequestParameterHelper;
    private final DefaultToApiJsonSerializer<RediscountDueInstallmentData> dueInstallmentSerializer;
    private final DefaultToApiJsonSerializer<RediscountRateChangePreviewData> ratePreviewSerializer;
    private final DefaultToApiJsonSerializer<RediscountBatchPayResultData> batchPaySerializer;
    private final DefaultToApiJsonSerializer<RediscountBatchRateChangeResultData> batchRateSerializer;
    private final FromJsonHelper fromApiJsonHelper;

    @GET
    @Path("/due-installments")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Retrieve due and overdue mirror installments for active rediscount obligations")
    public String retrieveDueInstallments(@QueryParam("fundId") final Long fundId, @QueryParam("productId") final Long productId,
            @QueryParam("fromDate") final String fromDateStr, @QueryParam("toDate") final String toDateStr,
            @QueryParam("includeOverdue") @DefaultValue("true") final boolean includeOverdue,
            @QueryParam("dateFormat") final String dateFormat, @QueryParam("locale") final String locale, @Context final UriInfo uriInfo) {
        context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME);

        final LocalDate fromDate = parseQueryDate(fromDateStr, "fromDate", dateFormat, locale);
        final LocalDate toDate = parseQueryDate(toDateStr, "toDate", dateFormat, locale);
        final List<RediscountDueInstallmentData> result = readPlatformService.retrieveDueInstallments(fundId, productId, fromDate, toDate,
                includeOverdue);
        final ApiRequestJsonSerializationSettings settings = apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return dueInstallmentSerializer.serialize(settings, result);
    }

    @POST
    @Path("/batch-pay")
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Batch pay selected mirror installments grouped by obligation")
    public String batchPay(@QueryParam("command") final String commandParam, final String apiRequestBodyAsJson) {
        context.authenticatedUser().validateHasPermissionTo("PAY_LOANREDISCOUNT");

        final String body = StringUtils.defaultIfBlank(apiRequestBodyAsJson, "{}");
        final JsonElement parsed = fromApiJsonHelper.parse(body);
        final JsonCommand command = JsonCommand.from(body, parsed, fromApiJsonHelper, RESOURCE_NAME, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
        final RediscountBatchPayResultData result = writePlatformService.batchPayInstallments(command);
        return batchPaySerializer.serialize(result);
    }

    @GET
    @Path("/rate-change-preview")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Preview batch funding rate change across eligible obligations")
    public String previewRateChange(@QueryParam("fundId") final Long fundId, @QueryParam("productId") final Long productId,
            @QueryParam("effectiveFromDate") final String effectiveFromDateStr,
            @QueryParam("newFundingAnnualRate") final BigDecimal newFundingAnnualRate,
            @QueryParam("passToClient") @DefaultValue("false") final boolean passToClient,
            @QueryParam("dateFormat") final String dateFormat, @QueryParam("locale") final String locale, @Context final UriInfo uriInfo) {
        context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME);

        final LocalDate effectiveFromDate = parseQueryDate(effectiveFromDateStr, "effectiveFromDate", dateFormat, locale);
        final List<RediscountRateChangePreviewData> result = readPlatformService.previewRateChange(fundId, productId, effectiveFromDate,
                newFundingAnnualRate, passToClient);
        final ApiRequestJsonSerializationSettings settings = apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return ratePreviewSerializer.serialize(settings, result);
    }

    @POST
    @Path("/batch-change-rate")
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Apply batch funding rate change across filtered obligations")
    public String batchChangeRate(final String apiRequestBodyAsJson) {
        context.authenticatedUser().validateHasPermissionTo("CHANGERATE_LOANREDISCOUNT");

        final String body = StringUtils.defaultIfBlank(apiRequestBodyAsJson, "{}");
        final JsonElement parsed = fromApiJsonHelper.parse(body);
        final JsonCommand command = JsonCommand.from(body, parsed, fromApiJsonHelper, RESOURCE_NAME, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
        final RediscountBatchRateChangeResultData result = writePlatformService.batchChangeRate(command);
        return batchRateSerializer.serialize(result);
    }

    @GET
    @Path("/client-rate-change-preview")
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Preview batch client/intermediation rate change across eligible obligations")
    public String previewClientRateChange(@QueryParam("fundId") final Long fundId, @QueryParam("productId") final Long productId,
            @QueryParam("clientTypeId") final Long clientTypeId, @QueryParam("effectiveFromDate") final String effectiveFromDateStr,
            @QueryParam("newClientAnnualRate") final BigDecimal newClientAnnualRate, @QueryParam("dateFormat") final String dateFormat,
            @QueryParam("locale") final String locale, @Context final UriInfo uriInfo) {
        context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME);

        final LocalDate effectiveFromDate = parseQueryDate(effectiveFromDateStr, "effectiveFromDate", dateFormat, locale);
        final List<RediscountRateChangePreviewData> result = readPlatformService.previewClientRateChange(fundId, productId, clientTypeId,
                effectiveFromDate, newClientAnnualRate);
        final ApiRequestJsonSerializationSettings settings = apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return ratePreviewSerializer.serialize(settings, result);
    }

    @POST
    @Path("/batch-change-client-rate")
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Apply batch client/intermediation rate change across filtered obligations")
    public String batchChangeClientRate(final String apiRequestBodyAsJson) {
        context.authenticatedUser().validateHasPermissionTo("CHANGERATE_LOANREDISCOUNT");

        final String body = StringUtils.defaultIfBlank(apiRequestBodyAsJson, "{}");
        final JsonElement parsed = fromApiJsonHelper.parse(body);
        final JsonCommand command = JsonCommand.from(body, parsed, fromApiJsonHelper, RESOURCE_NAME, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
        final RediscountBatchRateChangeResultData result = writePlatformService.batchChangeClientRate(command);
        return batchRateSerializer.serialize(result);
    }

    private LocalDate parseQueryDate(final String rawDate, final String paramName, final String dateFormat, final String localeStr) {
        if (StringUtils.isBlank(rawDate)) {
            return null;
        }
        if (StringUtils.isNotBlank(dateFormat)) {
            final Locale loc = StringUtils.isNotBlank(localeStr) ? JsonParserHelper.localeFromString(localeStr) : Locale.US;
            return JsonParserHelper.convertFrom(rawDate.trim(), paramName, dateFormat, loc);
        }
        return LocalDate.parse(rawDate.trim());
    }
}
