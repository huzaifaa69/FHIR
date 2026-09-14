package com.fhirplatform.security.dto;

import com.fhirplatform.security.User;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UserDto(
        UUID id,
        String email,
        String firstName,
        String lastName,
        boolean enabled,
        List<String> roles,
        List<String> permissions,
        Instant lastLoginAt,
        Instant createdAt
) {
    public static UserDto fromEntity(User user) {
        List<String> roles = user.getRoles().stream()
                .map(r -> r.getName())
                .sorted()
                .toList();

        List<String> permissions = user.getRoles().stream()
                .flatMap(r -> r.getPermissions().stream())
                .map(p -> p.getName())
                .distinct()
                .sorted()
                .toList();

        return new UserDto(
                user.getId(),
                user.getEmail(),
                user.getFirstName(),
                user.getLastName(),
                user.isEnabled(),
                roles,
                permissions,
                user.getLastLoginAt(),
                user.getCreatedAt()
        );
    }
}
