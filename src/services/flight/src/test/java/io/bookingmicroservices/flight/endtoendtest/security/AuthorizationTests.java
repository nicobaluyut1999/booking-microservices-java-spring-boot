package io.bookingmicroservices.flight.endtoendtest.security;

import buildingblocks.testbase.TestBase;
import buildingblocks.utils.jsonconverter.JsonConverterUtils;
import io.bookingmicroservices.flight.integrationtest.fakes.CreateFlightCommandFake;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP API requires an authenticated caller (401 otherwise) with the ADMIN authority (403 otherwise).
 */
public class AuthorizationTests extends TestBase {

  @Test
  @WithAnonymousUser
  void request_without_token_is_unauthorized() throws Exception {
    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/flight")
        .contentType(MediaType.APPLICATION_JSON)
        .content(JsonConverterUtils.serializeObject(CreateFlightCommandFake.generate())))
      .andExpect(status().isUnauthorized())
      .andExpect(header().string("WWW-Authenticate", "Bearer"));
  }

  @Test
  @WithMockUser(authorities = "USER")
  void authenticated_caller_without_admin_authority_is_forbidden() throws Exception {
    mockMvc.perform(MockMvcRequestBuilders.post("/api/v1/flight")
        .contentType(MediaType.APPLICATION_JSON)
        .content(JsonConverterUtils.serializeObject(CreateFlightCommandFake.generate())))
      .andExpect(status().isForbidden());
  }
}
