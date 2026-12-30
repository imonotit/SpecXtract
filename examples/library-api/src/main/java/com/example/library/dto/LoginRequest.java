package com.example.library.dto;

import javax.validation.constraints.NotNull;

public class LoginRequest {
    @NotNull private String username;
    @NotNull private String password;
}
