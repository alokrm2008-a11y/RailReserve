package com.railreserve.config;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import com.railreserve.user.entity.User;
import com.railreserve.user.entity.UserStatus;
import com.railreserve.user.repository.UserRepository;

@Component
public class UserStatusJwtValidator implements OAuth2TokenValidator<Jwt> {

    private final UserRepository userRepository;

    public UserStatusJwtValidator(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        String email = jwt.getSubject();

        if (email == null || email.isBlank()) {
            return invalidToken();
        }

        User user = userRepository.findByEmail(email)
                .orElse(null);

        if (user == null) {
            return invalidToken();
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            return invalidToken();
        }

        return OAuth2TokenValidatorResult.success();
    }

    private OAuth2TokenValidatorResult invalidToken() {
        OAuth2Error error = new OAuth2Error(
                "invalid_token",
                "User account is not active or no longer exists",
                null
        );

        return OAuth2TokenValidatorResult.failure(error);
    }
}