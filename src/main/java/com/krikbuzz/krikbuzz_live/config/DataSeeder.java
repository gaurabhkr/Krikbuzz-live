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
 * Seeds the demo/match accounts (admin + fans) on first boot. Credentials come
 * from environment variables (SEED_*) so no real password is hardcoded in the
 * repo. The defaults below are DEV-ONLY and MUST be overridden in production by
 * setting the matching env vars (see .env.example).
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
    private final String fan2Email;
    private final String fan2Password;
    private final String fan3Email;
    private final String fan3Password;

    public DataSeeder(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            MatchRepository matchRepository,
            @Value("${SEED_ADMIN_EMAIL:admin@krikbuzz.dev}") String adminEmail,
            @Value("${SEED_ADMIN_PASSWORD:adminpass123}") String adminPassword,
            @Value("${SEED_FAN_EMAIL:fan@krikbuzz.dev}") String fanEmail,
            @Value("${SEED_FAN_PASSWORD:fanpass123}") String fanPassword,
            @Value("${SEED_FAN2_EMAIL:fan2@krikbuzz.dev}") String fan2Email,
            @Value("${SEED_FAN2_PASSWORD:fanpass123}") String fan2Password,
            @Value("${SEED_FAN3_EMAIL:fan3@krikbuzz.dev}") String fan3Email,
            @Value("${SEED_FAN3_PASSWORD:fanpass123}") String fan3Password) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.matchRepository = matchRepository;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.fanEmail = fanEmail;
        this.fanPassword = fanPassword;
        this.fan2Email = fan2Email;
        this.fan2Password = fan2Password;
        this.fan3Email = fan3Email;
        this.fan3Password = fan3Password;
    }

    @Override
    public void run(String... args) {
        seedIfMissing(adminEmail, adminPassword, "Admin", Role.ADMIN);
        seedIfMissing(fanEmail, fanPassword, "Fan", Role.FAN);
        seedIfMissing(fan2Email, fan2Password, "Fan Two", Role.FAN);
        seedIfMissing(fan3Email, fan3Password, "Fan Three", Role.FAN);
        matchRepository.findById("demo").orElseGet(() -> matchRepository.save(new Match("demo")));
    }

    private void seedIfMissing(String email, String rawPassword, String name, Role role) {
        if (email == null || email.isBlank()) return;
        if (!userRepository.existsByEmail(email)) {
            userRepository.save(new User(email, passwordEncoder.encode(rawPassword), name, role));
        }
    }
}
