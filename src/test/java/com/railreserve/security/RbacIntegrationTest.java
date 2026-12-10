
package com.railreserve.security;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class RbacIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void adminShouldAccessDashboard() throws Exception {

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .with(jwt().authorities(
                                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                        ))
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message")
                .value("Welcome to RailReserve Admin Dashboard"))
        .andExpect(jsonPath("$.access").value("ADMIN"))
        .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void normalUserShouldBeForbiddenFromDashboard() throws Exception {

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .with(jwt().authorities(
                                List.of(new SimpleGrantedAuthority("ROLE_USER"))
                        ))
        )
        .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedUserShouldNotAccessDashboard() throws Exception {

        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isUnauthorized());
    }
}
