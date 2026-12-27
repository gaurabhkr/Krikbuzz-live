package com.krikbuzz.krikbuzz_live.config;

import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
import com.krikbuzz.krikbuzz_live.user.Role;
import com.krikbuzz.krikbuzz_live.user.User;
import com.krikbuzz.krikbuzz_live.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Seeds the demo accounts (one admin + one fan) on first boot. Credentials come
 * from environment variables (ADMIN_EMAIL / ADMIN_PASSWORD / FAN_EMAIL /
 * FAN_PASSWORD) so no real password is hardcoded in the repo. The defaults below
 * are DEV-ONLY and MUST be overridden in production (see .env.example).
 */
@Component
public class DataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final MatchRepository matchRepository;

    private final String adminEmail;
    private final String adminPassword;
    private final String fanEmail;
    private final String fanPassword;

    public DataSeeder(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            MatchRepository matchRepository,
            @Value("${ADMIN_EMAIL:admin@krikbuzz.dev}") String adminEmail,
            @Value("${ADMIN_PASSWORD:adminpass123}") String adminPassword,
            @Value("${FAN_EMAIL:fan@krikbuzz.dev}") String fanEmail,
            @Value("${FAN_PASSWORD:fanpass123}") String fanPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.matchRepository = matchRepository;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.fanEmail = fanEmail;
        this.fanPassword = fanPassword;
    }

    @Override
    public void run(String... args) {
        seedIfMissing(adminEmail, adminPassword, "Admin", Role.ADMIN);
        seedIfMissing(fanEmail, fanPassword, "Fan", Role.FAN);
        matchRepository.findById("demo").orElseGet(() -> matchRepository.save(new Match("demo")));
    }

    private void seedIfMissing(String email, String rawPassword, String name, Role role) {
        if (email == null || email.isBlank()) return;
        if (!userRepository.existsByEmail(email)) {
            userRepository.save(new User(email, passwordEncoder.encode(rawPassword), name, role));
        }
    }
}
