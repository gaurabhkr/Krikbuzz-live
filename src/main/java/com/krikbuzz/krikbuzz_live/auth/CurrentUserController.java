package com.krikbuzz.krikbuzz_live.auth;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CurrentUserController {

    private final AuthService authService;

    public CurrentUserController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/api/me")
    public UserDto me(Authentication authentication) {
        return authService.me(authentication.getName());
    }
}
