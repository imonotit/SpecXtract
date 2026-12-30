package com.example.library.controller;

import com.example.library.dto.LoginRequest;
import com.example.library.dto.TokenResponse;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @PostMapping("/login")
    public TokenResponse login(@RequestBody LoginRequest request) {
        return null;
    }

    @GetMapping("/me")
    public String me(@RequestHeader("Authorization") String authorization) {
        return null;
    }
}
