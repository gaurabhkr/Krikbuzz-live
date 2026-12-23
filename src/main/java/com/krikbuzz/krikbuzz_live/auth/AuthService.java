package com.krikbuzz.krikbuzz_live.auth;

import com.krikbuzz.krikbuzz_live.common.ApiException;
import com.krikbuzz.krikbuzz_live.security.JwtService;
import com.krikbuzz.krikbuzz_live.user.Role;
import com.krikbuzz.krikbuzz_live.user.User;
import com.krikbuzz.krikbuzz_live.user.UserRepository;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse signup(SignupRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "email already registered");
        }
        User user = new User(email, passwordEncoder.encode(request.password()), request.name().trim(), Role.FAN);
        userRepository.save(user);
        return toResponse(user);
    }

    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(normalizeEmail(request.email()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "invalid credentials"));
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "invalid credentials");
        }
        return toResponse(user);
    }

    public UserDto me(String email) {
        User user = userRepository.findByEmail(normalizeEmail(email))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "user not found"));
        return new UserDto(user.getId(), user.getEmail(), user.getName(), user.getRole().name());
    }

    private AuthResponse toResponse(User user) {
        UserDto dto = new UserDto(user.getId(), user.getEmail(), user.getName(), user.getRole().name());
        return new AuthResponse(jwtService.generate(user), dto);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
