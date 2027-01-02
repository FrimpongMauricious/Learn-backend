package com.learn.backend.service;

import com.learn.backend.dto.request.LoginRequest;
import com.learn.backend.dto.request.UserRegisterRequest;
import com.learn.backend.dto.response.UserResponse;
import com.learn.backend.entity.User;
import com.learn.backend.exception.DuplicateResourceException;
import com.learn.backend.exception.InvalidCredentialsException;
import com.learn.backend.exception.ResourceNotFoundException;
import com.learn.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** A BCrypt hash of a random password: compared against when the email is unknown, so timing matches. */
    private static final String DUMMY_HASH = new BCryptPasswordEncoder()
            .encode(UUID.randomUUID().toString());

    @Transactional
    User createUser(UserRegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new DuplicateResourceException("Email already registered: " + request.getEmail());
        }
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new DuplicateResourceException("Username already taken: " + request.getUsername());
        }

        User user = User.builder()
                .email(request.getEmail())
                .username(request.getUsername())
                .passwordHash(passwordEncoder.encode(request.getPassword()))
                .isPremium(false)
                .build();

        return userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public UserResponse getById(UUID id) {
        return toResponse(getEntityById(id));
    }

    /** The identical InvalidCredentialsException for an unknown email and a wrong password. */
    @Transactional(readOnly = true)
    User authenticate(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail()).orElse(null);
        String hash = user != null ? user.getPasswordHash() : DUMMY_HASH;
        boolean matches = passwordEncoder.matches(request.getPassword(), hash);
        if (user == null || !matches) {
            throw new InvalidCredentialsException();
        }
        return user;
    }

    User getEntityById(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + id));
    }

    UserResponse toResponse(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .username(user.getUsername())
                .isPremium(user.hasEffectivePremium())
                .premiumSource(user.premiumSource())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
