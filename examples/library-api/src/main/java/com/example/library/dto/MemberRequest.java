package com.example.library.dto;

import com.example.library.model.Role;
import javax.validation.constraints.NotBlank;

public class MemberRequest {
    @NotBlank private String name;
    @NotBlank private String email;
    private Role role;
}
