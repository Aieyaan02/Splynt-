package com.aieyaan.splynt.auth;

import com.aieyaan.splynt.auth.dto.LoginRequest;
import com.aieyaan.splynt.auth.dto.LoginResponse;
import com.aieyaan.splynt.auth.dto.RegisterRequest;
import com.aieyaan.splynt.auth.dto.RegisterResponse;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final com.aieyaan.splynt.security.AuthenticationLimits limits;
    private final com.aieyaan.splynt.security.ClientAddressResolver addresses;

    public AuthController(AuthService authService, com.aieyaan.splynt.security.AuthenticationLimits limits,
            com.aieyaan.splynt.security.ClientAddressResolver addresses) {
        this.limits=limits;
        this.authService = authService;
        this.addresses = addresses;
    }

    @PostMapping("/register")
    public ResponseEntity<RegisterResponse> register(
            @Valid @RequestBody RegisterRequest request, jakarta.servlet.http.HttpServletRequest servlet
    ) {
        limits.check("register-ip",addresses.clientAddress(servlet),30,60);
        limits.check("register-email",request.email().trim().toLowerCase(java.util.Locale.ROOT),3,60);
        RegisterResponse response =
                authService.register(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest request, jakarta.servlet.http.HttpServletRequest servlet
    ) {
        limits.check("login-ip",addresses.clientAddress(servlet),60,15);
        limits.check("login-account",request.email().trim().toLowerCase(java.util.Locale.ROOT),10,15);
        return ResponseEntity.ok(
                authService.login(request)
        );
    }
}
