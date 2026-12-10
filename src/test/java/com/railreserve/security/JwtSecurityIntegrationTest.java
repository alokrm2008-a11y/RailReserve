
package com.railreserve.security;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.railreserve.user.entity.User;
import com.railreserve.user.entity.UserStatus;
import com.railreserve.user.repository.UserRepository;

@SpringBootTest
@AutoConfigureMockMvc
class JwtSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @MockitoBean
    private UserRepository userRepository;

    private static final String ADMIN_EMAIL = "admin@test.com";
    private static final String USER_EMAIL = "user@test.com";

    @BeforeEach
    void setUp() {

        User activeUser = mock(User.class);

        when(activeUser.getStatus())
                .thenReturn(UserStatus.ACTIVE);

        when(userRepository.findByEmail(anyString()))
                .thenReturn(Optional.of(activeUser));
    }

    // 1. Valid ADMIN JWT -> 200 OK
    @Test
    void validAdminTokenShouldAccessDashboard() throws Exception {

        String token = generateToken(
                ADMIN_EMAIL,
                "ADMIN",
                Instant.now(),
                Instant.now().plus(15, ChronoUnit.MINUTES)
        );

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
        )
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.message")
                .value("Welcome to RailReserve Admin Dashboard"))
        .andExpect(jsonPath("$.access").value("ADMIN"))
        .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    // 2. Valid USER JWT -> 403 Forbidden
    @Test
    void validUserTokenShouldBeForbiddenFromDashboard() throws Exception {

        String token = generateToken(
                USER_EMAIL,
                "USER",
                Instant.now(),
                Instant.now().plus(15, ChronoUnit.MINUTES)
        );

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
        )
        .andExpect(status().isForbidden());
    }

    // 3. Invalid signature -> 401 Unauthorized
    @Test
    void invalidSignatureShouldBeRejected() throws Exception {

        String validToken = generateToken(
                ADMIN_EMAIL,
                "ADMIN",
                Instant.now(),
                Instant.now().plus(15, ChronoUnit.MINUTES)
        );

        String invalidToken = tamperSignature(validToken);

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + invalidToken
                        )
        )
        .andExpect(status().isUnauthorized());
    }

    // 4. Expired JWT -> 401 Unauthorized
    @Test
    void expiredTokenShouldBeRejected() throws Exception {

        Instant now = Instant.now();

        String expiredToken = generateToken(
                ADMIN_EMAIL,
                "ADMIN",
                now.minus(20, ChronoUnit.MINUTES),
                now.minus(5, ChronoUnit.MINUTES)
        );

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + expiredToken
                        )
        )
        .andExpect(status().isUnauthorized());
    }

    // 5. User no longer exists -> 401 Unauthorized
    @Test
    void tokenForNonExistingUserShouldBeRejected() throws Exception {

        String email = "deleted@test.com";

        when(userRepository.findByEmail(email))
                .thenReturn(Optional.empty());

        String token = generateToken(
                email,
                "ADMIN",
                Instant.now(),
                Instant.now().plus(15, ChronoUnit.MINUTES)
        );

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
        )
        .andExpect(status().isUnauthorized());
    }

    // 6. Inactive or blocked account -> 401 Unauthorized
    @Test
    void inactiveUserTokenShouldBeRejected() throws Exception {

        User inactiveUser = mock(User.class);

        UserStatus inactiveStatus = Arrays.stream(UserStatus.values())
                .filter(status -> status != UserStatus.ACTIVE)
                .findFirst()
                .orElseThrow(() ->
                        new IllegalStateException(
                                "UserStatus needs a non-ACTIVE value"
                        )
                );

        when(inactiveUser.getStatus())
                .thenReturn(inactiveStatus);

        String email = "inactive@test.com";

        when(userRepository.findByEmail(email))
                .thenReturn(Optional.of(inactiveUser));

        String token = generateToken(
                email,
                "ADMIN",
                Instant.now(),
                Instant.now().plus(15, ChronoUnit.MINUTES)
        );

        mockMvc.perform(
                get("/api/admin/dashboard")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
        )
        .andExpect(status().isUnauthorized());
    }

    // 7. Missing token -> 401 Unauthorized
    @Test
    void missingTokenShouldBeRejected() throws Exception {

        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isUnauthorized());
    }

    // Generate a REAL signed JWT using the application's JwtEncoder.
    private String generateToken(
            String email,
            String role,
            Instant issuedAt,
            Instant expiresAt
    ) {

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("railreserve")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(email)
                .claim("userId", 1L)
                .claim("roles", List.of(role))
                .build();

        JwsHeader header = JwsHeader
                .with(MacAlgorithm.HS256)
                .build();

        return jwtEncoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();
    }

    // Change one character in the signature to invalidate it.
    private String tamperSignature(String token) {

        String[] parts = token.split("\\.");

        String signature = parts[2];

        char replacement = signature.charAt(0) == 'A' ? 'B' : 'A';

        parts[2] = replacement + signature.substring(1);

        return String.join(".", parts);
    }
}
