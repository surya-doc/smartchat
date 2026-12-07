package com.smartchat.smartchat.controller;

import com.smartchat.smartchat.dto.AuthProvidersResponse;
import com.smartchat.smartchat.dto.AuthResponse;
import com.smartchat.smartchat.dto.GoogleLoginRequest;
import com.smartchat.smartchat.dto.LoginRequest;
import com.smartchat.smartchat.dto.RegisterRequest;
import com.smartchat.smartchat.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** Exchanges the ID token from Google's sign-in button for our own JWT. */
    @PostMapping("/google")
    public AuthResponse loginWithGoogle(@Valid @RequestBody GoogleLoginRequest request) {
        return authService.loginWithGoogle(request.credential());
    }

    /** Which sign-in buttons the login page should show. */
    @GetMapping("/providers")
    public AuthProvidersResponse providers() {
        return authService.providers();
    }
}
