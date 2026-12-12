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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.api.JsonCommand;
import org.apache.fineract.infrastructure.core.data.CommandProcessingResult;
import org.apache.fineract.infrastructure.core.exception.UnrecognizedQueryParamException;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.core.serialization.FromJsonHelper;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.apache.fineract.portfolio.loanaccount.rediscount.data.LoanRediscountData;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountReadPlatformService;
import org.apache.fineract.portfolio.loanaccount.rediscount.service.LoanRediscountWritePlatformService;
import org.springframework.stereotype.Component;

@Path("/v1/loans/{loanId}/rediscount")
@Component
@Tag(name = "Loan Rediscount", description = "Manage 1:1 mirror rediscount obligations for rediscounted loans")
@RequiredArgsConstructor
public class LoanRediscountApiResource {

    private static final String RESOURCE_NAME = "LOANREDISCOUNT";

    private final PlatformSecurityContext context;
    private final LoanRediscountReadPlatformService readPlatformService;
    private final LoanRediscountWritePlatformService writePlatformService;
    private final ApiRequestParameterHelper apiRequestParameterHelper;
    private final DefaultToApiJsonSerializer<LoanRediscountData> toApiJsonSerializer;
    private final FromJsonHelper fromApiJsonHelper;

    @GET
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Retrieve loan rediscount obligation details")
    public String retrieveRediscountDetails(@PathParam("loanId") final Long loanId, @Context final UriInfo uriInfo) {
        context.authenticatedUser().validateHasReadPermission(RESOURCE_NAME);

        final LoanRediscountData data = readPlatformService.retrieveOneByLoanId(loanId);
        final ApiRequestJsonSerializationSettings settings = apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return toApiJsonSerializer.serialize(settings, data);
    }

    @POST
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Execute rediscount command (activate, pay, prepay, changeRate, changeClientRate)")
    public String executeRediscountCommand(@PathParam("loanId") final Long loanId, @QueryParam("command") final String commandParam,
            final String apiRequestBodyAsJson) {
        final String body = StringUtils.defaultIfBlank(apiRequestBodyAsJson, "{}");
        final JsonElement parsed = fromApiJsonHelper.parse(body);
        final JsonCommand command = JsonCommand.from(body, parsed, fromApiJsonHelper, RESOURCE_NAME, loanId, null, null, null, loanId, null,
                null, null, null, null, null, null, null);

        final CommandProcessingResult result;
        if (is(commandParam, "activate")) {
            context.authenticatedUser().validateHasPermissionTo("ACTIVATE_LOANREDISCOUNT");
            result = writePlatformService.activateObligation(loanId, command);
        } else if (is(commandParam, "pay")) {
            context.authenticatedUser().validateHasPermissionTo("PAY_LOANREDISCOUNT");
            result = writePlatformService.payInstallments(loanId, command);
        } else if (is(commandParam, "prepay")) {
            context.authenticatedUser().validateHasPermissionTo("PAY_LOANREDISCOUNT");
            result = writePlatformService.prepayObligation(loanId, command);
        } else if (is(commandParam, "changeRate")) {
            context.authenticatedUser().validateHasPermissionTo("CHANGERATE_LOANREDISCOUNT");
            result = writePlatformService.changeRate(loanId, command);
        } else if (is(commandParam, "changeClientRate")) {
            context.authenticatedUser().validateHasPermissionTo("CHANGERATE_LOANREDISCOUNT");
            result = writePlatformService.changeClientRate(loanId, command);
        } else {
            throw new UnrecognizedQueryParamException("command", commandParam, "activate", "pay", "prepay", "changeRate",
                    "changeClientRate");
        }
        return toApiJsonSerializer.serializeResult(result);
    }

    @POST
    @Path("/transactions/{txId}")
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(summary = "Reverse a rediscount transaction (undo)")
    public String undoRediscountTransaction(@PathParam("loanId") final Long loanId, @PathParam("txId") final Long txId,
            @QueryParam("command") final String commandParam) {
        if (!is(commandParam, "undo")) {
            throw new UnrecognizedQueryParamException("command", commandParam, "undo");
        }
        context.authenticatedUser().validateHasPermissionTo("REVERSE_LOANREDISCOUNT");
        final CommandProcessingResult result = writePlatformService.undoTransaction(loanId, txId);
        return toApiJsonSerializer.serializeResult(result);
    }

    private static boolean is(final String commandParam, final String expected) {
        return StringUtils.isNotBlank(commandParam) && commandParam.trim().equalsIgnoreCase(expected);
    }
}
