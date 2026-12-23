package com.krikbuzz.krikbuzz_live.config;

import com.krikbuzz.krikbuzz_live.match.Match;
import com.krikbuzz.krikbuzz_live.match.MatchRepository;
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
    private final MatchRepository matchRepository;

    public DataSeeder(UserRepository userRepository, PasswordEncoder passwordEncoder, MatchRepository matchRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.matchRepository = matchRepository;
    }

    @Override
    public void run(String... args) {
        seedIfMissing("admin@krikbuzz.dev", "adminpass123", "Admin", Role.ADMIN);
        seedIfMissing("fan@krikbuzz.dev", "fanpass123", "Fan", Role.FAN);
        seedIfMissing("fan2@krikbuzz.dev", "fanpass123", "Fan Two", Role.FAN);
        seedIfMissing("fan3@krikbuzz.dev", "fanpass123", "Fan Three", Role.FAN);
        matchRepository.findById("demo").orElseGet(() -> matchRepository.save(new Match("demo")));
    }

    private void seedIfMissing(String email, String rawPassword, String name, Role role) {
        if (!userRepository.existsByEmail(email)) {
            userRepository.save(new User(email, passwordEncoder.encode(rawPassword), name, role));
        }
    }
}
