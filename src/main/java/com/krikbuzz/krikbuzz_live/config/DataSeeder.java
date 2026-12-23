package com.krikbuzz.krikbuzz_live.config;

import com.krikbuzz.krikbuzz_live.user.Role;
import com.krikbuzz.krikbuzz_live.user.User;
import com.krikbuzz.krikbuzz_live.user.UserRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Seeds the required test logins (plan.md §4). Passwords are documented in
 * README, not in app code.
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DataSeeder(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        seedIfMissing("admin@krikbuzz.dev", "adminpass123", "Admin", Role.ADMIN);
        seedIfMissing("fan@krikbuzz.dev", "fanpass123", "Fan", Role.FAN);
    }

    private void seedIfMissing(String email, String rawPassword, String name, Role role) {
        if (!userRepository.existsByEmail(email)) {
            userRepository.save(new User(email, passwordEncoder.encode(rawPassword), name, role));
        }
    }
}
